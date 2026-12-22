package com.localai.baritoneai.game;

import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.BaritoneBridge;
import com.localai.baritoneai.ClankyLog;
import com.localai.baritoneai.ClankyPaths;
import com.localai.baritoneai.DecisionLogger;
import com.localai.baritoneai.ModKnowledge;
import com.localai.baritoneai.NightRest;
import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Agent;
import com.localai.baritoneai.core.AgentListener;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Narrator;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.RandomPhrase;
import com.localai.baritoneai.core.Reaction;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.llm.ChatResponder;
import com.localai.baritoneai.llm.LlmDecider;
import com.localai.baritoneai.llm.LlmTransport;
import com.localai.baritoneai.llm.OrderInterpreter;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/** Entrada del mod: conecta los eventos del juego con el agente. No toma decisiones. */
public class ClankyClient implements ClientModInitializer, ChatHandler.Listener {
    private static final boolean HEADLESS = Boolean.getBoolean("baritoneai.headless");
    private static final boolean BOT_MODE = HEADLESS || Boolean.getBoolean("baritoneai.bot");
    private static final String VERSION = FabricLoader.getInstance().getModContainer("baritoneai")
            .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    /** Espera antes de registrar la muerte, para que llegue el mensaje con la causa. */
    private static final int DEATH_REPORT_TICK = 10;
    private static final int RESPAWN_TICK = 60;

    private volatile AiConfig config = new AiConfig();
    private long configMtime;
    private final Memory memory = new Memory();
    private final StateFile stateFile = new StateFile(ClankyPaths.of("clanky_state.json"));
    private final BaritoneBridge baritone = new BaritoneBridge();
    private GameContext ctx;
    private WorldReader reader;
    private Agent agent;
    private EasyAuth auth;
    private ChatSender sender;
    private ChatHandler chat;
    private ChatResponder responder;
    private OrderInterpreter interpreter;
    /** Tareas pedidas por un jugador que todavia no terminaron: al terminar se le avisa. */
    private final List<Order> requested = new ArrayList<>();
    private CompletableFuture<?> interpreting;
    private long lastRefusalMs;
    private WorldState last;
    private final Narrator narrator = new Narrator(n -> ThreadLocalRandom.current().nextInt(n));
    private final RandomPhrase randomPhrase = new RandomPhrase(() -> ThreadLocalRandom.current().nextDouble());
    private final Deque<String> recentEvents = new ArrayDeque<>();
    private long nextCommentMs;

    private boolean baritoneReady;
    private boolean leavingVehicle;
    private int deadTicks;
    private String deathText = "";
    private long deathTextMs;
    private String lastDeath = "";
    private long graveSeenMs;
    private long lastConfigCheckMs;
    private long lastSaveMs;
    private long lastEquipMs;
    private long lastHeartbeatMs;

    @Override
    public void onInitializeClient() {
        config = AiConfig.load();
        configMtime = mtime();
        memory.saved = stateFile.load();
        applyConfig();

        MinecraftClient client = MinecraftClient.getInstance();
        ctx = new GameContext(client, baritone, new WorldInteractor(), new SurvivalCrafter(), memory, DecisionLogger::log);
        applyConfig();
        reader = new WorldReader(ctx);
        BaritoneBody body = new BaritoneBody(client, baritone);
        LlmTransport transport = new LlmTransport(() -> config);
        responder = new ChatResponder(transport, () -> config);
        agent = new Agent(body, new GameSkillFactory(ctx, body, DecisionLogger::log), memory,
                new LlmDecider(transport), DecisionLogger::log);
        ctx.teller = narrator::note;
        interpreter = new OrderInterpreter(transport);
        agent.setListener(new Reporter());
        auth = new EasyAuth(ClankyPaths.of(".clanky_auth"));
        sender = new ChatSender(() -> config);
        chat = new ChatHandler(() -> config, auth, sender, this);

        registerEvents();
        registerCommands();
        DecisionLogger.log("INICIO", "v" + VERSION + " modelo=" + config.model + " destino=" + memory.targetX() + ","
                + memory.targetZ() + " bot=" + BOT_MODE + " headless=" + HEADLESS
                + " mods=" + ModKnowledge.getLoadedGameplayModCount() + " controllers=" + config.chatControllers.size()
                + " zonasDeMuerte=" + memory.saved.dangers.size());
    }

