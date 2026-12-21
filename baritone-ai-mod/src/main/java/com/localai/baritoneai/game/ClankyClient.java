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
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.llm.ChatResponder;
import com.localai.baritoneai.llm.LlmDecider;
import com.localai.baritoneai.llm.LlmTransport;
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
import java.util.Locale;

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
    private WorldState last;

    private boolean baritoneReady;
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
        reader = new WorldReader(ctx);
        BaritoneBody body = new BaritoneBody(client, baritone);
        LlmTransport transport = new LlmTransport(() -> config);
        responder = new ChatResponder(transport, () -> config);
        agent = new Agent(body, new GameSkillFactory(ctx, body, DecisionLogger::log), memory,
                new LlmDecider(transport), DecisionLogger::log);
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
        if (config.autonomousLife) {
            agent.tick(s);
        } else if (agent.currentOrder() != null) {
            agent.stopAll();
        }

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
        heartbeat(s, now);
    }

    private void tickDeath(MinecraftClient client, ClientPlayerEntity p, long now) {
        deadTicks++;
        if (deadTicks == 1) {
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
        boolean moved = fresh.targetX != config.targetX || fresh.targetZ != config.targetZ;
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
        switch (cmd.kind()) {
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
            case TUMBA -> {
                memory.graveTried = false;
                sender.send(client, memory.saved.grave == null ? "no tengo ninguna tumba pendiente"
                        : "si es de dia y esta cerca, voy por mis cosas");
            }
            case ESTADO -> sender.send(client, statusLine());
        }
        stateFile.save(memory.saved);
    }

    private String statusLine() {
        WorldState s = last;
        if (s == null) return "recien arranco";
        return String.format(Locale.US, "en %d %d %d, faltan %dm, vida %.0f, hambre %d. %s", s.bx(), s.by(), s.bz(),
                Math.round(s.distTo(memory.targetX(), memory.targetZ())), s.hp, s.food,
                agent.describe().toLowerCase(Locale.ROOT));
    }

    @Override
    public void onTalk(String player, String message) {
        if (!BOT_MODE || !config.autoReact || last == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        ChatResponder.Facts facts = new ChatResponder.Facts(last.bx(), last.by(), last.bz(),
                (int) Math.round(last.distTo(memory.targetX(), memory.targetZ())), Math.round(last.hp),
                agent.describe(), lastDeath, last.timeOfDay);
        responder.reply(player, message, facts).thenAccept(text -> {
            if (text != null && !text.isBlank()) client.execute(() -> sender.send(client, text));
        });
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