    private void applyConfig() {
        memory.configTargetX = config.targetX;
        memory.configTargetZ = config.targetZ;
        memory.arrivalRadius = config.arrivalRadius;
        memory.waitOutRain = config.waitOutRain;
        if (ctx != null) {
            ctx.openChests = config.openChests;
            ctx.tunnelAtNight = config.tunnelAtNight;
        }
    }

    private void registerEvents() {
        ClientPlayConnectionEvents.JOIN.register((handler, s, client) -> client.execute(() -> resetSession(client)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            resetSession(client);
            stateFile.save(memory.saved);
        }));
        ClientReceiveMessageEvents.CHAT.register((message, signed, profile, params, time) ->
                chat.onMessage(MinecraftClient.getInstance(), message, profile == null ? "" : profile.getName(), false));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            onBedRefusal(message); // los rechazos de cama llegan a la barra de accion
            if (!overlay) chat.onMessage(MinecraftClient.getInstance(), message, "", true);
        });
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (client.player != null && client.world != null) ctx.interactor.onStartClientTick(client);
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            try {
                tick(client);
            } catch (Throwable t) {
                // Un error no puede dejar al bot caminando sin nadie al mando
                ClankyLog.warnRateLimited("agent-tick", 10_000L, "MOD", "Error en el tick; suelto todo", t);
                try {
                    agent.stopAll();
                } catch (Throwable ignored) {
                    baritone.cancel();
                }
            }
        });
    }

    private void resetSession(MinecraftClient client) {
        agent.stopAll();
        ctx.interactor.reset(client);
        ctx.crafter.reset();
        reader.reset();
        auth.reset();
        chat.reset();
        narrator.reset();
        requested.clear();
        recentEvents.clear();
        nextCommentMs = 0L;
        baritoneReady = false;
        deadTicks = 0;
        last = null;
    }

    private void onBedRefusal(Text message) {
        if (message == null || !(message.getContent() instanceof TranslatableTextContent tc)) return;
        if (NightRest.bedRefusalReason(tc.getKey()) == null) return;
        ctx.bedRefusalKey = tc.getKey();
        ctx.bedRefusalMs = System.currentTimeMillis();
    }

    private void tick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (p == null || client.world == null) return;
        long now = System.currentTimeMillis();
        reloadConfig(now);
        auth.tick();
        if (!BOT_MODE) return;

        if (p.isDead() || client.currentScreen instanceof DeathScreen) {
            tickDeath(client, p, now);
            return;
        }
        deadTicks = 0;
        if (auth.isPending()) return;
        chat.tick(client);
        if (randomPhrase.tick()) sender.sendGreeting(client, RandomPhrase.TEXT);
        if (!baritoneReady) {
            if (!baritone.isAvailable()) {
                ClankyLog.warnRateLimited("baritone-missing", 60_000L, "BARITONE", "Baritone todavia no esta disponible", null);
                return;
            }
            baritone.applySafeDefaults();
            baritoneReady = true;
        }

        WorldState s = reader.read(p, client.world);
        last = s;
        narrator.setNow(now);
        if (config.autonomousLife) {
            agent.tick(s);
        } else if (agent.currentOrder() != null) {
            agent.stopAll();
        }

        leaveVehicle(client, p);
        boolean crafting = agent.currentOrder() != null && agent.currentOrder().type() == Order.Type.CRAFTEAR;
        if (now - lastEquipMs >= 4000L && !crafting && !agent.currentReaction().active()) {
            lastEquipMs = now;
            PlayerTools.equipBest(client);
        }
        if (agent.pollArrival(s)) {
            DecisionLogger.log("LLEGADA", "Llegue al campamento en " + s.bx() + "," + s.by() + "," + s.bz());
            sender.send(client, "buenas, llegue entero. vengo caminando desde lejos");
        }
        if (now - lastSaveMs >= 30_000L) {
            lastSaveMs = now;
            stateFile.save(memory.saved);
        }
        talk(client, s, now);
        heartbeat(s, now);
    }

    /** Avisos de lo que hace (frases armadas) y, cada tanto, un comentario del modelo. */
    private void talk(MinecraftClient client, WorldState s, long now) {
        if (config.narrate) {
            String line = narrator.poll(config.narrateSeconds * 1000L);
            if (line != null) sender.comment(client, line);
        }
        if (config.commentSeconds <= 0 || agent.currentReaction().active()) return;
        if (nextCommentMs == 0L || now >= nextCommentMs) {
            boolean firstTime = nextCommentMs == 0L;
            // +-30 % para que no parezca un reloj
            nextCommentMs = now + (long) (config.commentSeconds * 1000L * ThreadLocalRandom.current().nextDouble(0.7, 1.3));
            List<String> players = otherPlayers(client);
            if (firstTime || players.isEmpty()) return; // sin nadie que lea no se gasta el modelo
            String biome = client.world.getBiome(client.player.getBlockPos()).getKey()
                    .map(k -> k.getValue().getPath().replace('_', ' ')).orElse("desconocido");
            String weather = client.world.isThundering() ? "tormenta" : client.world.isRaining() ? "lluvia" : "despejado";
            responder.comment(facts(), new ChatResponder.Scene(weather, biome, players, List.copyOf(recentEvents)))
                    .thenAccept(text -> {
                        if (text != null && !text.isBlank()) client.execute(() -> sender.comment(client, text));
                    });
            recentEvents.clear();
        }
    }

    private static List<String> otherPlayers(MinecraftClient client) {
        if (client.getNetworkHandler() == null) return List.of();
        String me = client.player.getGameProfile().getName();
        return client.getNetworkHandler().getPlayerList().stream()
                .map(e -> e.getProfile().getName()).filter(n -> !n.equals(me)).limit(12).toList();
    }

    @Override
    public void onServerEvent(String text) {
        recentEvents.addLast(text);
        while (recentEvents.size() > 5) recentEvents.removeFirst();
    }

    /** Sentado en algo que no es su barco (o si dejo de remar) no puede caminar: se baja. */
    private void leaveVehicle(MinecraftClient client, ClientPlayerEntity p) {
        Order o = agent.currentOrder();
        boolean leave = p.hasVehicle() && (o == null || o.type() != Order.Type.BARCO);
        if (leave || leavingVehicle) client.options.sneakKey.setPressed(leave);
        leavingVehicle = leave;
    }

    private void tickDeath(MinecraftClient client, ClientPlayerEntity p, long now) {
        deadTicks++;
        if (deadTicks == 1) {
            requested.clear();
            baritone.cancel();
        } else if (deadTicks == DEATH_REPORT_TICK) {
            WorldState s = reader.read(p, client.world);
            s.alive = false;
            String cause = now - deathTextMs < 5000L ? deathText : "desconocida";
            lastDeath = cause;
            agent.onDeath(s, cause);
            // Sin aviso del mod de tumbas, las cosas quedaron donde murio
            if (now - graveSeenMs > 5000L) memory.saved.grave = s.overworld ? new Pos(s.bx(), s.by(), s.bz()) : null;
            stateFile.save(memory.saved);
        } else if (deadTicks == RESPAWN_TICK) {
            p.requestRespawn();
            client.setScreen(null);
        } else if (deadTicks > RESPAWN_TICK * 3) {
            deadTicks = RESPAWN_TICK - 1; // el server no contesto: pedirlo de nuevo
        }
    }

    private void heartbeat(WorldState s, long now) {
        if (now - lastHeartbeatMs < 30_000L) return;
        lastHeartbeatMs = now;
        DecisionLogger.log("ESTADO", String.format(Locale.US,
                "pos=%d,%d,%d faltan=%dm hp=%.0f hambre=%d comida=%d pico=%d espada=%d escudo=%s armadura=%d bloques=%d hora=%d enemigos=%d | %s%s",
                s.bx(), s.by(), s.bz(), Math.round(s.distTo(memory.targetX(), memory.targetZ())), s.hp, s.food, s.foodItems,
                s.pickTier, s.swordTier, s.shield ? "si" : "no", s.armor, s.blocks, s.timeOfDay, s.threats.size(),
                agent.describe(), baritone.isPathing() ? " (caminando)" : ""));
    }

    private long mtime() {
        try {
            return Files.getLastModifiedTime(AiConfig.CONFIG_PATH).toMillis();
        } catch (Exception e) {
            return 0L;
        }
    }

    private void reloadConfig(long now) {
        if (now - lastConfigCheckMs < 5000L) return;
        lastConfigCheckMs = now;
        long m = mtime();
        if (m == 0L || m == configMtime) return;
        AiConfig fresh = AiConfig.loadQuietOrNull(AiConfig.CONFIG_PATH);
        if (fresh == null) return; // a medio escribir: se prueba de nuevo en 5 s
        configMtime = m;
        fresh.keepBackup(AiConfig.CONFIG_PATH);
        boolean moved = !config.provisional && (fresh.targetX != config.targetX || fresh.targetZ != config.targetZ);
        config = fresh;
        applyConfig();
        DecisionLogger.log("CONFIG", "Recargada: destino=" + memory.targetX() + "," + memory.targetZ()
                + " vida=" + config.autonomousLife + " controllers=" + config.chatControllers.size());
        if (moved) agent.setTarget(fresh.targetX, fresh.targetZ);
    }

    // ---- Chat (hilo del juego) ----

    @Override
    public void onOrder(ChatOrders.Command cmd, String player) {
        DecisionLogger.log("ORDEN_CHAT", player + ": " + cmd);
        MinecraftClient client = MinecraftClient.getInstance();
        if (interpreting != null) interpreting.cancel(true); // la orden mas nueva manda
        if (last == null) {
            sender.send(client, "recien entro, dame un segundo");
            return;
        }
        if (cmd.kind() != ChatOrders.Kind.ESTADO) requested.clear();
        switch (cmd.kind()) {
            case VENIR -> {
                Pos at = whereIs(client, player);
                if (at == null) sender.send(client, "no te veo, pasame las coordenadas");
                else request(client, List.of(Order.travel(at.x(), at.z(), "")), "dale, voy para ahi");
            }
            case ACOMPANAR -> request(client,
                    List.of(new Order(Order.Type.ACOMPANAR, 0, 0, player.toLowerCase(Locale.ROOT))), "dale, te sigo");
            case CAMPAMENTO -> {
                agent.setTarget(memory.configTargetX, memory.configTargetZ);
                sender.send(client, "dale, sigo para el campamento");
            }
            case TAREA -> request(client, List.of(Order.of(cmd.task())), "dale, " + Narrator.doing(Order.of(cmd.task())));
            case IR -> {
                agent.setTarget(cmd.x(), cmd.z());
                sender.send(client, "dale, voy a " + cmd.x() + " " + cmd.z());
            }
            case PARAR -> {
                agent.setPaused(true);
                sender.send(client, "listo, me quedo aca");
            }
            case SEGUIR -> {
                agent.setPaused(false);
                sender.send(client, "sigo viaje");
            }
            case TUMBA -> request(client, List.of(Order.of(Order.Type.TUMBA)), "dale, voy por mis cosas");
            case ESTADO -> sender.send(client, statusLine());
        }
        stateFile.save(memory.saved);
    }

    private void request(MinecraftClient client, List<Order> orders, String answer) {
        String no = agent.command(orders, last);
        requested.clear();
        if (no == null) requested.addAll(orders);
        sender.send(client, no == null ? answer : "no puedo: " + no);
    }

    /** Posicion de un jugador a la vista, o null. */
    private static Pos whereIs(MinecraftClient client, String player) {
        if (client.world == null) return null;
        return client.world.getPlayers().stream()
                .filter(p -> p.getGameProfile().getName().equalsIgnoreCase(player)).findFirst()
                .map(p -> new Pos(p.getBlockX(), p.getBlockY(), p.getBlockZ())).orElse(null);
    }

    /** Pedido en palabras de un jugador autorizado: el modelo lo traduce a ordenes, o contesta si era charla. */
    @Override
    public void onRequest(String player, String message) {
        if (!BOT_MODE || last == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (interpreting != null) interpreting.cancel(true);
        CompletableFuture<OrderInterpreter.Result> asked = interpreter.interpret(player, message, last, memory);
        interpreting = asked;
        asked.thenAccept(r -> client.execute(() -> {
            if (asked != interpreting || last == null) return; // llego una orden mas nueva
            if (!r.error().isEmpty()) {
                DecisionLogger.log("ORDEN_CHAT", player + ": no la entendi (" + r.error() + ")");
                sender.send(client, "no te entendi, proba con algo como: ve a 100 200, tala, seguime o para");
            } else if (r.command() != null) {
                onOrder(r.command(), player);
            } else if (!r.plan().isEmpty()) {
                DecisionLogger.log("ORDEN_CHAT", player + ": " + r.plan());
                String doing = Narrator.doing(r.plan().get(0));
                request(client, r.plan(), doing.isEmpty() ? "dale" : "dale, " + doing);
            } else {
                onTalk(player, message);
            }
        }));
    }

    @Override
    public void onRefused(String player) {
        long now = System.currentTimeMillis();
        if (!BOT_MODE || now - lastRefusalMs < 60_000L) return;
        lastRefusalMs = now;
        sender.send(MinecraftClient.getInstance(), "a vos no te puedo hacer caso, " + player + ", no estas en mi lista");
    }

    /** Cuenta lo que hace y le avisa el resultado a quien lo pidio. */
    private final class Reporter implements AgentListener {
        @Override
        public void onStart(Order order, boolean fromModel, String why) {
            if (!requested.contains(order)) narrator.onStart(order, fromModel, why);
        }

        @Override
        public void onFinish(Order order, SkillResult result) {
            if (!requested.remove(order)) {
                narrator.onFinish(order, result);
                return;
            }
            if (!result.isOk()) requested.clear(); // el resto del pedido se cancela
            if (requested.isEmpty()) sender.send(MinecraftClient.getInstance(), Narrator.report(order, result));
        }

        @Override
        public void onReaction(Reaction reaction) {
            narrator.onReaction(reaction);
        }
    }

    private String statusLine() {
        WorldState s = last;
        if (s == null) return "recien arranco";
        return String.format(Locale.US, "en %d %d %d, faltan %dm, vida %.0f, hambre %d. %s", s.bx(), s.by(), s.bz(),
                Math.round(s.distTo(memory.targetX(), memory.targetZ())), s.hp, s.food,
                doing());
    }

    @Override
    public void onTalk(String player, String message) {
        if (!BOT_MODE || !config.autoReact || last == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        responder.reply(player, message, facts()).thenAccept(text -> {
            if (text != null && !text.isBlank()) client.execute(() -> sender.send(client, text));
        });
    }

    private ChatResponder.Facts facts() {
        return new ChatResponder.Facts(last.bx(), last.by(), last.bz(),
                (int) Math.round(last.distTo(memory.targetX(), memory.targetZ())), Math.round(last.hp),
                doing(), lastDeath, last.timeOfDay);
    }

    /** Lo que hace, en palabras. */
    private String doing() {
        Order o = agent.currentOrder();
        if (agent.currentReaction().active() || o == null) return agent.describe();
        String text = Narrator.doing(o);
        return text.isEmpty() ? (memory.saved.paused ? "quieto, me pidieron que pare" : "esperando") : text;
    }

    @Override
    public void onDeathMessage(String text) {
        deathText = text;
        deathTextMs = System.currentTimeMillis();
    }

    @Override
    public void onGrave(int x, int y, int z, String dim) {
        graveSeenMs = System.currentTimeMillis();
        boolean overworld = dim == null || dim.isBlank() || dim.toLowerCase(Locale.ROOT).contains("overworld");
        memory.saved.grave = overworld ? new Pos(x, y, z) : null;
        DecisionLogger.log("TUMBA", "Tumba en " + x + "," + y + "," + z + (overworld ? "" : " (otra dimension, la doy por perdida)"));
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("ai")
                        .then(ClientCommandManager.literal("status").executes(c -> {
                            c.getSource().sendFeedback(Text.literal("[Clanky v" + VERSION + "] " + statusLine()));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("stop").executes(c -> {
                            agent.setPaused(true);
                            c.getSource().sendFeedback(Text.literal("[Clanky] Detenido. /ai resume para seguir."));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("resume").executes(c -> {
                            agent.setPaused(false);
                            c.getSource().sendFeedback(Text.literal("[Clanky] Sigo."));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("goto")
                                .then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
                                        .then(ClientCommandManager.argument("z", IntegerArgumentType.integer()).executes(c -> {
                                            int x = IntegerArgumentType.getInteger(c, "x");
                                            int z = IntegerArgumentType.getInteger(c, "z");
                                            agent.setTarget(x, z);
                                            c.getSource().sendFeedback(Text.literal("[Clanky] Destino: " + x + " " + z));
                                            return 1;
                                        }))))));
    }
}
