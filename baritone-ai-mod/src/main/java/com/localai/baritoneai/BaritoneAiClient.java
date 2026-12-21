package com.localai.baritoneai;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BaritoneAiClient implements ClientModInitializer {
    private static final boolean HEADLESS = Boolean.getBoolean("baritoneai.headless");
    /** Version real del jar (de fabric.mod.json), para saber en el log que jar esta corriendo. */
    private static final String MOD_VERSION = net.fabricmc.loader.api.FabricLoader.getInstance()
            .getModContainer("baritoneai")
            .map(c -> c.getMetadata().getVersion().getFriendlyString())
            .orElse("?");
    private static final boolean BOT_MODE = HEADLESS || Boolean.getBoolean("baritoneai.bot");
    private static final Path AUTH_SECRET_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/.clanky_auth");
    private static final Pattern CHAT_SENDER_PATTERN = Pattern.compile("^(?:<([^>\\s]{2,20})>|\\[([^\\]\\s]{2,20})\\]|([A-Za-z0-9_]{2,20}):)\\s*(.+)$");
    private static final Pattern YIGD_GRAVE_PATTERN = Pattern.compile(
            "Your grave is located at X:\\s*(-?\\d+)\\s*/\\s*Y:\\s*(-?\\d+)\\s*/\\s*Z:\\s*(-?\\d+)\\s*/\\s*([a-z0-9_.:-]+)",
            Pattern.CASE_INSENSITIVE);

    private AiConfig config;
    private BotState botState;
    private final BaritoneBridge baritone = new BaritoneBridge();
    private final EmoteController emotes = new EmoteController();
    private final SurvivalReflexes reflexes = new SurvivalReflexes();
    private final SurvivalCrafter crafter = new SurvivalCrafter();
    private final HouseBuilder houseBuilder = new HouseBuilder();
    private final WorldInteractor worldInteractor = new WorldInteractor();
    private final MemoryStore memoryStore = new MemoryStore();
    private final StrategyRL strategyRL = new StrategyRL();
    private final LlmClient llm = new LlmClient();
    private static final Path GRAVES_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/clanky_graves.json");
    private static final com.google.gson.Gson GRAVES_GSON = new com.google.gson.GsonBuilder().setPrettyPrinting().create();

    private final Deque<String> recentChat = new ArrayDeque<>();
    private final Deque<String> lifeMemory = new ArrayDeque<>();
    private final List<DangerZone> dangerZones = new ArrayList<>();
    private static final long DANGER_ZONE_EXPIRY_MS = 20L * 60L * 1000L;
    private final List<GraveEntry> pendingGraves = new ArrayList<>();
    private static final long GRAVE_EXPIRY_MS = 45L * 60L * 1000L;
    private BlockPos lastRequestedGravePos = null;
    private final Deque<SentEntry> sentRecently = new ArrayDeque<>();
    private final Deque<SentEntry> recentPublicChats = new ArrayDeque<>();
    private final Deque<Long> pendingJoinGreetings = new ArrayDeque<>();
    private String currentSubgoal = "Recien llegado";
    private String lastInboundMsg = "";
    private long lastInboundMs = 0L;
    private long lastChatSentMs = 0L;
    private long lastAutoReactMs = 0L;
    private long lastLifeTickMs = 0L;
    private long lastAutonomousChatMs = 0L;
    private long lastStuckCheckMs = 0L;
    private long lastDangerAvoidMs = 0L;
    private long lastConfigCheckMs = 0L;
    private long lastHeartbeatMs = 0L;
    private long lastConfigMtime = 0L;
    private double lastStuckX = 0.0;
    private double lastStuckY = 0.0;
    private double lastStuckZ = 0.0;
    private int stuckStrikes = 0;
    private boolean baritoneDefaultsApplied = false;
    private float lastKnownHealth = -1.0f;
    private double lastWalkX = Double.NaN;
    private double lastWalkZ = Double.NaN;
    private int sameCmdStrikes = 0;
    private String lastIssuedBaritone = "";
    private int lastIssuedX = 0;
    private int lastIssuedZ = 0;
    private int lastBedCheckpointZ = Integer.MIN_VALUE;
    private long lastBedScanMs = 0L;
    private long lastNightSleepAttemptMs = 0L;
    private volatile String lastBedRefusal = null;
    private volatile String lastBedRefusalKey = null;
    private volatile long lastBedRefusalMs = 0L;
    private boolean lastActionFailed = false;
    private int offHeadingWalkTicks = 0;

    private String lastDeathCause = "";
    private long lastDeathCauseMs = 0L;
    private String lastRecordedDeathSummary = "";
    private boolean pendingPostDeathReplan = false;
    private int postDeathReplanTicks = -1;

    private int joinGreetingTicks = -1;
    private int deathRespawnTicks = -1;
    private String lastLoggedScreen = "";
    private boolean joinGreetingSent = false;
    private boolean authPending = false;
    private int authAttempts = 0;
    private long lastAuthAttemptMs = 0L;
    private long lastAuthPromptMs = 0L;
    private long lastDeniedShortcutLogMs = 0L;

    private record SentEntry(String text, long timeMs) {}

    private static class DangerZone {
        int x;
        int y;
        int z;
        String dimension;
        String cause;
        long timestampMs;
        int deaths;
        int radius;

        DangerZone(int x, int y, int z, String dimension, String cause, long timestampMs, int deaths, int radius) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.cause = cause;
            this.timestampMs = timestampMs;
            this.deaths = deaths;
            this.radius = radius;
        }
    }

    static final int MAX_GRAVE_ATTEMPTS = 3;

    static class GraveEntry {
        int x;
        int y;
        int z;
        String dimension;
        long timestampMs;
        int attempts;
        long cooldownUntilMs;

        GraveEntry(int x, int y, int z, String dimension, long timestampMs) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.timestampMs = timestampMs;
            this.attempts = 0;
            this.cooldownUntilMs = 0L;
        }
    }

    @Override
    public void onInitializeClient() {
        config = AiConfig.load();
        botState = BotState.loadOrMigrate(BotState.STATE_PATH, config);
        botState.applyTo(config);
        memoryStore.load();
        strategyRL.load();
        loadGraves();
        lastConfigMtime = getConfigMtime();
        lastConfigCheckMs = System.currentTimeMillis();

        registerCommands();
        registerConnectionListeners();
        registerChatListeners();
        registerTickListener();

        int gameplayMods = ModKnowledge.getLoadedGameplayModCount();
        ClankyLog.out("[BaritoneAI] Mod client-side v" + MOD_VERSION + " cargado. Endpoint=" + config.endpoint
                + " Modelo=" + config.model + " Persona=" + config.persona + " Trigger=" + config.triggerWord
                + " VidaAutonoma=" + config.autonomousLife + " HasHome=" + config.hasHome
                + " ModsDetectados=" + gameplayMods);
        DecisionLogger.log("INICIO", "v" + MOD_VERSION + " modeloConfig=" + config.model + " persona=" + config.persona
                + " vidaAutonoma=" + config.autonomousLife + " hasHome=" + config.hasHome
                + " mods=" + gameplayMods + " mainGoal=\"" + config.mainGoal
                + "\" shortGoal=\"" + config.shortTermGoal + "\" mediumGoal=\"" + config.mediumTermGoal + "\"");
        if (HEADLESS) {
            ClankyLog.out("[BaritoneAI] Modo HEADLESS activo (renderWorld y audio desactivados).");
        } else if (BOT_MODE) {
            ClankyLog.out("[BaritoneAI] Modo VISUAL BOT activo (render GPU activo, EasyAuth, vida autonoma y reflejos activos).");
        }
    }

    private void registerConnectionListeners() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            String playerName = client.player != null ? client.player.getName().getString() : config.triggerWord;
            ClankyLog.out("[BaritoneAI] Conectado al mundo/servidor como '" + playerName + "'.");
            joinGreetingTicks = 200; // ~10s tras entrar
            joinGreetingSent = false;
            deathRespawnTicks = -1;
            lastKnownHealth = -1.0f;
            authPending = false;
            authAttempts = 0;
            lastAuthAttemptMs = 0L;
            lastAuthPromptMs = 0L;
            baritoneDefaultsApplied = false;
            stuckStrikes = 0;
            lastStuckCheckMs = System.currentTimeMillis();
            lastLifeTickMs = System.currentTimeMillis();
            currentSubgoal = "Recien llegado";
            lastWalkX = Double.NaN;
            lastWalkZ = Double.NaN;
            offHeadingWalkTicks = 0;
            pendingPostDeathReplan = false;
            postDeathReplanTicks = -1;
            crafter.reset();
            houseBuilder.reset();
            worldInteractor.reset(client);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ClankyLog.out("[BaritoneAI] Desconectado del mundo/servidor.");
            synchronized (pendingJoinGreetings) {
                pendingJoinGreetings.clear();
            }
            joinGreetingTicks = -1;
            joinGreetingSent = false;
            deathRespawnTicks = -1;
            authPending = false;
            authAttempts = 0;
            lastAuthAttemptMs = 0L;
            lastAuthPromptMs = 0L;
            baritoneDefaultsApplied = false;
            stuckStrikes = 0;
            lastWalkX = Double.NaN;
            lastWalkZ = Double.NaN;
            offHeadingWalkTicks = 0;
            pendingPostDeathReplan = false;
            postDeathReplanTicks = -1;
            baritone.cancel();
            emotes.stop(client);
            reflexes.reset(client);
            crafter.reset();
            houseBuilder.reset();
            worldInteractor.reset(client);
        });
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommandManager.literal("ai")
                    .then(ClientCommandManager.literal("help").executes(ctx -> {
                        printHelp(ctx.getSource());
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("status").executes(ctx -> {
                        printStatus(ctx.getSource());
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("reload").executes(ctx -> {
                        config = AiConfig.loadQuiet();
                        botState.applyTo(config);
                        lastConfigMtime = getConfigMtime();
                        llm.clearHistory();
                        lastLifeTickMs = 0L;
                        DecisionLogger.log("CONFIG", "Recarga manual via /ai reload -> persona=" + config.persona
                                + " vida=" + config.autonomousLife + " main=\"" + config.mainGoal
                                + "\" short=\"" + config.shortTermGoal + "\" medium=\"" + config.mediumTermGoal + "\"");
                        ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Config recargada. Persona: " + config.persona
                                + " | MainGoal: " + config.mainGoal));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("stop").executes(ctx -> {
                        boolean cancelled = baritone.cancel();
                        emotes.stop(MinecraftClient.getInstance());
                        worldInteractor.reset(MinecraftClient.getInstance());
                        ctx.getSource().sendFeedback(Text.literal("§e[BaritoneAI] Detenido (Baritone=" + cancelled + ")."));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("persona")
                            .then(ClientCommandManager.argument("nombre", StringArgumentType.word()).executes(ctx -> {
                                String p = StringArgumentType.getString(ctx, "nombre").toLowerCase(Locale.ROOT);
                                if (!isValidPersona(p)) {
                                    ctx.getSource().sendError(Text.literal("Personas validas: realista, explorador, guardaespaldas, caotico, normal"));
                                    return 0;
                                }
                                config.persona = p;
                                saveConfig();
                                llm.clearHistory();
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Persona cambiada a: §f" + p));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("auto")
                            .then(ClientCommandManager.argument("estado", StringArgumentType.word()).executes(ctx -> {
                                String val = StringArgumentType.getString(ctx, "estado").toLowerCase(Locale.ROOT);
                                if (!val.equals("on") && !val.equals("off")) {
                                    ctx.getSource().sendError(Text.literal("Usa: /ai auto on | off"));
                                    return 0;
                                }
                                config.autoReact = val.equals("on");
                                saveConfig();
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Auto-reaccion: §f" + (config.autoReact ? "ON" : "OFF")));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("listen")
                            .then(ClientCommandManager.argument("modo", StringArgumentType.word()).executes(ctx -> {
                                String mode = StringArgumentType.getString(ctx, "modo").toLowerCase(Locale.ROOT);
                                if (!mode.equals("trigger") && !mode.equals("all") && !mode.equals("off")) {
                                    ctx.getSource().sendError(Text.literal("Usa: /ai listen trigger | all | off"));
                                    return 0;
                                }
                                config.listenMode = mode;
                                saveConfig();
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Modo escucha de chat: §f" + mode));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("silent")
                            .then(ClientCommandManager.argument("estado", StringArgumentType.word()).executes(ctx -> {
                                String val = StringArgumentType.getString(ctx, "estado").toLowerCase(Locale.ROOT);
                                if (!val.equals("on") && !val.equals("off")) {
                                    ctx.getSource().sendError(Text.literal("Usa: /ai silent on | off"));
                                    return 0;
                                }
                                config.sendToServerChat = val.equals("off");
                                saveConfig();
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Modo silencio (solo chat local): §f" + (!config.sendToServerChat ? "ON" : "OFF")));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("life")
                            .then(ClientCommandManager.argument("estado", StringArgumentType.word()).executes(ctx -> {
                                String val = StringArgumentType.getString(ctx, "estado").toLowerCase(Locale.ROOT);
                                if (!val.equals("on") && !val.equals("off")) {
                                    ctx.getSource().sendError(Text.literal("Usa: /ai life on | off"));
                                    return 0;
                                }
                                config.autonomousLife = val.equals("on");
                                saveConfig();
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Vida autonoma: §f" + (config.autonomousLife ? "ON" : "OFF")));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("goal")
                            .then(ClientCommandManager.argument("objetivo", StringArgumentType.greedyString()).executes(ctx -> {
                                String g = StringArgumentType.getString(ctx, "objetivo").trim();
                                if (g.equalsIgnoreCase("default") || g.equalsIgnoreCase("reset")) {
                                    g = AiConfig.DEFAULT_MAIN_GOAL;
                                }
                                config.mainGoal = g;
                                saveConfig();
                                llm.clearHistory();
                                lastLifeTickMs = 0L;
                                DecisionLogger.log("CONTROL", "/ai goal -> " + g);
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Objetivo general (mainGoal) actualizado: §f" + g));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("short")
                            .then(ClientCommandManager.argument("objetivo", StringArgumentType.greedyString()).executes(ctx -> {
                                String g = StringArgumentType.getString(ctx, "objetivo").trim();
                                if (g.equalsIgnoreCase("clear") || g.equalsIgnoreCase("ninguno") || g.equalsIgnoreCase("none")) {
                                    g = "";
                                }
                                config.shortTermGoal = g;
                                saveConfig();
                                llm.clearHistory();
                                lastLifeTickMs = 0L;
                                DecisionLogger.log("CONTROL", "/ai short -> " + (g.isEmpty() ? "(vacio)" : g));
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Objetivo a corto plazo: §f" + (g.isEmpty() ? "(ninguno)" : g)));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("medium")
                            .then(ClientCommandManager.argument("objetivo", StringArgumentType.greedyString()).executes(ctx -> {
                                String g = StringArgumentType.getString(ctx, "objetivo").trim();
                                if (g.equalsIgnoreCase("clear") || g.equalsIgnoreCase("ninguno") || g.equalsIgnoreCase("none")) {
                                    g = "";
                                }
                                config.mediumTermGoal = g;
                                saveConfig();
                                llm.clearHistory();
                                lastLifeTickMs = 0L;
                                DecisionLogger.log("CONTROL", "/ai medium -> " + (g.isEmpty() ? "(vacio)" : g));
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Objetivo a mediano plazo: §f" + (g.isEmpty() ? "(ninguno)" : g)));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("goals").executes(ctx -> {
                        ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Jerarquia de objetivos:"
                                + "\n §7- General (mainGoal): §f" + config.mainGoal
                                + "\n §7- Corto plazo: §f" + (config.shortTermGoal.isEmpty() ? "(ninguno)" : config.shortTermGoal)
                                + "\n §7- Mediano plazo: §f" + (config.mediumTermGoal.isEmpty() ? "(ninguno)" : config.mediumTermGoal)
                                + "\n §7- Plan actual: §f" + currentSubgoal));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("interact")
                            .then(ClientCommandManager.argument("objetivo", StringArgumentType.greedyString()).executes(ctx -> {
                                MinecraftClient client = MinecraftClient.getInstance();
                                String raw = StringArgumentType.getString(ctx, "objetivo").trim();
                                String act = (raw.startsWith("interact ") || raw.startsWith("inspect ")
                                        || raw.startsWith("use_item ") || raw.startsWith("hunt ")
                                        || raw.equalsIgnoreCase("sleep") || raw.equalsIgnoreCase("recover_grave")) ? raw : ("interact " + raw);
                                String ran = executeAiAction(client, act);
                                if (!ran.isEmpty()) {
                                    ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Accion iniciada: §f" + ran));
                                    return 1;
                                }
                                ctx.getSource().sendError(Text.literal("[BaritoneAI] No encontre objetivo seguro para: " + act));
                                return 0;
                            })))
                    .then(ClientCommandManager.literal("sethome").executes(ctx -> {
                        MinecraftClient client = MinecraftClient.getInstance();
                        if (client.player == null) return 0;
                        config.homeX = client.player.getBlockX();
                        config.homeY = client.player.getBlockY();
                        config.homeZ = client.player.getBlockZ();
                        config.hasHome = true;
                        houseBuilder.reset();
                        saveHome();
                        DecisionLogger.log("CONTROL", "/ai sethome -> (" + config.homeX + "," + config.homeY + "," + config.homeZ + ")");
                        ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Hogar fijado en: §f"
                                + config.homeX + ", " + config.homeY + ", " + config.homeZ));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("clearhome").executes(ctx -> {
                        config.hasHome = false;
                        houseBuilder.reset();
                        saveHome();
                        llm.clearHistory();
                        lastLifeTickMs = 0L;
                        DecisionLogger.log("CONTROL", "/ai clearhome -> hogar borrado, mision conseguir casa activa");
                        ctx.getSource().sendFeedback(Text.literal("§e[BaritoneAI] Hogar borrado. Clanky saldra a conseguir/construir una casa propia."));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("buildhouse").executes(ctx -> {
                        MinecraftClient client = MinecraftClient.getInstance();
                        if (client.player == null) return 0;
                        if (config.hasHome) {
                            ctx.getSource().sendFeedback(Text.literal("§e[BaritoneAI] Ya tiene hogar fijado. Usa /ai clearhome primero si queres que construya otra casa."));
                            return 1;
                        }
                        int ready = HouseBuilder.countReadyBuildingBlocks(client.player);
                        int pot = HouseBuilder.countPotentialBuildingBlocks(client.player);
                        houseBuilder.requestBuildNow();
                        DecisionLogger.log("CONTROL", "/ai buildhouse solicitado (listos=" + ready + ", potenciales=" + pot + ")");
                        ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Construccion solicitada (bloques listos="
                                + ready + ", potenciales=" + pot + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + ")."));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("long")
                            .then(ClientCommandManager.argument("plan", StringArgumentType.greedyString()).executes(ctx -> {
                                String lp = StringArgumentType.getString(ctx, "plan").trim();
                                config.longTermPlan = lp;
                                saveConfig();
                                DecisionLogger.log("CONTROL", "/ai long -> " + lp);
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Plan a largo plazo: §f" + lp));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("mem")
                            .executes(ctx -> {
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] " + memoryStore.formatAllSummary()));
                                return 1;
                            })
                            .then(ClientCommandManager.literal("up")
                                    .then(ClientCommandManager.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                                        int id = IntegerArgumentType.getInteger(ctx, "id");
                                        boolean ok = memoryStore.vote(id, 1);
                                        ctx.getSource().sendFeedback(Text.literal(ok ? "§a[Mem] +1 a #" + id : "§c[Mem] No existe #" + id));
                                        return ok ? 1 : 0;
                                    })))
                            .then(ClientCommandManager.literal("down")
                                    .then(ClientCommandManager.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                                        int id = IntegerArgumentType.getInteger(ctx, "id");
                                        boolean ok = memoryStore.vote(id, -1);
                                        ctx.getSource().sendFeedback(Text.literal(ok ? "§e[Mem] -1 a #" + id : "§c[Mem] No existe #" + id));
                                        return ok ? 1 : 0;
                                    })))
                            .then(ClientCommandManager.literal("del")
                                    .then(ClientCommandManager.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                                        int id = IntegerArgumentType.getInteger(ctx, "id");
                                        boolean ok = memoryStore.delete(id);
                                        ctx.getSource().sendFeedback(Text.literal(ok ? "§e[Mem] Eliminada #" + id : "§c[Mem] No existe #" + id));
                                        return ok ? 1 : 0;
                                    })))
                            .then(ClientCommandManager.literal("add")
                                    .then(ClientCommandManager.argument("texto", StringArgumentType.greedyString()).executes(ctx -> {
                                        String txt = StringArgumentType.getString(ctx, "texto").trim();
                                        MinecraftClient mc = MinecraftClient.getInstance();
                                        boolean hp = mc.player != null;
                                        MemoryStore.MemoryEntry me = memoryStore.addOrUpvote(txt, "manual", hp,
                                                hp ? mc.player.getBlockX() : 0, hp ? mc.player.getBlockY() : 0, hp ? mc.player.getBlockZ() : 0);
                                        if (me != null) {
                                            ctx.getSource().sendFeedback(Text.literal("§a[Mem] Guardada #" + me.id + " (+" + me.score + "): " + me.text));
                                            return 1;
                                        }
                                        return 0;
                                    }))))
                    .then(ClientCommandManager.literal("chest").executes(ctx -> {
                        MinecraftClient client = MinecraftClient.getInstance();
                        if (client.player == null) return 0;
                        BlockPos hp = client.player.getBlockPos();
                        if (worldInteractor.startUseOwnChest(client, baritone, hp)) {
                            DecisionLogger.log("CONTROL", "/ai chest");
                            ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Yendo a abrir cofre cercano."));
                            return 1;
                        }
                        ctx.getSource().sendError(Text.literal("[BaritoneAI] No encontre cofre/barril cerca."));
                        return 0;
                    }))
                    .then(ClientCommandManager.literal("grave").executes(ctx -> {
                        MinecraftClient client = MinecraftClient.getInstance();
                        if (client.player == null || client.world == null) return 0;
                        String dim = client.world.getRegistryKey().getValue().toString();
                        GraveEntry g = findLatestGrave(dim, System.currentTimeMillis(), true);
                        if (g == null) {
                            ctx.getSource().sendError(Text.literal("[BaritoneAI] No tengo ninguna tumba pendiente en esta dimension."));
                            return 0;
                        }
                        BlockPos gp = new BlockPos(g.x, g.y, g.z);
                        if (worldInteractor.startRecoverGrave(client, baritone, gp)) {
                            lastRequestedGravePos = gp;
                            DecisionLogger.log("CONTROL", "/ai grave -> (" + g.x + "," + g.y + "," + g.z + ")");
                            ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Yendo a recuperar tumba en §f" + g.x + ", " + g.y + ", " + g.z));
                            return 1;
                        }
                        ctx.getSource().sendError(Text.literal("[BaritoneAI] No pude iniciar recuperacion de tumba."));
                        return 0;
                    }))
                    .then(ClientCommandManager.literal("radius")
                            .then(ClientCommandManager.argument("metros", IntegerArgumentType.integer(30, 500)).executes(ctx -> {
                                int r = IntegerArgumentType.getInteger(ctx, "metros");
                                config.maxHomeRadius = r;
                                saveConfig();
                                ctx.getSource().sendFeedback(Text.literal("§b[BaritoneAI] Radio maximo de hogar: §f" + r + "m"));
                                return 1;
                            })))
                    .then(ClientCommandManager.literal("dangers").executes(ctx -> {
                        pruneExpiredDangerZones(System.currentTimeMillis());
                        synchronized (dangerZones) {
                            if (dangerZones.isEmpty()) {
                                ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] No hay zonas peligrosas registradas."));
                            } else {
                                StringBuilder sb = new StringBuilder("§e[BaritoneAI] Zonas peligrosas activas:");
                                long now = System.currentTimeMillis();
                                for (DangerZone dz : dangerZones) {
                                    long mins = Math.max(0L, (now - dz.timestampMs) / 60000L);
                                    sb.append("\n §7- (").append(dz.x).append(",").append(dz.y).append(",").append(dz.z)
                                            .append(") r=").append(dz.radius).append("m | ").append(dz.cause)
                                            .append(" (muertes=").append(dz.deaths).append(", hace ").append(mins).append("m)");
                                }
                                ctx.getSource().sendFeedback(Text.literal(sb.toString()));
                            }
                        }
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("cleardangers").executes(ctx -> {
                        synchronized (dangerZones) {
                            dangerZones.clear();
                        }
                        ctx.getSource().sendFeedback(Text.literal("§a[BaritoneAI] Zonas peligrosas limpiadas."));
                        return 1;
                    }))
                    .then(ClientCommandManager.argument("orden", StringArgumentType.greedyString()).executes(ctx -> {
                        String order = StringArgumentType.getString(ctx, "orden");
                        handleDirectOrder(order);
                        return 1;
                    }));

            dispatcher.register(root);
        });
    }

    private void registerChatListeners() {
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
            String text = message.getString();
            String senderName = sender != null ? sender.getName() : "";
            onIncomingMessage(text, senderName, false);
        });

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            onBedRefusalMessage(message); // los rechazos de cama llegan como overlay (barra de accion)
            if (overlay) return;
            onPlayerJoinMessage(message);
            onIncomingMessage(message.getString(), "", true);
        });
    }

    private void registerTickListener() {
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (client.player == null || client.world == null) return;
            reflexes.onStartClientTick(client);
            worldInteractor.onStartClientTick(client);
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            emotes.tick(client);
            logScreenChange(client.currentScreen);
            if (client.player == null || client.world == null) return;

            if (BOT_MODE && (client.player.isDead() || client.currentScreen instanceof DeathScreen)) {
                if (deathRespawnTicks < 0) {
                    deathRespawnTicks = 60; // ~3s antes de respawnear
                    baritone.cancel();
                    emotes.stop(client);
                    reflexes.reset(client);
                    crafter.reset();
                    houseBuilder.reset();
                    boolean wasRecoveringGrave = worldInteractor.isRecoveringGrave();
                    BlockPos recoveringTarget = worldInteractor.getActiveTargetPos();
                    worldInteractor.reset(client);
                    recordDeathZone(client, wasRecoveringGrave, recoveringTarget);
                    ClankyLog.out("[BaritoneAI] Clanky murio; programando auto-respawn en 3s.");
                } else if (deathRespawnTicks > 0) {
                    deathRespawnTicks--;
                } else {
                    deathRespawnTicks = -1;
                    client.player.requestRespawn();
                    client.setScreen(null);
                    postDeathReplanTicks = 50; // ~2.5s tras respawnear para replanear lejos del peligro
                }
                return;
            } else {
                deathRespawnTicks = -1;
            }

            logHeartbeat(client);

            if (authPending) {
                if (authAttempts > 0 && lastAuthPromptMs > 0L
                        && (System.currentTimeMillis() - lastAuthPromptMs) > 15000L) {
                    authPending = false;
                    if (!joinGreetingSent) {
                        joinGreetingTicks = 40;
                    }
                    ClankyLog.out("[BaritoneAI] EasyAuth: sin nuevos prompts tras 15s, asumiendo sesion autenticada.");
                } else {
                    return;
                }
            }

            if (joinGreetingTicks > 0) {
                joinGreetingTicks--;
                if (joinGreetingTicks == 0) {
                    joinGreetingTicks = -1;
                    if (BOT_MODE && config.sendToServerChat && !joinGreetingSent) {
                        joinGreetingSent = true;
                        ClankyLog.out("[BaritoneAI] Enviando saludo inicial de Clanky...");
                        triggerLlm(client, "Acabas de entrar al servidor. Tira un saludo corto y natural en el chat (como un jugador real, sin exclamaciones exageradas ni hablar en tercera persona) mencionando brevemente que vas a hacer segun el entorno.", false, false);
                    }
                }
            }

            if (BOT_MODE) {
                tickJoinGreetings(client);
                if (!baritoneDefaultsApplied && baritone.isAvailable()) {
                    baritoneDefaultsApplied = true;
                    baritone.applySafeDefaults();
                    ClankyLog.out("[BaritoneAI] Ajustes seguros de Baritone aplicados (autoTool/allowInventory/allowPlace/buildInLayers/avoidance/sprint/parkour).");
                }
                reflexes.tick(client, baritone, emotes);
                boolean houseBuilding = houseBuilder.isBuilding(baritone);
                if (config.autonomousLife && !reflexes.isBusyWithLook() && !worldInteractor.isBusy()) {
                    crafter.tick(client, baritone, config, houseBuilding);
                }
                if (config.autonomousLife && !authPending && !reflexes.isEating()
                        && !reflexes.isBusyWithLook() && !crafter.isBusy() && !worldInteractor.isBusy()) {
                    String curDim = client.world.getRegistryKey().getValue().toString();
                    HouseBuilder.HouseEvent houseEv = houseBuilder.tick(client, baritone, config,
                            (hx, hz) -> isInsideDangerZone(curDim, hx, hz));
                    handleHouseEvent(client, houseEv);
                }
                houseBuilding = houseBuilder.isBuilding(baritone);
                if (worldInteractor.isObservingScreen() && (reflexes.isBusyWithLook() || hasImmediateHostileThreat(client, 5.5f))) {
                    worldInteractor.reset(client);
                }
                if (!authPending && !reflexes.isEating() && !reflexes.isBusyWithLook()
                        && !crafter.isBusy() && !houseBuilding) {
                    WorldInteractor.InteractionEvent interEv = worldInteractor.tick(client, baritone);
                    handleInteractionEvent(client, interEv);
                }
                if (!crafter.isBusy() && !houseBuilding && !worldInteractor.isControllingLook()) {
                    updateForwardGaze(client);
                }
                if (config.autonomousLife && !authPending && !worldInteractor.isBusy() && !crafter.isBusy()
                        && !houseBuilding && !reflexes.isBusyWithLook()
                        && (System.currentTimeMillis() - lastBedScanMs) >= 4000L) {
                    lastBedScanMs = System.currentTimeMillis();
                    int curZ = client.player.getBlockZ();
                    boolean needCheckpoint = (client.player.getBlockY() >= 58)
                            && ((lastBedCheckpointZ == Integer.MIN_VALUE) || Math.abs(curZ - lastBedCheckpointZ) >= 100);
                    String bedDim = client.world.getRegistryKey().getValue().toString();
                    if (needCheckpoint && worldInteractor.startSleep(client, baritone,
                            (x, z) -> isInsideDangerZone(bedDim, x, z))) {
                        DecisionLogger.log("CHECKPOINT", "Auto-checkpoint: yendo a cama cercana en Z=" + curZ);
                    } else {
                        tryNightSleep(client, bedDim);
                        if (!worldInteractor.isBusy()) {
                            tickOwnBedAtDawn(client);
                        }
                    }
                }
            }
            if (!BOT_MODE && worldInteractor.isBusy() && !authPending) {
                WorldInteractor.InteractionEvent interEv = worldInteractor.tick(client, baritone);
                handleInteractionEvent(client, interEv);
            }

            long now = System.currentTimeMillis();
            pruneExpiredDangerZones(now);

            // Auto-hot-reload de clanky_ai_config.json cada 5s (cambios en vivo sin reiniciar)
            if ((now - lastConfigCheckMs) >= 5000L) {
                lastConfigCheckMs = now;
                long curMtime = getConfigMtime();
                if (curMtime > 0L && curMtime != lastConfigMtime) {
                    AiConfig reloaded = AiConfig.loadQuietOrNull(AiConfig.CONFIG_PATH);
                    if (reloaded != null) {
                        boolean prevHasHome = config.hasHome;
                        boolean prevAutonomous = config.autonomousLife;
                        config = reloaded;
                        botState.applyTo(config); // la casa viene de clanky_state.json
                        lastConfigMtime = curMtime;
                        ClankyLog.info("CONFIG", "Recargada: maxTokens=" + config.maxTokens + " temp=" + config.temperature
                                + " thinking=" + config.enableThinking + " listen=" + config.listenMode
                                + " vida=" + config.autonomousLife + " controllers=" + config.chatControllers);
                        if (prevHasHome != config.hasHome) {
                            houseBuilder.reset();
                        }
                        if (prevAutonomous && !config.autonomousLife) {
                            if (baritone.isPathing()) baritone.cancel();
                            worldInteractor.reset(client);
                        }
                        llm.clearHistory();
                        lastLifeTickMs = 0L;
                        ClankyLog.out("[BaritoneAI] Config recargada en vivo desde disco (persona="
                                + config.persona + ", vida=" + config.autonomousLife + ", hasHome=" + config.hasHome
                                + ", mainGoal=" + config.mainGoal + ").");
                        DecisionLogger.log("CONFIG", "Hot-reload automatico: persona=" + config.persona
                                + " vida=" + config.autonomousLife + " hasHome=" + config.hasHome
                                + " main=\"" + config.mainGoal + "\" short=\"" + config.shortTermGoal
                                + "\" medium=\"" + config.mediumTermGoal + "\"");
                        localFeedback("§a[BaritoneAI] Config actualizada en vivo (persona=" + config.persona + ", hasHome=" + config.hasHome + ").");
                    }
                }
            }

            // Replan inteligente post-respawn (lejos de la zona donde murio)
            if (BOT_MODE && pendingPostDeathReplan && postDeathReplanTicks > 0 && client.player.isAlive()) {
                postDeathReplanTicks--;
                if (postDeathReplanTicks == 0) {
                    postDeathReplanTicks = -1;
                    pendingPostDeathReplan = false;
                    if (config.autonomousLife && !llm.isBusy()) {
                        lastLifeTickMs = now;
                        boolean canSpeakPublic = (now - lastAutonomousChatMs) >= config.autonomousChatCooldownSeconds * 1000L;
                        String goal = buildPostDeathPrompt(canSpeakPublic);
                        triggerLlm(client, goal, false, true);
                    }
                }
            }

            // Repulsor vivo anti-retorno a zonas peligrosas mientras camina (desvio tangencial)
            if (BOT_MODE && config.autonomousLife && client.player.isAlive()
                    && baritone.isPathing() && !worldInteractor.isRecoveringGrave()
                    && (now - lastDangerAvoidMs) >= 15000L) {
                DangerZone nearbyDanger = findTooCloseDangerZone(client.world.getRegistryKey().getValue().toString(),
                        client.player.getBlockX(), client.player.getBlockZ(), now);
                if (nearbyDanger != null) {
                    lastDangerAvoidMs = now;
                    int[] esc = computeTangentialEscapeXZ(
                            client.player.getBlockX(), client.player.getBlockZ(),
                            nearbyDanger.x, nearbyDanger.z, nearbyDanger.radius + 18,
                            config.hasHome, config.homeX, config.homeZ);
                    baritone.cancel();
                    boolean ok = baritone.executeSafe("goto " + esc[0] + " " + esc[1]);
                    ClankyLog.out("[BaritoneAI] Anti-muerte: evitando zona peligrosa ("
                            + nearbyDanger.x + "," + nearbyDanger.y + "," + nearbyDanger.z
                            + "), desvio tangencial a (" + esc[0] + "," + esc[1] + ") ok=" + ok);
                    DecisionLogger.log("ANTI-MUERTE", "Desvio tangencial desde ("
                            + nearbyDanger.x + "," + nearbyDanger.z + ") hacia (" + esc[0] + "," + esc[1] + ")");
                }
            }

            // Recuperacion si Baritone queda atascado sin avanzar (sin cancelar construccion o interaccion activa)
            if (BOT_MODE && config.autonomousLife) {
                if (baritone.isPathing() && !houseBuilder.isBuilding(baritone) && !worldInteractor.isBusy()) {
                    if ((now - lastStuckCheckMs) >= 20000L) {
                        double dx = client.player.getX() - lastStuckX;
                        double dy = client.player.getY() - lastStuckY;
                        double dz = client.player.getZ() - lastStuckZ;
                        double movedSq = dx * dx + dy * dy + dz * dz;
                        if (lastStuckCheckMs > 0L && movedSq < 2.25) {
                            stuckStrikes++;
                            if (stuckStrikes >= 2) {
                                stuckStrikes = 0;
                                baritone.cancel();
                                ClankyLog.out("[BaritoneAI] Clanky atascado; cancelando ruta para replanear.");
                                lastLifeTickMs = 0L;
                            }
                        } else {
                            stuckStrikes = 0;
                        }
                        lastStuckCheckMs = now;
                        lastStuckX = client.player.getX();
                        lastStuckY = client.player.getY();
                        lastStuckZ = client.player.getZ();
                    }
                } else {
                    stuckStrikes = 0;
                    lastStuckCheckMs = now;
                    lastStuckX = client.player.getX();
                    lastStuckY = client.player.getY();
                    lastStuckZ = client.player.getZ();
                }
            }

            if (config.autoReact) {
                float hp = client.player.getHealth();
                boolean suddenDamage = (lastKnownHealth > 0.0f && (lastKnownHealth - hp) >= 4.0f);
                lastKnownHealth = hp;

                if ((now - lastAutoReactMs) >= config.autoCooldownSeconds * 1000L && !llm.isBusy()) {
                    boolean creeperNear = false;
                    for (Entity e : client.world.getEntities()) {
                        if (e instanceof CreeperEntity && e.distanceTo(client.player) < 7.0f) {
                            creeperNear = true;
                            break;
                        }
                    }

                    if (creeperNear || suddenDamage) {
                        lastAutoReactMs = now;
                        String event = creeperNear
                                ? "EVENTO URGENTE: Hay un Creeper a menos de 7 bloques de ti."
                                : "EVENTO: Acabas de recibir un golpe fuerte y tienes " + String.format(Locale.US, "%.1f", hp) + " de vida.";
                        triggerLlm(client, event, false, false);
                    }
                }
            }

            // Bucle autonomo de vida en el mundo (no interrumpir si esta construyendo, interactuando o replaneando tras morir)
            if (BOT_MODE && config.autonomousLife && !authPending && !pendingPostDeathReplan && !llm.isBusy()
                    && !reflexes.isEating() && !crafter.isBusy()
                    && !houseBuilder.isBuilding(baritone) && !worldInteractor.isBusy()) {
                boolean pathing = baritone.isPathing();
                long intervalMs = pathing
                        ? config.walkingCycleSeconds * 1000L
                        : config.lifeCycleSeconds * 1000L;

                String curDim = client.world.getRegistryKey().getValue().toString();
                double homeDist = Math.hypot(client.player.getBlockX() - config.homeX,
                        client.player.getBlockZ() - config.homeZ);
                boolean homeIsDangerous = config.hasHome && isInsideDangerZone(curDim, config.homeX, config.homeZ);
                boolean tooFarHome = config.hasHome && !homeIsDangerous && homeDist > (config.maxHomeRadius + 25);

                if ((now - lastLifeTickMs) >= intervalMs || (tooFarHome && !pathing && (now - lastLifeTickMs) >= 25000L)) {
                    lastLifeTickMs = now;
                    boolean canSpeakPublic = (now - lastAutonomousChatMs) >= config.autonomousChatCooldownSeconds * 1000L;
                    String lifePrompt = buildAutonomousPrompt(client.player, tooFarHome, homeDist, canSpeakPublic);
                    triggerLlm(client, lifePrompt, false, true);
                }
            }
        });
    }

    private static final Pattern JOIN_MESSAGE_PATTERN = Pattern.compile(
            "^([A-Za-z0-9_]{2,16}) (?:joined the game|se ha unido a la partida|se unio a la partida|se unió a la partida)$");

    /**
     * Nombre del jugador que entro al servidor segun el mensaje de sistema, o null si no es un aviso de ingreso.
     * Usa la clave de traduccion (no depende del idioma del cliente) y, si el server manda texto plano,
     * reconoce el formato en ingles y en español.
     */
    public static String extractJoinedPlayer(Text message) {
        if (message == null) return null;
        if (message.getContent() instanceof TranslatableTextContent tr
                && (tr.getKey().equals("multiplayer.player.joined")
                || tr.getKey().equals("multiplayer.player.joined.renamed"))) {
            Object[] args = tr.getArgs();
            if (args.length > 0 && args[0] != null) {
                String name = (args[0] instanceof Text t) ? t.getString() : String.valueOf(args[0]);
                name = name.trim();
                return name.isEmpty() ? null : name;
            }
            return null;
        }
        return extractJoinedPlayer(message.getString());
    }

    public static String extractJoinedPlayer(String plain) {
        if (plain == null) return null;
        Matcher m = JOIN_MESSAGE_PATTERN.matcher(plain.replaceAll("§.", "").trim());
        return m.matches() ? m.group(1) : null;
    }

    private void onPlayerJoinMessage(Text message) {
        if (!BOT_MODE || config.joinGreeting.isBlank()) return;
        String joined = extractJoinedPlayer(message);
        if (joined == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || joined.equalsIgnoreCase(client.player.getName().getString())) return;
        long dueMs = System.currentTimeMillis() + config.joinGreetingDelaySeconds * 1000L;
        synchronized (pendingJoinGreetings) {
            pendingJoinGreetings.addLast(dueMs);
        }
        DecisionLogger.log("SALUDO", joined + " entro al servidor; saludo en " + config.joinGreetingDelaySeconds + "s");
    }

    private void tickJoinGreetings(MinecraftClient client) {
        long now = System.currentTimeMillis();
        while (true) {
            synchronized (pendingJoinGreetings) {
                Long due = pendingJoinGreetings.peekFirst();
                if (due == null || due > now) return;
                pendingJoinGreetings.removeFirst();
            }
            sendGreetingNow(client, config.joinGreeting);
        }
    }

    /** Envia el saludo sin el cooldown ni el anti-repeticion del chat normal (cada ingreso tiene su saludo). */
    private void sendGreetingNow(MinecraftClient client, String text) {
        String clean = text.replaceAll("[\\r\\n]+", " ").trim();
        while (clean.startsWith("/") || clean.startsWith("#") || clean.startsWith(".")) {
            clean = clean.substring(1).trim();
        }
        if (clean.isEmpty()) return;
        if (!config.sendToServerChat) {
            localFeedback("§d[BaritoneAI (silencio)] §f" + clean);
            return;
        }
        if (client.getNetworkHandler() == null) return;
        long now = System.currentTimeMillis();
        lastChatSentMs = now;
        synchronized (sentRecently) {
            sentRecently.addLast(new SentEntry(clean, now));
        }
        ClankyLog.out("[BaritoneAI] Saludo de ingreso -> " + clean);
        client.getNetworkHandler().sendChatMessage(clean);
    }

    private void onIncomingMessage(String rawText, String explicitSender, boolean fromGameEvent) {
        if (rawText == null) return;
        String clean = rawText.replaceAll("§.", "").trim();
        if (clean.isEmpty()) return;
        if (clean.startsWith("[BaritoneAI")) return;
        ClankyLog.info(fromGameEvent ? "CHAT_SISTEMA" : "CHAT_IN",
                (explicitSender == null || explicitSender.isEmpty() ? "" : "<" + explicitSender + "> ") + ClankyLog.clip(clean, 240));

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;

        long now = System.currentTimeMillis();
        if (clean.equals(lastInboundMsg) && (now - lastInboundMs) < 2000L) {
            return;
        }
        lastInboundMsg = clean;
        lastInboundMs = now;

        String detectedSender = explicitSender == null ? "" : explicitSender;
        String bodyText = clean;
        Matcher m = CHAT_SENDER_PATTERN.matcher(clean);
        if (m.matches()) {
            if (detectedSender.isEmpty()) {
                if (m.group(1) != null) detectedSender = m.group(1);
                else if (m.group(2) != null) detectedSender = m.group(2);
                else if (m.group(3) != null) detectedSender = m.group(3);
            }
            if (m.group(4) != null) {
                bodyText = m.group(4).trim();
            }
        }

        boolean isSystemMsg = fromGameEvent && detectedSender.isEmpty();
        if (BOT_MODE && isSystemMsg && handleEasyAuth(client, clean)) {
            return;
        }
        if (authPending) {
            return;
        }
        String myName = client.player.getName().getString();
        if (isSystemMsg) {
            Matcher gm = YIGD_GRAVE_PATTERN.matcher(clean);
            if (gm.find()) {
                try {
                    int gx = Integer.parseInt(gm.group(1));
                    int gy = Integer.parseInt(gm.group(2));
                    int gz = Integer.parseInt(gm.group(3));
                    String gdim = gm.group(4).trim();
                    recordGraveLocation(gx, gy, gz, gdim, now);
                } catch (NumberFormatException ignored) {
                }
                return;
            }
            String lowerSys = clean.toLowerCase(Locale.ROOT);
            if (lowerSys.startsWith(myName.toLowerCase(Locale.ROOT) + " ") && looksLikeDeathBroadcast(lowerSys)) {
                lastDeathCause = clean;
                lastDeathCauseMs = now;
                return;
            }
            if (isIgnoredSystemBroadcast(clean, myName)) {
                return;
            }
        }

        if (!detectedSender.isEmpty() && detectedSender.equalsIgnoreCase(myName)) {
            return;
        }
        if (isSelfEcho(clean, myName, now)) {
            return;
        }

        synchronized (recentChat) {
            recentChat.addLast(clean);
            while (recentChat.size() > 6) {
                recentChat.removeFirst();
            }
        }

        if (config.listenMode.equals("off")) return;
        String lower = clean.toLowerCase(Locale.ROOT);
        String triggerLower = config.triggerWord.toLowerCase(Locale.ROOT);
        boolean mentioned = lower.contains(triggerLower) || lower.contains(myName.toLowerCase(Locale.ROOT));

        if (mentioned && handleChatShortcut(client, bodyText, detectedSender, myName)) {
            return;
        }

        if (config.listenMode.equals("all") || (config.listenMode.equals("trigger") && mentioned)) {
            ClankyLog.out("[BaritoneAI] Trigger chat activado por '" + clean + "'");
            String senderHint = detectedSender.isEmpty() ? "" : " (Quien hablo es el jugador '" + detectedSender + "')";
            String goal = "Alguien escribio en el chat del servidor: \"" + clean + "\"" + senderHint
                    + ". Reacciona como Clanky con tu personalidad y decide si actuar con baritone/emote.";
            triggerLlm(client, goal, false, false);
        }
    }

    private void handleHouseEvent(MinecraftClient client, HouseBuilder.HouseEvent ev) {
        if (ev == null || ev.type() == HouseBuilder.EventType.NONE) return;
        BlockPos pos = ev.pos();
        switch (ev.type()) {
            case STARTED -> {
                String coord = (pos != null) ? pos.toShortString() : "?";
                currentSubgoal = "Construyendo mi casa en " + coord;
                synchronized (lifeMemory) {
                    lifeMemory.addLast("Empece a construir mi propia casa en (" + coord + ").");
                    while (lifeMemory.size() > 6) lifeMemory.removeFirst();
                }
                ClankyLog.out("[BaritoneAI] CASA: iniciada construccion 5x4x5 en " + coord + " con " + ev.count() + " bloques listos.");
                DecisionLogger.log("CASA", "Iniciada construccion 5x4x5 en (" + coord + ") bloquesListos=" + ev.count());
                localFeedback("§a[Clanky] §7Arranque a construir mi casa en §f" + coord);
                sendChatSafe(client, "ya junte material, arranco a levantar mi casita aca");
            }
            case COMPLETED -> {
                if (pos != null) {
                    config.homeX = pos.getX();
                    config.homeY = pos.getY();
                    config.homeZ = pos.getZ();
                    config.hasHome = true;
                    saveHome();
                }
                String coord = config.homeX + ", " + config.homeY + ", " + config.homeZ;
                currentSubgoal = "Casa terminada en " + coord;
                synchronized (lifeMemory) {
                    lifeMemory.addLast("Termine de construir mi casa propia en (" + coord + ").");
                    while (lifeMemory.size() > 6) lifeMemory.removeFirst();
                }
                emotes.trigger("jump");
                ClankyLog.out("[BaritoneAI] CASA COMPLETADA (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS
                        + " bloques)! Hogar fijado en " + coord);
                DecisionLogger.log("CASA", "COMPLETADA (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS
                        + ") hogar fijado en (" + coord + ")");
                localFeedback("§a[Clanky] §fCasa terminada! Hogar fijado en " + coord);
                sendChatSafe(client, "listo, ya quedo armada mi casa en " + coord);
                lastLifeTickMs = System.currentTimeMillis();
            }
            case PAUSED_NEED_BLOCKS -> {
                String coord = (pos != null) ? pos.toShortString() : "?";
                currentSubgoal = "Juntando bloques para terminar mi casa (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + ")";
                lastLifeTickMs = 0L;
                ClankyLog.out("[BaritoneAI] CASA pausada: faltan bloques (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + ") en " + coord);
                DecisionLogger.log("CASA", "Pausada por falta de bloques (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + ") en (" + coord + ")");
                localFeedback("§e[Clanky] §7Me faltan bloques para terminar la casa (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + ").");
            }
            case STALLED -> {
                currentSubgoal = "Buscando terreno mas parejo para mi casa";
                lastLifeTickMs = 0L;
                ClankyLog.out("[BaritoneAI] CASA detenida/atascada (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + "); replaneando.");
                DecisionLogger.log("CASA", "Detenida/atascada (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + "), replaneando terreno");
                localFeedback("§e[Clanky] §7La construccion se trabo (" + ev.count() + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + "), busco mejor lugar.");
            }
            default -> {
            }
        }
    }

    private void rememberLife(String summary) {
        synchronized (lifeMemory) {
            lifeMemory.addLast(summary);
            while (lifeMemory.size() > 6) lifeMemory.removeFirst();
        }
    }

    /**
     * De noche (o con tormenta) va solo a la cama segura mas cercana, sin esperar a que el LLM lo elija.
     * Antes el LLM planeaba dormir en ~28% de los planes pero lo eligio 14 veces y durmio 4 en todo el log.
     */
    private void tryNightSleep(MinecraftClient client, String dim) {
        ClientWorld w = client.world;
        ClientPlayerEntity p = client.player;
        if (w == null || p == null || p.isSleeping()) return;
        if (!NightRest.canSleepNow(w.getTimeOfDay(), w.isRaining(), w.isThundering())) return;
        long now = System.currentTimeMillis();
        // Si la cama se rechazo hace poco (monstruos, ocupada...) o ya se intento, esperar antes de reintentar
        if ((now - lastNightSleepAttemptMs) < 45000L || (now - lastBedRefusalMs) < 45000L) return;
        lastNightSleepAttemptMs = now;
        if (worldInteractor.startSleep(client, baritone, (x, z) -> isInsideDangerZone(dim, x, z))) {
            DecisionLogger.log("DORMIR", "Es de noche (" + Math.floorMod(w.getTimeOfDay(), 24000L)
                    + "t): yendo a dormir a la cama segura mas cercana");
        } else if (worldInteractor.startPlaceOwnBed(client, baritone, (x, z) -> isInsideDangerZone(dim, x, z))) {
            DecisionLogger.log("DORMIR", "Es de noche y no hay camas cerca: pongo la mia");
        }
    }

    /** De dia: junta la cama propia (si esta activado) o la olvida si ya quedo lejos. */
    private void tickOwnBedAtDawn(MinecraftClient client) {
        BlockPos own = worldInteractor.getOwnBedPos();
        ClientWorld w = client.world;
        if (own == null || w == null || client.player == null) return;
        if (NightRest.canSleepNow(w.getTimeOfDay(), w.isRaining(), w.isThundering())) return;
        if (own.getSquaredDistance(client.player.getBlockPos()) > 24 * 24) {
            // Ya siguio camino: la cama queda como punto de respawn
            worldInteractor.forgetOwnBed();
            return;
        }
        if (config.pickUpOwnBed) {
            worldInteractor.startPickUpOwnBed(client, baritone);
        }
    }

    /** Guarda el motivo cuando el server rechaza la cama (de dia, monstruos cerca, ocupada...). */
    private void onBedRefusalMessage(Text message) {
        if (message == null || !(message.getContent() instanceof TranslatableTextContent tc)) return;
        String reason = NightRest.bedRefusalReason(tc.getKey());
        if (reason == null) return;
        lastBedRefusal = reason;
        lastBedRefusalKey = tc.getKey();
        lastBedRefusalMs = System.currentTimeMillis();
        DecisionLogger.log("DORMIR", "No pude dormir: " + reason);
        rememberLife("No pude dormir: " + reason + ".");
    }

    private void handleInteractionEvent(MinecraftClient client, WorldInteractor.InteractionEvent ev) {
        if (ev == null || ev.type() == WorldInteractor.EventType.NONE) return;
        String summary = ev.summary();
        if (summary != null && !summary.isBlank()) {
            synchronized (lifeMemory) {
                lifeMemory.addLast(summary);
                while (lifeMemory.size() > 6) lifeMemory.removeFirst();
            }
            ClankyLog.out("[BaritoneAI] [" + ev.tag() + "] " + summary);
            localFeedback("§b[Clanky] §7" + summary);
        }
        if (ev.type() == WorldInteractor.EventType.COMPLETED) {
            if ("TUMBA".equals(ev.tag())) {
                String dim = (client.world != null) ? client.world.getRegistryKey().getValue().toString() : "";
                BlockPos ref = (client.player != null) ? client.player.getBlockPos() : lastRequestedGravePos;
                removeGraveNear(dim, ref, 12.0, true);
                if (lastRequestedGravePos != null) {
                    removeGraveNear(dim, lastRequestedGravePos, 12.0, true);
                    lastRequestedGravePos = null;
                }
                lastLifeTickMs = 0L;
            } else if ("DORMIR".equals(ev.tag())) {
                boolean refusedNoSpawn = (System.currentTimeMillis() - lastBedRefusalMs) < 5000L
                        && !NightRest.refusalStillSetsSpawn(lastBedRefusalKey);
                if (refusedNoSpawn) {
                    // El server rechazo la cama (lejos, ocupada, obstruida): el respawn NO cambio, no mover la casa
                    DecisionLogger.log("CHECKPOINT", "Cama rechazada (" + lastBedRefusal + "): no actualizo respawn ni casa");
                } else if (client.player != null) {
                    lastBedCheckpointZ = client.player.getBlockZ();
                    config.homeX = client.player.getBlockX();
                    config.homeY = client.player.getBlockY();
                    config.homeZ = client.player.getBlockZ();
                    config.hasHome = true;
                    saveHome();
                    DecisionLogger.log("CHECKPOINT", "Respawn y home actualizados a cama ("
                            + config.homeX + "," + config.homeY + "," + config.homeZ + ")");
                }
                lastLifeTickMs = Math.max(0L, System.currentTimeMillis() - (config.lifeCycleSeconds * 500L));
            } else {
                lastLifeTickMs = Math.max(0L, System.currentTimeMillis() - (config.lifeCycleSeconds * 500L));
            }
        } else if (ev.type() == WorldInteractor.EventType.FAILED && WorldInteractor.TAG_GRAVE_GONE.equals(ev.tag())) {
            // Llego al lugar y la tumba ya no existe: se descarta para no volver a buscarla
            String dim = (client.world != null) ? client.world.getRegistryKey().getValue().toString() : "";
            removeGraveNear(dim, lastRequestedGravePos, 12.0, false);
            DecisionLogger.log("TUMBA", "Tumba descartada: ya no existe en " + lastRequestedGravePos);
            lastRequestedGravePos = null;
        } else if (ev.type() == WorldInteractor.EventType.FAILED && "TUMBA".equals(ev.tag())) {
            String dim = (client.world != null) ? client.world.getRegistryKey().getValue().toString() : "";
            failGraveNear(dim, lastRequestedGravePos, 14.0, System.currentTimeMillis() + 120000L);
            lastRequestedGravePos = null;
        }
    }

    private String buildAutonomousPrompt(ClientPlayerEntity player, boolean tooFarHome, double homeDist, boolean canSpeakPublic) {
        StringBuilder sb = new StringBuilder();
        int pickTier = SurvivalCrafter.getBestPickaxeTier(player);
        int woodUnits = SurvivalCrafter.countLogs(player) * 4 + SurvivalCrafter.countPlanks(player);
        int stoneMats = SurvivalCrafter.countStoneToolMaterial(player);
        int foodCount = countFoodItems(player);
        int foodLevel = player.getHungerManager().getFoodLevel();
        float hp = player.getHealth();

        sb.append("CICLO AUTONOMO — INTERPRETA EL MUNDO Y DECIDE LIBREMENTE:\n");
        sb.append("- Tu meta principal es: \"").append(config.mainGoal).append("\". ");
        if (!config.shortTermGoal.isEmpty()) {
            sb.append("Corto plazo: \"").append(config.shortTermGoal).append("\". ");
        }
        if (!config.mediumTermGoal.isEmpty()) {
            sb.append("Mediano plazo: \"").append(config.mediumTermGoal).append("\". ");
        }

        // Situacion de supervivencia inmediata (sin micromanagement rigido)
        if (hp <= 10.0f || (foodLevel <= 10 && foodCount == 0)) {
            sb.append("OJO SUPERVIVENCIA: ");
            if (hp <= 10.0f) {
                sb.append("tenes poca vida (").append(String.format(Locale.US, "%.1f", hp)).append(" HP), evita peleas innecesarias y busca resguardo/comida. ");
            }
            if (foodLevel <= 10 && foodCount == 0) {
                sb.append("tenes hambre (").append(foodLevel).append("/20) y sin comida en inventario: podes cosechar cultivos/bayas, usar 'farm', o cazar un animal pasivo con action 'hunt <animal>'. ");
            }
        } else if (foodCount == 0 && player.getWorld() != null && !player.getWorld().isSkyVisible(player.getBlockPos())) {
            sb.append("Nota entorno: estas bajo tierra sin comida en inventario; subir con 'surface' te deja buscar comida, animales, aldeas y bloques de mods en superficie. ");
        } else if (foodCount == 0 && pickTier >= 1) {
            sb.append("Nota comida: tenes herramientas de piedra pero 0 comida en inventario; cuando veas cultivos silvestres/bayas o animales pasivos podes conseguir comida (o 'action': 'hunt <animal>'). ");
        }

        // Contexto util sobre herramientas y casa (como informacion, no orden forzada)
        if (pickTier < 0 && woodUnits < 12) {
            sb.append("Nota herramientas: todavia no tenes pico ni espada (si talas unos *_log, el crafteo automatico te arma herramientas). ");
        } else if (pickTier == 0 && stoneMats < 6) {
            sb.append("Nota herramientas: tenes pico de madera; juntar piedra (stone) te permite subir a herramientas de piedra. ");
        }

        if (!config.hasHome && config.wantsHouseGoal()) {
            int readyBlocks = HouseBuilder.countReadyBuildingBlocks(player);
            int potentialBlocks = HouseBuilder.countPotentialBuildingBlocks(player);
            if (houseBuilder.needsFlatterGround() && readyBlocks >= 48) {
                sb.append("Nota casa (mediano plazo): ya tenes ").append(readyBlocks)
                        .append(" bloques listos pero este terreno no es plano o esta cerca de construcciones; 'explore' ayuda a encontrar un claro libre. ");
            } else {
                sb.append("Nota casa (mediano plazo): sin hogar propio aun (bloques listos=").append(readyBlocks)
                        .append(", potenciales=").append(potentialBlocks).append("/").append(HouseBuilder.TOTAL_SOLID_BLOCKS)
                        .append("; NO intentes volver al spawn). ");
            }
        } else if (!config.hasHome) {
            sb.append("Nota: no tenes hogar fijado todavia (NO vuelvas al spawn). ");
        }

        if (tooFarHome) {
            sb.append("Nota hogar: estas a ").append(Math.round(homeDist))
                    .append("m de tu casa propia (").append(config.homeX).append(" ")
                    .append(config.homeY).append(" ").append(config.homeZ).append("). ");
        }
        if (lastBedCheckpointZ == Integer.MIN_VALUE || Math.abs(player.getBlockZ() - lastBedCheckpointZ) >= 250) {
            sb.append("CHECKPOINT URGENTE: Llevas mucho avance sin guardar respawn en cama. Busca aldeas/casas con camas (*_bed) o caza ovejas para 3 de lana y usa action: 'sleep'. ");
        }

        if (player.getWorld() != null) {
            long nowMs = System.currentTimeMillis();
            pruneExpiredGraves(nowMs);
            String curDim = player.getWorld().getRegistryKey().getValue().toString();
            GraveEntry readyGrave = findLatestGrave(curDim, nowMs, false);
            if (readyGrave != null) {
                long tod = Math.floorMod(player.getWorld().getTimeOfDay(), 24000L);
                boolean isDay = tod < 12500L || tod >= 23000L;
                if (isDay || (hp >= 16.0f && SurvivalCrafter.hasSword(player))) {
                    sb.append("TUMBA PENDIENTE: Moriste antes y tenes tus cosas en (")
                            .append(readyGrave.x).append(",").append(readyGrave.y).append(",").append(readyGrave.z)
                            .append("); si te sentis seguro para ir, podes recuperarla con action 'recover_grave'. ");
                }
            }
        }

        sb.append("Decide libremente tu siguiente paso natural: explorar el mundo, juntar recursos vanilla o de mods, conseguir comida, avanzar hacia tu refugio, o probar bloques/entidades de mods cercanos usando 'action' (interact/inspect/use_item/hunt). ");
        sb.append(canSpeakPublic
                ? "Puedes decir 1 frase corta y natural en 'chat' solo si ocurre algo interesante o descubris algo curioso; si es rutina normal, deja 'chat' vacio."
                : "Deja 'chat': \"\" en este turno para no spamear el chat.");
        return sb.toString();
    }

    private int countFoodItems(ClientPlayerEntity p) {
        int total = 0;
        for (int i = 0; i < p.getInventory().main.size(); i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && st.isFood()) total += st.getCount();
        }
        return total;
    }

    private boolean handleChatShortcut(MinecraftClient client, String bodyText, String senderName, String myName) {
        String lower = bodyText.toLowerCase(Locale.ROOT).trim();
        String trig = config.triggerWord.toLowerCase(Locale.ROOT);
        String nameLower = (myName == null) ? "" : myName.toLowerCase(Locale.ROOT);
        if (!lower.contains(trig) && (nameLower.isEmpty() || !lower.contains(nameLower))) return false;

        // Quitar nombre del bot y palabra trigger para leer el comando corto
        String after = stripTriggerPrefix(bodyText, config.triggerWord, myName);

        // Solo los jugadores de chatControllers pueden controlar al bot por chat; el resto sigue como charla normal.
        boolean readOnlyShortcut = after.equals("objetivos") || after.equals("metas");
        if (!readOnlyShortcut && !config.isChatController(senderName)) {
            long nowMs = System.currentTimeMillis();
            if ((nowMs - lastDeniedShortcutLogMs) >= 30000L) {
                lastDeniedShortcutLogMs = nowMs;
                DecisionLogger.log("CONTROL", "Atajos de chat ignorados para '" + senderName
                        + "' (no esta en chatControllers)");
            }
            return false;
        }

        if (after.equals("stop") || after.equals("quieto") || after.equals("para") || after.equals("parate")) {
            baritone.cancel();
            emotes.stop(client);
            worldInteractor.reset(client);
            ClankyLog.out("[BaritoneAI] Shortcut STOP ejecutado desde chat.");
            DecisionLogger.log("CONTROL", senderName + " pidio STOP");
            sendChatSafe(client, "listo, frene aca");
            return true;
        }

        if (after.startsWith("persona ")) {
            String p = after.substring("persona ".length()).trim();
            if (isValidPersona(p)) {
                config.persona = p;
                saveConfig();
                llm.clearHistory();
                ClankyLog.out("[BaritoneAI] Shortcut PERSONA -> " + p);
                DecisionLogger.log("CONTROL", senderName + " cambio persona a " + p);
                sendChatSafe(client, "dale, ajusto el tono a " + p);
                return true;
            }
        }

        if ((after.equals("ven") || after.equals("veni") || after.equals("sigueme") || after.equals("follow"))
                && !senderName.isEmpty()) {
            boolean ok = baritone.executeSafe("follow player " + senderName);
            emotes.trigger("wave");
            ClankyLog.out("[BaritoneAI] Shortcut FOLLOW -> " + senderName + " ok=" + ok);
            DecisionLogger.log("CONTROL", senderName + " pidio FOLLOW (ok=" + ok + ")");
            sendChatSafe(client, "ahi te sigo, " + senderName);
            return true;
        }

        if (after.equals("casa aqui") || after.equals("hogar aqui")) {
            if (client.player != null) {
                config.homeX = client.player.getBlockX();
                config.homeY = client.player.getBlockY();
                config.homeZ = client.player.getBlockZ();
                config.hasHome = true;
                houseBuilder.reset();
                saveHome();
                ClankyLog.out("[BaritoneAI] Shortcut SETHOME -> " + config.homeX + ", " + config.homeY + ", " + config.homeZ);
                DecisionLogger.log("CONTROL", senderName + " fijo base en (" + config.homeX + "," + config.homeY + "," + config.homeZ + ")");
                sendChatSafe(client, "listo, dejo " + config.homeX + ", " + config.homeY + ", " + config.homeZ + " como base");
                return true;
            }
        }

        if (after.equals("sin casa") || after.equals("olvida casa") || after.equals("nueva casa")) {
            config.hasHome = false;
            houseBuilder.reset();
            saveHome();
            llm.clearHistory();
            lastLifeTickMs = 0L;
            ClankyLog.out("[BaritoneAI] Shortcut CLEARHOME ejecutado desde chat.");
            DecisionLogger.log("CONTROL", senderName + " borro hogar -> mision nueva casa");
            sendChatSafe(client, "dale, olvido la base vieja y salgo a armar mi propia casa");
            return true;
        }

        if (after.equals("construi casa") || after.equals("construye casa")
                || after.equals("hace casa") || after.equals("haz casa") || after.equals("arma casa")) {
            if (client.player != null) {
                config.hasHome = false;
                saveHome();
                int ready = HouseBuilder.countReadyBuildingBlocks(client.player);
                int pot = HouseBuilder.countPotentialBuildingBlocks(client.player);
                houseBuilder.requestBuildNow();
                DecisionLogger.log("CONTROL", senderName + " pidio construir casa (listos=" + ready + ", pot=" + pot + ")");
                if (ready >= 48) {
                    sendChatSafe(client, "dale, tengo " + ready + " bloques listos, busco piso parejo y arranco");
                } else {
                    sendChatSafe(client, "todavia tengo " + pot + "/" + HouseBuilder.TOTAL_SOLID_BLOCKS + " bloques, junto un poco mas y la levanto");
                }
                return true;
            }
        }

        if (after.equals("cofre") || after.equals("guarda cosas") || after.equals("guarda en cofre")) {
            if (client.player != null && config.hasHome) {
                BlockPos hp = new BlockPos(config.homeX, config.homeY, config.homeZ);
                if (worldInteractor.startUseOwnChest(client, baritone, hp)) {
                    DecisionLogger.log("CONTROL", senderName + " pidio guardar en cofre");
                    sendChatSafe(client, "dale, voy a guardar lo que me sobra en el cofre de casa");
                    return true;
                }
            }
        }

        if (after.equals("tumba") || after.equals("recupera tumba") || after.equals("recupera tu tumba")
                || after.equals("busca tu tumba") || after.equals("ve por tu tumba")) {
            if (client.player != null && client.world != null) {
                String dim = client.world.getRegistryKey().getValue().toString();
                GraveEntry g = findLatestGrave(dim, System.currentTimeMillis(), true);
                if (g == null) {
                    sendChatSafe(client, "no tengo ninguna tumba pendiente ahora");
                    return true;
                }
                BlockPos gp = new BlockPos(g.x, g.y, g.z);
                if (worldInteractor.startRecoverGrave(client, baritone, gp)) {
                    lastRequestedGravePos = gp;
                    DecisionLogger.log("CONTROL", senderName + " pidio recuperar tumba en (" + g.x + "," + g.y + "," + g.z + ")");
                    sendChatSafe(client, "dale, voy a recuperar mi tumba en " + g.x + ", " + g.y + ", " + g.z);
                    return true;
                }
            }
        }

        if (after.equals("vida on") || after.equals("vida off")) {
            config.autonomousLife = after.endsWith("on");
            saveConfig();
            ClankyLog.out("[BaritoneAI] Shortcut VIDA -> " + config.autonomousLife);
            DecisionLogger.log("CONTROL", senderName + " cambio vida autonoma a " + config.autonomousLife);
            sendChatSafe(client, config.autonomousLife
                    ? "dale, sigo con mi rutina por el mapa"
                    : "ok, me quedo esperando aca");
            return true;
        }

        if (after.equals("objetivos") || after.equals("metas")) {
            String sh = config.shortTermGoal.isEmpty() ? "libre" : shortenForChat(config.shortTermGoal, 45);
            String md = config.mediumTermGoal.isEmpty() ? "libre" : shortenForChat(config.mediumTermGoal, 45);
            sendChatSafe(client, "general: " + shortenForChat(config.mainGoal, 35) + " | corto: " + sh + " | mediano: " + md);
            return true;
        }

        String newShort = extractGoalCommand(bodyText, config.triggerWord, myName, SHORT_GOAL_KEYWORDS);
        if (newShort != null) {
            if (newShort.equalsIgnoreCase("clear") || newShort.equalsIgnoreCase("ninguno") || newShort.equalsIgnoreCase("none")) {
                newShort = "";
            }
            config.shortTermGoal = newShort;
            saveConfig();
            llm.clearHistory();
            lastLifeTickMs = 0L;
            ClankyLog.out("[BaritoneAI] Shortcut CORTO PLAZO -> " + newShort);
            DecisionLogger.log("CONTROL", senderName + " cambio objetivo corto plazo a: " + (newShort.isEmpty() ? "(vacio)" : newShort));
            sendChatSafe(client, newShort.isEmpty() ? "dale, dejo el corto plazo libre" : "anotado a corto plazo, arranco por ahi");
            return true;
        }

        String newMed = extractGoalCommand(bodyText, config.triggerWord, myName, MEDIUM_GOAL_KEYWORDS);
        if (newMed != null) {
            if (newMed.equalsIgnoreCase("clear") || newMed.equalsIgnoreCase("ninguno") || newMed.equalsIgnoreCase("none")) {
                newMed = "";
            }
            config.mediumTermGoal = newMed;
            saveConfig();
            llm.clearHistory();
            lastLifeTickMs = 0L;
            ClankyLog.out("[BaritoneAI] Shortcut MEDIANO PLAZO -> " + newMed);
            DecisionLogger.log("CONTROL", senderName + " cambio objetivo mediano plazo a: " + (newMed.isEmpty() ? "(vacio)" : newMed));
            sendChatSafe(client, newMed.isEmpty() ? "dale, dejo el mediano plazo libre" : "joya, me guardo eso para mediano plazo");
            return true;
        }

        Matcher im = Pattern.compile("(?i).*?\\binteractu[aá](?:r)?\\b[:\\s]+(.+)").matcher(bodyText.trim());
        if (im.matches()) {
            String target = im.group(1).trim();
            String ran = executeAiAction(client, "interact " + target);
            DecisionLogger.log("CONTROL", senderName + " pidio interactuar con: " + target + " -> " + (ran.isEmpty() ? "no encontrado" : ran));
            sendChatSafe(client, ran.isEmpty() ? "no veo eso cerca para interactuar" : "ahi me acerco a probar eso");
            return true;
        }

        String newGoal = extractGoalCommand(bodyText, config.triggerWord, myName, MAIN_GOAL_KEYWORDS);
        if (newGoal != null) {
            if (newGoal.equalsIgnoreCase("default") || newGoal.equalsIgnoreCase("reset")) {
                newGoal = AiConfig.DEFAULT_MAIN_GOAL;
            }
            if (!newGoal.isEmpty()) {
                config.mainGoal = newGoal;
                saveConfig();
                llm.clearHistory();
                lastLifeTickMs = 0L;
                ClankyLog.out("[BaritoneAI] Shortcut OBJETIVO -> " + newGoal);
                DecisionLogger.log("CONTROL", senderName + " cambio objetivo general a: " + newGoal);
                sendChatSafe(client, "anotado, cambio mi objetivo general a eso");
                return true;
            }
        }

        return false;
    }

    static final String SHORT_GOAL_KEYWORDS = "corto\\s+plazo|objetivo\\s+(?:a\\s+)?corto(?:\\s+plazo)?";
    static final String MEDIUM_GOAL_KEYWORDS = "mediano\\s+plazo|objetivo\\s+(?:a\\s+)?mediano(?:\\s+plazo)?";
    static final String MAIN_GOAL_KEYWORDS = "objetivo(?:\\s+general)?";

    /**
     * Extrae el nuevo objetivo de un atajo de chat con la forma "<nombre|trigger> <palabra clave>: <texto>".
     * Exige la mencion justo antes de la palabra clave y los dos puntos, para que preguntas como
     * "clanky cual es tu objetivo ahora" no pisen el objetivo. Devuelve null si el mensaje no es ese atajo.
     */
    public static String extractGoalCommand(String bodyText, String triggerWord, String playerName, String keywordRegex) {
        if (bodyText == null || keywordRegex == null) return null;
        StringBuilder names = new StringBuilder();
        if (triggerWord != null && !triggerWord.isBlank()) {
            names.append(Pattern.quote(triggerWord.trim()));
        }
        if (playerName != null && !playerName.isBlank()) {
            if (names.length() > 0) names.append('|');
            names.append(Pattern.quote(playerName.trim()));
        }
        if (names.length() == 0) return null;
        Matcher m = Pattern.compile("(?i)(?:^|[\\s,;!¡])(?:" + names + ")\\b[\\s,:!]*(?:" + keywordRegex + ")\\s*:\\s*(.+)$")
                .matcher(bodyText.trim());
        if (!m.find()) return null;
        String value = m.group(1).trim().replaceFirst("(?i)^(?:es|sea)\\s+", "").trim();
        if (value.isEmpty() || value.endsWith("?")) return null;
        return value;
    }

    public static String stripTriggerPrefix(String bodyText, String triggerWord, String playerName) {
        if (bodyText == null) return "";
        String s = bodyText.toLowerCase(Locale.ROOT).trim();
        if (playerName != null && !playerName.isBlank()) {
            String pn = Pattern.quote(playerName.toLowerCase(Locale.ROOT));
            s = s.replaceAll("\\b" + pn + "\\b", " ");
        }
        if (triggerWord != null && !triggerWord.isBlank()) {
            String tr = Pattern.quote(triggerWord.toLowerCase(Locale.ROOT));
            s = s.replaceAll("\\b" + tr + "\\b", " ");
        }
        return s.replaceAll("[,:!¡?¿]+", " ").trim().replaceAll("\\s+", " ");
    }

    public static boolean isIgnoredSystemBroadcast(String cleanMsg, String playerName) {
        if (cleanMsg == null || cleanMsg.isBlank()) return true;
        String lower = cleanMsg.toLowerCase(Locale.ROOT).trim();
        if (lower.endsWith("joined the game") || lower.endsWith("left the game")) {
            return true;
        }
        if (lower.contains("has made the advancement")
                || lower.contains("has completed the challenge")
                || lower.contains("has reached the goal")
                || lower.contains("ha conseguido el progreso")
                || lower.contains("ha completado el desafio")
                || lower.contains("ha alcanzado el objetivo")) {
            return true;
        }
        if (lower.startsWith("your grave is located at")
                || lower.startsWith("tu tumba esta en")
                || lower.startsWith("[baritone]")) {
            return true;
        }
        return false;
    }

    private boolean hasImmediateHostileThreat(MinecraftClient client, float radius) {
        if (client.player == null || client.world == null) return false;
        for (Entity e : client.world.getEntities()) {
            if (e instanceof HostileEntity h && h.isAlive() && h.distanceTo(client.player) <= radius) {
                return true;
            }
        }
        return false;
    }

    private String shortenForChat(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max - 3) + "...";
    }

    private boolean handleEasyAuth(MinecraftClient client, String clean) {
        String lower = clean.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();

        if (lower.contains("/register")) {
            authPending = true;
            lastAuthPromptMs = now;
            if (authAttempts < 3 && (now - lastAuthAttemptMs) >= 4000L) {
                String pw = readAuthSecret();
                if (pw != null) {
                    lastAuthAttemptMs = now;
                    authAttempts++;
                    ClankyLog.out("[BaritoneAI] EasyAuth detectado: enviando /register (contrasena oculta).");
                    client.execute(() -> {
                        if (client.getNetworkHandler() != null) {
                            client.getNetworkHandler().sendChatCommand("register " + pw + " " + pw);
                        }
                    });
                } else {
                    ClankyLog.err("[BaritoneAI] EasyAuth requiere /register pero falta .clanky_auth.");
                }
            }
            return true;
        }

        if (lower.contains("/login")) {
            authPending = true;
            lastAuthPromptMs = now;
            if (authAttempts < 3 && (now - lastAuthAttemptMs) >= 4000L) {
                String pw = readAuthSecret();
                if (pw != null) {
                    lastAuthAttemptMs = now;
                    authAttempts++;
                    ClankyLog.out("[BaritoneAI] EasyAuth detectado: enviando /login (contrasena oculta).");
                    client.execute(() -> {
                        if (client.getNetworkHandler() != null) {
                            client.getNetworkHandler().sendChatCommand("login " + pw);
                        }
                    });
                } else {
                    ClankyLog.err("[BaritoneAI] EasyAuth requiere /login pero falta .clanky_auth.");
                }
            }
            return true;
        }

        if (lower.contains("successfully registered")
                || lower.contains("successfully authenticated")
                || lower.contains("now authenticated")
                || lower.contains("logged in")
                || lower.contains("valid session")
                || lower.contains("account registered")
                || lower.contains("already authenticated")
                || lower.contains("registrado")
                || lower.contains("autenticado")) {
            if (authPending || authAttempts > 0) {
                ClankyLog.out("[BaritoneAI] EasyAuth completado correctamente.");
                authPending = false;
                if (!joinGreetingSent) {
                    joinGreetingTicks = 60;
                }
            }
            return true;
        }

        return false;
    }

    private String readAuthSecret() {
        try {
            if (!Files.exists(AUTH_SECRET_PATH)) return null;
            String secret = Files.readString(AUTH_SECRET_PATH, StandardCharsets.UTF_8).trim();
            if (secret.length() < 6) return null;
            for (int i = 0; i < secret.length(); i++) {
                if (Character.isWhitespace(secret.charAt(i))) return null;
            }
            return secret;
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isValidPersona(String p) {
        return p.equals("realista") || p.equals("explorador") || p.equals("guardaespaldas")
                || p.equals("caotico") || p.equals("normal");
    }

    private boolean isSelfEcho(String msg, String myName, long now) {
        synchronized (sentRecently) {
            while (!sentRecently.isEmpty() && (now - sentRecently.peekFirst().timeMs()) > 10000L) {
                sentRecently.removeFirst();
            }
            for (SentEntry entry : sentRecently) {
                if (msg.contains(entry.text())) {
                    return true;
                }
            }
        }
        String lower = msg.toLowerCase(Locale.ROOT);
        String nameLower = myName.toLowerCase(Locale.ROOT);
        return lower.startsWith("<" + nameLower + ">")
                || lower.startsWith("[" + nameLower + "]")
                || lower.startsWith(nameLower + ":")
                || lower.startsWith(nameLower + " >");
    }

    private void handleDirectOrder(String order) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) return;
        localFeedback("§7[BaritoneAI] Pensando: §f" + order);
        triggerLlm(client, "Orden directa de tu jugador: \"" + order + "\"", true, false);
    }

    private void triggerLlm(MinecraftClient client, String userGoal, boolean notifyBusy, boolean isAutonomous) {
        if (llm.isBusy()) {
            if (notifyBusy) localFeedback("§e[BaritoneAI] Todavia procesando la peticion anterior...");
            return;
        }
        String telemetry = collectTelemetry(client);
        llm.requestAsync(config, telemetry, userGoal, decision ->
                client.execute(() -> applyDecision(client, decision, notifyBusy, isAutonomous))
        );
    }

    private void applyDecision(MinecraftClient client, LlmClient.BotDecision decision, boolean showErrors, boolean isAutonomous) {
        if (client.player == null || !client.player.isAlive() || client.player.isDead()) return;
        if (!decision.error.isEmpty()) {
            if (!decision.error.equals("busy")) {
                ClankyLog.err("[BaritoneAI] Error LLM: " + decision.error);
                DecisionLogger.log("LLM_ERR", decision.error);
                if (showErrors) {
                    localFeedback("§c[BaritoneAI] Error LLM: " + decision.error);
                }
            }
            return;
        }

        if (decision.subgoal != null && !decision.subgoal.isBlank()) {
            currentSubgoal = decision.subgoal.trim();
            synchronized (lifeMemory) {
                lifeMemory.addLast(currentSubgoal);
                while (lifeMemory.size() > 6) {
                    lifeMemory.removeFirst();
                }
            }
            ClankyLog.out("[BaritoneAI] Plan -> " + currentSubgoal);
            localFeedback("§8[Clanky] §7Plan: §f" + currentSubgoal);
        }

        String executedAction = "";
        String rawBaritone = (decision.baritone == null) ? "" : decision.baritone.trim();
        String rawAction = (decision.action == null) ? "" : decision.action.trim();
        if (rawAction.equalsIgnoreCase("none") || rawAction.equalsIgnoreCase("null")) rawAction = "";
        if (rawBaritone.equalsIgnoreCase("none") || rawBaritone.equalsIgnoreCase("null")) rawBaritone = "";

        // Si el LLM puso una accion directa dentro del campo "baritone", reenviarla a executeAiAction
        if (rawAction.isEmpty() && looksLikeActionCommand(rawBaritone)) {
            rawAction = rawBaritone;
            rawBaritone = "";
        }

        if (!rawAction.isEmpty()) {
            executedAction = executeAiAction(client, rawAction);
            if (!executedAction.isEmpty()) {
                ClankyLog.out("[BaritoneAI] Action -> " + executedAction);
                localFeedback("§b[BaritoneAI] Accion -> §f" + executedAction);
            } else if (rawBaritone.isEmpty() && !baritone.sanitizeCommand(rawAction).isEmpty()) {
                // El LLM puso un comando Baritone dentro de "action"
                rawBaritone = rawAction;
            } else {
                ClankyLog.out("[BaritoneAI] Action sin objetivo/fallida -> " + rawAction);
                executedAction = "FAIL:" + rawAction;
            }
        }

        if (decision.memoria != null && !decision.memoria.isBlank()) {
            String ml = decision.memoria.toLowerCase(Locale.ROOT);
            boolean concrete = ml.startsWith("leccion:") || ml.matches(".*\\d+.*") || ml.contains("aldea") || ml.contains("cueva")
                    || ml.contains("hierro") || ml.contains("diamante") || ml.contains("portal")
                    || ml.contains("cama") || ml.contains("bed") || ml.contains("cofre")
                    || ml.contains("waystone") || ml.contains("dungeon") || ml.contains("villager") || ml.contains(":");
            if (concrete) {
                MemoryStore.MemoryEntry savedMem = memoryStore.addOrUpvote(
                        decision.memoria, "aprendido", true,
                        client.player.getBlockX(), client.player.getBlockY(), client.player.getBlockZ());
                if (savedMem != null) {
                    DecisionLogger.log("MEMORIA", "#" + savedMem.id + " [+" + savedMem.score + "] " + savedMem.text);
                }
            }
        }
        String executedBaritone = "";
        String rlStrat = StrategyRL.classifyStrategy(rawBaritone, rawAction);
        if (!lastActionFailed) {
            strategyRL.recordOutcome(client.player.getBlockX(), client.player.getBlockZ(), rlStrat, false);
        } else {
            DecisionLogger.log("RL", "strat=fail_prev reward=-1.50 (accion anterior fallo)");
            lastActionFailed = false;
        }
        boolean actionSucceeded = !executedAction.isEmpty() && !executedAction.startsWith("FAIL:");
        if (executedAction.startsWith("FAIL:")) {
            lastActionFailed = true;
        }
        if (!actionSucceeded && !rawBaritone.isEmpty()) {
            String safeCmd = baritone.sanitizeCommand(rawBaritone);
            if (!safeCmd.isEmpty()) {
                safeCmd = guardGotoAgainstDangerZones(client, safeCmd);
                safeCmd = guardMineWithToolTier(client, safeCmd);
                if (safeCmd.equalsIgnoreCase("surface") && client.world != null
                        && (client.world.isSkyVisible(client.player.getBlockPos()) || client.player.getBlockY() >= 62)) {
                    DecisionLogger.log("ANTI-BUCLE", "Bloqueado #surface en exterior/Y>=62 -> #explore");
                    safeCmd = "explore";
                }
                if (safeCmd.toLowerCase(Locale.ROOT).startsWith("goto ") && client.world != null) {
                    String[] gp = safeCmd.trim().split("\\s+");
                    if (gp.length >= 4) {
                        try {
                            BlockPos targetBp = new BlockPos(Integer.parseInt(gp[1]), Integer.parseInt(gp[2]), Integer.parseInt(gp[3]));
                            String tb = Registries.BLOCK.getId(client.world.getBlockState(targetBp).getBlock()).getPath();
                            if (tb.endsWith("_bed") && worldInteractor.startSleep(client, baritone, (x, z) -> false)) {
                                DecisionLogger.log("CHECKPOINT", "Interceptado #goto a cama -> startSleep automatico");
                                safeCmd = "";
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
                int curX = client.player.getBlockX();
                int curZ = client.player.getBlockZ();
                if (safeCmd.equalsIgnoreCase(lastIssuedBaritone) && Math.hypot(curX - lastIssuedX, curZ - lastIssuedZ) < 4.0) {
                    sameCmdStrikes++;
                    if (sameCmdStrikes >= 3) {
                        DecisionLogger.log("ANTI-BUCLE", "Comando repetido 3x sin moverse: #" + safeCmd + " -> #explore");
                        safeCmd = "explore";
                        sameCmdStrikes = 0;
                    }
                } else {
                    sameCmdStrikes = 1;
                }
                lastIssuedBaritone = safeCmd;
                lastIssuedX = curX;
                lastIssuedZ = curZ;
            }
            if (!safeCmd.isEmpty()) {
                boolean ok = baritone.executeSafe(safeCmd);
                executedBaritone = "#" + safeCmd + " (ok=" + ok + ")";
                ClankyLog.out("[BaritoneAI] Baritone -> #" + safeCmd + " (ok=" + ok + ")");
                localFeedback("§3[BaritoneAI] Baritone -> #" + safeCmd + (ok ? "" : " (sin efecto)"));
            }
        }

        if (decision.emote != null && !decision.emote.isBlank() && !decision.emote.equalsIgnoreCase("none")) {
            emotes.trigger(decision.emote);
        }

        if (decision.chat != null && !decision.chat.isBlank()) {
            if (isAutonomous) {
                long now = System.currentTimeMillis();
                if ((now - lastAutonomousChatMs) >= config.autonomousChatCooldownSeconds * 1000L) {
                    lastAutonomousChatMs = now;
                    sendChatSafe(client, decision.chat);
                } else {
                    localFeedback("§8[Clanky piensa] §7" + decision.chat.replaceAll("[\\r\\n]+", " ").trim());
                }
            } else {
                sendChatSafe(client, decision.chat);
            }
        }

        ClientPlayerEntity p = client.player;
        String logDetail = String.format(Locale.US,
                "pos=(%d,%d,%d) hp=%.1f food=%d armor=%d pico=%d sword=%d axe=%d blk=%d/%d home=%s | plan=\"%s\" | cmd=\"%s\" | act=\"%s\" | emote=%s | chat=\"%s\"",
                p.getBlockX(), p.getBlockY(), p.getBlockZ(), p.getHealth(), p.getHungerManager().getFoodLevel(),
                p.getArmor(),
                SurvivalCrafter.getBestPickaxeTier(p), SurvivalCrafter.getBestSwordTier(p), SurvivalCrafter.getBestAxeTier(p),
                HouseBuilder.countReadyBuildingBlocks(p), HouseBuilder.countPotentialBuildingBlocks(p),
                config.hasHome ? "SI" : "NO",
                currentSubgoal, executedBaritone, executedAction,
                (decision.emote == null ? "none" : decision.emote),
                (decision.chat == null ? "" : decision.chat));
        DecisionLogger.log(isAutonomous ? "VIDA" : "ORDEN", logDetail);
    }

    private boolean looksLikeActionCommand(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String clean = raw.trim().replaceFirst("^[#/]+", "").toLowerCase(Locale.ROOT);
        int sp = clean.indexOf(' ');
        String verb = (sp < 0) ? clean : clean.substring(0, sp);
        return verb.equals("interact") || verb.equals("interact_block") || verb.equals("use_block")
                || verb.equals("inspect") || verb.equals("interact_entity") || verb.equals("talk")
                || verb.equals("use_item") || verb.equals("hunt") || verb.equals("cazar")
                || verb.equals("sleep") || verb.equals("dormir")
                || verb.equals("buildhouse") || verb.equals("build_house");
    }

    private String executeAiAction(MinecraftClient client, String rawAction) {
        if (client == null || client.player == null || client.world == null || rawAction == null) return "";
        String clean = rawAction.trim();
        while (clean.startsWith("/") || clean.startsWith("#")) {
            clean = clean.substring(1).trim();
        }
        if (clean.isEmpty() || clean.equalsIgnoreCase("none") || clean.equalsIgnoreCase("null")) return "";

        int sp = clean.indexOf(' ');
        String verb = (sp < 0 ? clean : clean.substring(0, sp)).toLowerCase(Locale.ROOT);
        String arg = (sp < 0 ? "" : clean.substring(sp + 1).trim());
        String curDim = client.world.getRegistryKey().getValue().toString();

        switch (verb) {
            case "interact", "interact_block", "use_block" -> {
                if (worldInteractor.startBlockInteract(client, baritone, arg, (x, z) -> isInsideDangerZone(curDim, x, z))) {
                    return "interact " + arg;
                }
                if (WorldInteractor.parseBlockCoords(arg) == null && !arg.isEmpty()) {
                    if (worldInteractor.startEntityInteract(client, baritone, arg, (x, z) -> isInsideDangerZone(curDim, x, z))) {
                        return "inspect " + arg;
                    }
                    if (worldInteractor.startUseItem(client, baritone, arg)) {
                        return "use_item " + arg;
                    }
                }
            }
            case "inspect", "interact_entity", "talk" -> {
                if (worldInteractor.startEntityInteract(client, baritone, arg, (x, z) -> isInsideDangerZone(curDim, x, z))) {
                    return "inspect " + (arg.isEmpty() ? "cercano" : arg);
                }
            }
            case "use_item", "use" -> {
                if (worldInteractor.startUseItem(client, baritone, arg)) {
                    return "use_item " + arg;
                }
            }
            case "hunt", "cazar" -> {
                if (worldInteractor.startHunt(client, baritone, arg, (x, z) -> isInsideDangerZone(curDim, x, z))) {
                    return "hunt " + (arg.isEmpty() ? "animal" : arg);
                }
            }
            case "sleep", "dormir" -> {
                if (worldInteractor.startSleep(client, baritone, (x, z) -> isInsideDangerZone(curDim, x, z))) {
                    return "sleep";
                }
                if (worldInteractor.startPlaceOwnBed(client, baritone, (x, z) -> isInsideDangerZone(curDim, x, z))) {
                    return "sleep";
                }
                // Antes fallaba en silencio y el LLM creia que estaba durmiendo
                rememberLife(client.world.getDimension().bedWorks()
                        ? "Quise dormir pero no hay ninguna cama segura a 48 bloques."
                        : "Quise dormir pero en esta dimension las camas explotan.");
                DecisionLogger.log("DORMIR", "Pedido de dormir sin cama segura cerca");
            }
            case "recover_grave", "grave", "tumba" -> {
                GraveEntry g = findLatestGrave(curDim, System.currentTimeMillis(), false);
                if (g != null) {
                    BlockPos gp = new BlockPos(g.x, g.y, g.z);
                    if (worldInteractor.startRecoverGrave(client, baritone, gp)) {
                        lastRequestedGravePos = gp;
                        return "recover_grave";
                    }
                }
            }
            case "store_chest", "chest", "cofre" -> {
                if (client.player != null) {
                    BlockPos hp = client.player.getBlockPos();
                    if (worldInteractor.startUseOwnChest(client, baritone, hp)) {
                        return "store_chest";
                    }
                }
            }
            case "buildhouse", "build_house" -> {
                if (!config.hasHome) {
                    houseBuilder.requestBuildNow();
                    DecisionLogger.log("CASA", "LLM solicito iniciar buildhouse");
                    return "buildhouse";
                }
            }
            default -> {
            }
        }
        return "";
    }

    private void sendChatSafe(MinecraftClient client, String rawChat) {
        String clean = rawChat.replaceAll("[\\r\\n]+", " ").trim();
        while (clean.startsWith("/") || clean.startsWith("#") || clean.startsWith(".")) {
            clean = clean.substring(1).trim();
        }
        if (clean.isEmpty()) return;
        if (clean.length() > 160) {
            clean = clean.substring(0, 157) + "...";
        }

        if (!config.sendToServerChat) {
            localFeedback("§d[BaritoneAI (silencio)] §f" + clean);
            return;
        }

        long now = System.currentTimeMillis();
        if (isDuplicateRecentPublicChat(clean, now)) {
            localFeedback("§7[BaritoneAI dedup] §f" + clean);
            return;
        }
        if ((now - lastChatSentMs) < config.chatCooldownSeconds * 1000L) {
            localFeedback("§7[BaritoneAI cooldown] §f" + clean);
            return;
        }
        if (client.getNetworkHandler() != null) {
            lastChatSentMs = now;
            synchronized (sentRecently) {
                sentRecently.addLast(new SentEntry(clean, now));
            }
            synchronized (recentPublicChats) {
                recentPublicChats.addLast(new SentEntry(clean.toLowerCase(Locale.ROOT), now));
                while (recentPublicChats.size() > 10) {
                    recentPublicChats.removeFirst();
                }
            }
            ClankyLog.out("[BaritoneAI] Chat saliente -> " + clean);
            client.getNetworkHandler().sendChatMessage(clean);
        }
    }

    private boolean isDuplicateRecentPublicChat(String clean, long now) {
        String norm = clean.toLowerCase(Locale.ROOT).replaceAll("\\.\\.\\.$", "").trim();
        if (norm.length() < 8) return false;
        synchronized (recentPublicChats) {
            while (!recentPublicChats.isEmpty() && (now - recentPublicChats.peekFirst().timeMs()) > 300000L) {
                recentPublicChats.removeFirst();
            }
            for (SentEntry e : recentPublicChats) {
                String prev = e.text().replaceAll("\\.\\.\\.$", "").trim();
                if (prev.equals(norm)
                        || (norm.length() >= 20 && prev.startsWith(norm))
                        || (prev.length() >= 20 && norm.startsWith(prev))) {
                    return true;
                }
            }
        }
        return false;
    }

    private String collectTelemetry(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        ClientWorld w = client.world;
        if (p == null || w == null) return "Sin mundo cargado.";

        StringBuilder sb = new StringBuilder();
        sb.append("ESTADO JUGADOR:\n");
        sb.append("- Nombre: ").append(p.getName().getString()).append("\n");
        sb.append("- Vida: ").append(String.format(Locale.US, "%.1f/%.1f", p.getHealth(), p.getMaxHealth()))
                .append(" | Hambre: ").append(p.getHungerManager().getFoodLevel()).append("/20")
                .append(" | Armadura: ").append(p.getArmor()).append("/20\n");
        sb.append("- Posicion: ").append(p.getBlockX()).append(", ").append(p.getBlockY()).append(", ").append(p.getBlockZ())
                .append(" | Dimension: ").append(w.getRegistryKey().getValue()).append("\n");
        sb.append("- En mano: ").append(p.getMainHandStack().isEmpty() ? "nada"
                : p.getMainHandStack().getName().getString() + " x" + p.getMainHandStack().getCount()).append("\n");
        int pickTier = SurvivalCrafter.getBestPickaxeTier(p);
        int axeTier = SurvivalCrafter.getBestAxeTier(p);
        int swordTier = SurvivalCrafter.getBestSwordTier(p);
        sb.append("- Herramientas: Pico=").append(SurvivalCrafter.tierLabel(pickTier))
                .append(", Hacha=").append(SurvivalCrafter.tierLabel(axeTier))
                .append(", Espada=").append(SurvivalCrafter.tierLabel(swordTier)).append("\n");
        sb.append("- Baritone activo: ").append(baritone.isPathing() ? "SI" : "NO")
                .append(" | Construyendo casa: ").append(houseBuilder.isBuilding(baritone) ? "SI" : "NO")
                .append(" | Accion mundo/mods: ").append(worldInteractor.getActiveDescription()).append("\n");
        sb.append("- Sub-objetivo actual: ").append(currentSubgoal).append("\n");

        long tod = Math.floorMod(w.getTimeOfDay(), 24000L);
        String phase = (tod < 12000L) ? "DIA" : (tod < 13500L ? "ATARDECER" : (tod < 22500L ? "NOCHE" : "AMANECER"));
        String weather = w.isThundering() ? "tormenta" : (w.isRaining() ? "lluvia" : "despejado");
        boolean sky = w.isSkyVisible(p.getBlockPos());
        String biome = w.getBiome(p.getBlockPos()).getKey().map(k -> k.getValue().toString()).orElse("desconocido");
        sb.append("- Entorno: ").append(phase).append(" (").append(tod).append("t), clima ").append(weather)
                .append(", ").append(sky ? "exterior" : (p.getBlockY() < 58 ? "bajo tierra" : "bajo arbol/techo")).append(", bioma ").append(biome).append("\n");
        boolean canSleep = NightRest.canSleepNow(tod, w.isRaining(), w.isThundering());
        boolean bedsWork = w.getDimension().bedWorks();
        if (canSleep || !bedsWork || tod >= 11000L) {
            String bedDim = w.getRegistryKey().getValue().toString();
            BlockPos bed = worldInteractor.findNearestBed(client, (x, z) -> isInsideDangerZone(bedDim, x, z));
            String bedLabel = (bed == null) ? null
                    : ModKnowledge.formatBlockId(Registries.BLOCK.getId(w.getBlockState(bed).getBlock()));
            int bedDist = (bed == null) ? -1 : (int) Math.round(Math.sqrt(bed.getSquaredDistance(p.getBlockPos())));
            String refusal = (System.currentTimeMillis() - lastBedRefusalMs) < 120000L ? lastBedRefusal : null;
            sb.append(NightRest.promptLine(canSleep, bedsWork, bedLabel, bedDist, refusal,
                    WorldInteractor.hasBedItem(p)));
        }

        if (config.hasHome) {
            double hDist = Math.hypot(p.getBlockX() - config.homeX, p.getBlockZ() - config.homeZ);
            boolean homeDanger = isInsideDangerZone(w.getRegistryKey().getValue().toString(), config.homeX, config.homeZ);
            sb.append("- Hogar propio: ").append(config.homeX).append(", ").append(config.homeY).append(", ").append(config.homeZ)
                    .append(" (a ").append(Math.round(hDist)).append("m / max ").append(config.maxHomeRadius).append("m)")
                    .append(homeDanger ? " [ZONA PELIGROSA TEMPORAL — NO VOLVER TODAVIA]" : "").append("\n");
        } else {
            sb.append("- Hogar propio: NINGUNO (Mision activa: conseguir/construir casa propia | ")
                    .append(houseBuilder.getStatusSummary(p)).append(")\n");
        }

        int foodItems = 0;
        List<String> usableItems = new ArrayList<>();
        sb.append("- Inventario (top): ");
        int shown = 0;
        for (int i = 0; i < p.getInventory().main.size(); i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty()) {
                Identifier iid = Registries.ITEM.getId(st.getItem());
                if (st.isFood()) foodItems += st.getCount();
                if (ModKnowledge.isUsableInterestingItem(iid) && usableItems.size() < 4) {
                    usableItems.add(ModKnowledge.formatBlockId(iid));
                }
                if (shown < 10) {
                    if (shown > 0) sb.append(", ");
                    sb.append(st.getName().getString()).append(" x").append(st.getCount());
                    if (!iid.getNamespace().equals("minecraft")) {
                        sb.append(" [").append(iid).append("]");
                    }
                    shown++;
                }
            }
        }
        if (shown == 0) sb.append("vacio");
        sb.append(" | Comida total: ").append(foodItems);
        if (!usableItems.isEmpty()) {
            sb.append(" | Items usables (use_item): ").append(String.join(", ", usableItems));
        }
        sb.append("\n");

        sb.append("- Jugadores cercanos (<96b): ");
        int pCount = 0;
        for (PlayerEntity other : w.getPlayers()) {
            if (other == p) continue;
            float d = other.distanceTo(p);
            if (d <= 96.0f && pCount < 10) {
                if (pCount > 0) sb.append(", ");
                sb.append(other.getName().getString()).append(" (").append(Math.round(d)).append("m)");
                pCount++;
            }
        }
        if (pCount == 0) sb.append("ninguno");
        sb.append("\n");

        sb.append("- Hostiles cercanos (<64b): ");
        int mCount = 0;
        for (Entity e : w.getEntities()) {
            if (e instanceof HostileEntity) {
                float d = e.distanceTo(p);
                if (d <= 64.0f && mCount < 12) {
                    if (mCount > 0) sb.append(", ");
                    sb.append(ModKnowledge.formatEntityLabel(e)).append(" (").append(Math.round(d)).append("m)");
                    mCount++;
                }
            }
        }
        if (mCount == 0) sb.append("ninguno");
        sb.append("\n");

        sb.append("- NPCs/fauna/drops cercanos (<56b): ");
        int aCount = 0;
        int itemDrops = 0;
        for (Entity e : w.getEntities()) {
            float d = e.distanceTo(p);
            if (d <= 56.0f && ModKnowledge.isInspectableNpcOrEntity(e) && aCount < 10) {
                if (aCount > 0) sb.append(", ");
                sb.append(ModKnowledge.formatEntityLabel(e)).append(" (").append(Math.round(d)).append("m)");
                aCount++;
            } else if (d <= 32.0f && e instanceof ItemEntity) {
                itemDrops++;
            }
        }
        if (aCount == 0) sb.append("ninguno");
        if (itemDrops > 0) sb.append(" | drops en el suelo: ").append(itemDrops);
        sb.append("\n");

        String memBlock = memoryStore.formatForPrompt(p.getBlockX(), p.getBlockZ(), 5);
        if (!memBlock.isEmpty()) sb.append(memBlock);
        sb.append(strategyRL.formatForPrompt(p.getBlockX(), p.getBlockZ(),
                w.getDimension().bedWorks() && NightRest.canSleepNow(tod, w.isRaining(), w.isThundering())));

        sb.append("- Recursos naturales cercanos (r20): ").append(scanNearbyResources(w, p.getBlockPos())).append("\n");
        sb.append("- Bloques interactivos/mods cercanos (r24): ").append(scanNearbyInteractiveBlocks(w, p.getBlockPos())).append("\n");

        pruneExpiredGraves(System.currentTimeMillis());
        synchronized (pendingGraves) {
            if (!pendingGraves.isEmpty()) {
                long nowMs = System.currentTimeMillis();
                String curDim = w.getRegistryKey().getValue().toString();
                List<GraveEntry> shownGraves = nearestFirst(pendingGraves,
                        g -> curDim.equals(g.dimension),
                        g -> Math.hypot(g.x - p.getBlockX(), g.z - p.getBlockZ()),
                        MAX_GRAVES_IN_PROMPT);
                sb.append("- Tumbas tuyas pendientes (YIGD, se recuperan con action 'recover_grave'");
                if (pendingGraves.size() > shownGraves.size()) {
                    sb.append("; mostrando las ").append(shownGraves.size()).append(" mas cercanas de ").append(pendingGraves.size());
                }
                sb.append("):\n");
                for (GraveEntry g : shownGraves) {
                    double d = Math.hypot(g.x - p.getBlockX(), g.z - p.getBlockZ());
                    long minsAgo = Math.max(0L, (nowMs - g.timestampMs) / 60000L);
                    String status = (nowMs < g.cooldownUntilMs) ? "en espera por peligro" : "lista";
                    sb.append("  * (").append(g.x).append(", ").append(g.y).append(", ").append(g.z)
                            .append(") dim=").append(g.dimension)
                            .append(" a ").append(Math.round(d)).append("m (hace ").append(minsAgo)
                            .append("m, intentos=").append(g.attempts).append(", ").append(status).append(")\n");
                }
            }
        }

        pruneExpiredDangerZones(System.currentTimeMillis());
        synchronized (dangerZones) {
            if (!dangerZones.isEmpty()) {
                sb.append("- Zonas peligrosas donde moriste recientemente (PROHIBIDO VOLVER):\n");
                long nowMs = System.currentTimeMillis();
                for (DangerZone dz : dangerZones) {
                    long minsAgo = Math.max(0L, (nowMs - dz.timestampMs) / 60000L);
                    sb.append("  ! (").append(dz.x).append(", ").append(dz.y).append(", ").append(dz.z)
                            .append(") radio ").append(dz.radius).append("m — causa: ").append(dz.cause)
                            .append(" (muertes=").append(dz.deaths).append(", hace ").append(minsAgo).append("m)\n");
                }
            }
        }

        synchronized (lifeMemory) {
            if (!lifeMemory.isEmpty()) {
                sb.append("- Memoria reciente de vida:\n");
                for (String mem : lifeMemory) {
                    sb.append("  * ").append(mem).append("\n");
                }
            }
        }

        synchronized (recentChat) {
            if (!recentChat.isEmpty()) {
                sb.append("- Ultimo chat:\n");
                for (String line : recentChat) {
                    sb.append("  > ").append(line).append("\n");
                }
            }
        }
        return sb.toString();
    }

    private String scanNearbyResources(ClientWorld w, BlockPos center) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                if (dx * dx + dz * dz > 400) continue;
                for (int dy = -6; dy <= 10; dy++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    var st = w.getBlockState(pos);
                    if (st.isAir()) continue;
                    Identifier bid = Registries.BLOCK.getId(st.getBlock());
                    if (ModKnowledge.isGatherableNaturalBlock(bid)) {
                        String label = ModKnowledge.formatBlockId(bid);
                        counts.merge(label, 1, Integer::sum);
                    }
                }
            }
        }
        if (counts.isEmpty()) return "nada destacable a simple vista";
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counts.entrySet());
        // Priorizar recursos de mods (con ':') y cultivos/flores antes de bloques comunes repetidos
        entries.sort((a, b) -> {
            boolean aMod = a.getKey().contains(":");
            boolean bMod = b.getKey().contains(":");
            if (aMod != bMod) return aMod ? -1 : 1;
            return Integer.compare(b.getValue(), a.getValue());
        });
        StringBuilder out = new StringBuilder();
        int added = 0;
        for (Map.Entry<String, Integer> entry : entries) {
            if (added > 0) out.append(", ");
            out.append(entry.getKey()).append("(").append(entry.getValue()).append(")");
            added++;
            if (added >= 10) break;
        }
        return out.toString();
    }

    private String scanNearbyInteractiveBlocks(ClientWorld w, BlockPos center) {
        record PoiEntry(String label, BlockPos pos, double distSq) {}
        Map<String, PoiEntry> closestByLabel = new LinkedHashMap<>();
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -24; dx <= 24; dx++) {
            for (int dz = -24; dz <= 24; dz++) {
                if (dx * dx + dz * dz > 576) continue;
                for (int dy = -6; dy <= 10; dy++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    var st = w.getBlockState(pos);
                    if (st.isAir()) continue;
                    Identifier bid = Registries.BLOCK.getId(st.getBlock());
                    if (!ModKnowledge.isInteractivePoiBlock(bid, st)) continue;
                    String label = ModKnowledge.formatBlockId(bid);
                    double dSq = dx * dx + dy * dy + dz * dz;
                    PoiEntry prev = closestByLabel.get(label);
                    if (prev == null || dSq < prev.distSq) {
                        closestByLabel.put(label, new PoiEntry(label, pos.toImmutable(), dSq));
                    }
                }
            }
        }
        if (closestByLabel.isEmpty()) return "ninguno a simple vista";
        List<PoiEntry> sorted = new ArrayList<>(closestByLabel.values());
        sorted.sort(Comparator.comparingDouble(PoiEntry::distSq));
        StringBuilder out = new StringBuilder();
        int added = 0;
        for (PoiEntry e : sorted) {
            if (added > 0) out.append(", ");
            out.append(e.label).append("@(").append(e.pos.getX()).append(",")
                    .append(e.pos.getY()).append(",").append(e.pos.getZ()).append(")");
            added++;
            if (added >= 8) break;
        }
        return out.toString();
    }

    private void printStatus(FabricClientCommandSource src) {
        pruneExpiredDangerZones(System.currentTimeMillis());
        int dangerCount;
        synchronized (dangerZones) {
            dangerCount = dangerZones.size();
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        String toolsStr = "N/A";
        String houseStr = config.hasHome
                ? (config.homeX + "," + config.homeY + "," + config.homeZ + " (r=" + config.maxHomeRadius + "m)")
                : "sin casa propia";
        if (mc.player != null) {
            toolsStr = "Pico=" + SurvivalCrafter.tierLabel(SurvivalCrafter.getBestPickaxeTier(mc.player))
                    + ", Espada=" + SurvivalCrafter.tierLabel(SurvivalCrafter.getBestSwordTier(mc.player))
                    + ", Hacha=" + SurvivalCrafter.tierLabel(SurvivalCrafter.getBestAxeTier(mc.player));
            if (!config.hasHome) {
                houseStr = "sin casa propia | " + houseBuilder.getStatusSummary(mc.player);
            }
        }
        src.sendFeedback(Text.literal("§b[BaritoneAI] Estado (v" + MOD_VERSION + ", headless=" + HEADLESS + ", bot=" + BOT_MODE + "):"
                + "\n §7- Endpoint: §f" + config.endpoint
                + "\n §7- Modelo: §f" + config.model
                + "\n §7- Persona: §f" + config.persona
                + "\n §7- Vida autonoma: §f" + (config.autonomousLife ? "ON (" + config.lifeCycleSeconds + "s)" : "OFF")
                + "\n §7- MainGoal: §f" + config.mainGoal
                + "\n §7- Corto plazo: §f" + (config.shortTermGoal.isEmpty() ? "(libre)" : config.shortTermGoal)
                + "\n §7- Mediano plazo: §f" + (config.mediumTermGoal.isEmpty() ? "(libre)" : config.mediumTermGoal)
                + "\n §7- Plan actual: §f" + currentSubgoal
                + "\n §7- Herramientas: §f" + toolsStr
                + "\n §7- Hogar / Mision casa: §f" + houseStr
                + "\n §7- Mods de contenido detectados: §f" + ModKnowledge.getLoadedGameplayModCount()
                + "\n §7- Accion mundo/mods: §f" + worldInteractor.getActiveDescription()
                + "\n §7- Zonas peligrosas evitadas: §f" + dangerCount
                + "\n §7- Escucha chat: §f" + config.listenMode + " (trigger: \"" + config.triggerWord + "\")"
                + "\n §7- Control por chat (chatControllers): §f" + (config.chatControllers.isEmpty() ? "nadie" : String.join(", ", config.chatControllers))
                + "\n §7- Auto-reaccion: §f" + (config.autoReact ? "ON" : "OFF")
                + "\n §7- Silencio (solo local): §f" + (!config.sendToServerChat ? "ON" : "OFF")
                + "\n §7- Baritone OK: §f" + baritone.isAvailable() + " | Caminando: " + baritone.isPathing()
                + " | Construyendo: " + houseBuilder.isBuilding(baritone)));
    }

    private void printHelp(FabricClientCommandSource src) {
        src.sendFeedback(Text.literal("§b[BaritoneAI] Comandos (100% cliente):"
                + "\n §f/ai <orden> §7- Pide algo (ej: busca hierro o prueba esa waystone)"
                + "\n §f/ai stop §7- Frena Baritone, interacciones y emotes al instante"
                + "\n §f/ai persona <realista|explorador|guardaespaldas|caotico|normal>"
                + "\n §f/ai goal <texto> §7- Cambia el mainGoal general"
                + "\n §f/ai short <texto|clear> §7- Cambia objetivo a corto plazo"
                + "\n §f/ai medium <texto|clear> §7- Cambia objetivo a mediano plazo"
                + "\n §f/ai goals §7- Muestra jerarquia completa de objetivos"
                + "\n §f/ai interact <bloque|x y z|inspect ...|hunt ...> §7- Interactua con el mundo/mods"
                + "\n §f/ai life <on|off> §7- Activa/pausa su vida autonoma"
                + "\n §f/ai sethome | clearhome | buildhouse | radius <m>"
                + "\n §f/ai dangers | cleardangers"
                + "\n §f/ai listen <trigger|all|off> | silent <on|off> | auto <on|off> | status | reload"));
    }

    private void logScreenChange(Screen screen) {
        String key = (screen == null) ? "NONE" : (screen.getClass().getName() + "|" + screen.getTitle().getString());
        if (key.equals(lastLoggedScreen)) return;
        lastLoggedScreen = key;
        if (screen == null) return;

        StringBuilder extra = new StringBuilder();
        for (Class<?> c = screen.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Text.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object val = f.get(screen);
                        if (val instanceof Text t) {
                            String txt = t.getString().replaceAll("§.", "").trim();
                            if (!txt.isEmpty()) {
                                extra.append(" ").append(f.getName()).append("='").append(txt).append("'");
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        ClankyLog.out("[BaritoneAI] Screen -> " + screen.getClass().getSimpleName()
                + " title='" + screen.getTitle().getString() + "'" + extra);
    }

    private void updateForwardGaze(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        double x = player.getX();
        double z = player.getZ();
        if (Double.isNaN(lastWalkX) || Double.isNaN(lastWalkZ)) {
            lastWalkX = x;
            lastWalkZ = z;
            offHeadingWalkTicks = 0;
            return;
        }
        double dx = x - lastWalkX;
        double dz = z - lastWalkZ;
        lastWalkX = x;
        lastWalkZ = z;

        double horiz = Math.hypot(dx, dz);
        boolean busyHands = (client.options != null && (client.options.attackKey.isPressed() || client.options.useKey.isPressed()))
                || (client.interactionManager != null && client.interactionManager.isBreakingBlock());
        if (horiz <= 0.04 || horiz > 2.5 || reflexes.isBusyWithLook() || emotes.isActive() || player.handSwinging || busyHands) {
            offHeadingWalkTicks = 0;
            return;
        }

        float p = player.getPitch();
        player.setPitch(MathHelper.clamp(p + (4.0f - p) * 0.18f, -45.0f, 45.0f));

        float moveYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float diff = MathHelper.wrapDegrees(moveYaw - player.getYaw());
        if (Math.abs(diff) > 30.0f && horiz > 0.07) {
            offHeadingWalkTicks++;
            if (offHeadingWalkTicks >= 5) {
                float nextYaw = player.getYaw() + diff * 0.22f;
                player.setYaw(nextYaw);
                player.setHeadYaw(nextYaw);
            }
        } else {
            offHeadingWalkTicks = 0;
        }
    }

    private boolean looksLikeDeathBroadcast(String lowerSys) {
        return lowerSys.contains("slain") || lowerSys.contains("shot")
                || lowerSys.contains("blown up") || lowerSys.contains("drowned")
                || lowerSys.contains("fell") || lowerSys.contains("lava")
                || lowerSys.contains("burnt") || lowerSys.contains("burned")
                || lowerSys.contains("died") || lowerSys.contains("killed")
                || lowerSys.contains("suffocated") || lowerSys.contains("starved")
                || lowerSys.contains("withered") || lowerSys.contains("hit the ground")
                || lowerSys.contains("pricked") || lowerSys.contains("squished")
                || lowerSys.contains("kinetic") || lowerSys.contains("magic")
                || lowerSys.contains("stung") || lowerSys.contains("frozen");
    }

    private void recordDeathZone(MinecraftClient client, boolean wasRecoveringGrave, BlockPos recoveringTarget) {
        ClientPlayerEntity p = client.player;
        ClientWorld w = client.world;
        if (p == null || w == null) return;
        int x = p.getBlockX();
        int y = p.getBlockY();
        int z = p.getBlockZ();
        String dim = w.getRegistryKey().getValue().toString();
        long now = System.currentTimeMillis();

        String cause;
        if (!lastDeathCause.isEmpty() && (now - lastDeathCauseMs) < 6000L) {
            cause = lastDeathCause;
        } else if (p.isInLava()) {
            cause = "lava";
        } else if (p.isSubmergedInWater()) {
            cause = "agua profunda";
        } else {
            HostileEntity nearMob = null;
            float best = 14.0f;
            for (Entity e : w.getEntities()) {
                if (e instanceof HostileEntity h && h.isAlive()) {
                    float d = h.distanceTo(p);
                    if (d < best) {
                        best = d;
                        nearMob = h;
                    }
                }
            }
            if (nearMob != null) {
                cause = nearMob.getType().getName().getString();
            } else if (p.fallDistance > 3.5f) {
                cause = "caida";
            } else {
                cause = "peligro desconocido";
            }
        }

        DangerZone updated = null;
        synchronized (dangerZones) {
            for (DangerZone dz : dangerZones) {
                if (dz.dimension.equals(dim) && Math.hypot(dz.x - x, dz.z - z) < 28.0) {
                    dz.x = (dz.x + x) / 2;
                    dz.y = y;
                    dz.z = (dz.z + z) / 2;
                    dz.cause = cause;
                    dz.timestampMs = now;
                    dz.deaths++;
                    dz.radius = dz.deaths >= 3 ? 68 : 52;
                    updated = dz;
                    break;
                }
            }
            if (updated == null) {
                updated = new DangerZone(x, y, z, dim, cause, now, 1, 36);
                dangerZones.add(updated);
                while (dangerZones.size() > 8) {
                    dangerZones.remove(0);
                }
            }
        }

        lastRecordedDeathSummary = "(" + updated.x + "," + updated.y + "," + updated.z + ") por " + cause;
        synchronized (lifeMemory) {
            lifeMemory.addLast("Mori cerca de " + lastRecordedDeathSummary + "; evitar esa zona.");
            while (lifeMemory.size() > 6) {
                lifeMemory.removeFirst();
            }
        }
        pendingPostDeathReplan = true;
        ClankyLog.out("[BaritoneAI] Zona peligrosa registrada en (" + updated.x + "," + updated.y + "," + updated.z
                + ") radio=" + updated.radius + "m causa=" + cause);
        DecisionLogger.log("MUERTE", "(" + updated.x + "," + updated.y + "," + updated.z
                + ") radio=" + updated.radius + "m causa=" + cause);
        strategyRL.recordOutcome(x, z, "idle", true);

        if (config.hasHome && Math.hypot(config.homeX - x, config.homeZ - z) < 28.0) {
            ClankyLog.out("[BaritoneAI] Muerte cerca del hogar; hogar marcado temporalmente en zona peligrosa (no se borra).");
            DecisionLogger.log("MUERTE", "Hogar temporalmente dentro de zona peligrosa (" + config.homeX + "," + config.homeZ + ")");
        }

        if (wasRecoveringGrave && recoveringTarget != null) {
            DecisionLogger.log("TUMBA", "Muerte yendo a tumba en " + recoveringTarget.toShortString() + "; enfriamiento 5m");
            failGraveNear(dim, recoveringTarget, 14.0, now + 5L * 60L * 1000L);
        }
    }

    private void recordGraveLocation(int x, int y, int z, String dim, long now) {
        synchronized (pendingGraves) {
            for (GraveEntry g : pendingGraves) {
                if (g.dimension.equals(dim) && Math.hypot(g.x - x, g.z - z) <= 8.0) {
                    g.x = x;
                    g.y = y;
                    g.z = z;
                    g.timestampMs = now;
                    return;
                }
            }
            pendingGraves.add(new GraveEntry(x, y, z, dim, now));
        }
        saveGraves();
        ClankyLog.out("[BaritoneAI] Tumba YIGD persistente registrada en (" + x + "," + y + "," + z + ") dim=" + dim);
        DecisionLogger.log("TUMBA", "Tumba detectada en (" + x + "," + y + "," + z + ") dim=" + dim);
    }

    static final int MAX_GRAVES_IN_PROMPT = 3;

    /**
     * Devuelve hasta limit elementos: primero los de la dimension actual, y dentro de cada grupo los mas cercanos.
     * Se usa para no meter todas las tumbas guardadas en cada prompt.
     */
    static <T> List<T> nearestFirst(List<T> items, java.util.function.Predicate<T> inCurrentDim,
                                    java.util.function.ToDoubleFunction<T> distance, int limit) {
        List<T> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.<T, Boolean>comparing(t -> !inCurrentDim.test(t))
                .thenComparingDouble(distance));
        return new ArrayList<>(sorted.subList(0, Math.min(Math.max(0, limit), sorted.size())));
    }

    private void pruneExpiredGraves(long now) {
        // Las tumbas YIGD son persistentes: solo se eliminan al recuperarlas con click derecho.
    }

    private void loadGraves() {
        synchronized (pendingGraves) {
            pendingGraves.clear();
            if (!Files.exists(GRAVES_PATH)) return;
            try (java.io.Reader r = Files.newBufferedReader(GRAVES_PATH, StandardCharsets.UTF_8)) {
                java.lang.reflect.Type t = new com.google.gson.reflect.TypeToken<List<GraveEntry>>() {}.getType();
                List<GraveEntry> loaded = GRAVES_GSON.fromJson(r, t);
                if (loaded != null) pendingGraves.addAll(loaded);
            } catch (Exception e) {
                ClankyLog.warn("TUMBA", "No pude leer " + GRAVES_PATH, e);
            }
        }
    }

    private void saveGraves() {
        synchronized (pendingGraves) {
            try {
                Path parent = GRAVES_PATH.getParent();
                if (parent != null) Files.createDirectories(parent);
                try (java.io.Writer w = Files.newBufferedWriter(GRAVES_PATH, StandardCharsets.UTF_8)) {
                    GRAVES_GSON.toJson(pendingGraves, w);
                }
            } catch (Exception e) {
                ClankyLog.warn("TUMBA", "No pude guardar " + GRAVES_PATH, e);
            }
        }
    }

    private GraveEntry findLatestGrave(String dim, long now, boolean ignoreCooldown) {
        pruneExpiredGraves(now);
        synchronized (pendingGraves) {
            for (int i = pendingGraves.size() - 1; i >= 0; i--) {
                GraveEntry g = pendingGraves.get(i);
                if (!g.dimension.equals(dim)) continue;
                if (!ignoreCooldown && now < g.cooldownUntilMs) continue;
                return g;
            }
        }
        return null;
    }

    private void removeGraveNear(String dim, BlockPos pos, double radius, boolean rewardMemories) {
        if (pos == null) return;
        synchronized (pendingGraves) {
            boolean removed = pendingGraves.removeIf(g -> (dim.isEmpty() || g.dimension.equals(dim))
                    && Math.hypot(g.x - pos.getX(), g.z - pos.getZ()) <= radius);
            if (removed) {
                saveGraves();
                if (rewardMemories) {
                    memoryStore.autoVoteRecent(1);
                }
            }
        }
    }

    private void failGraveNear(String dim, BlockPos pos, double radius, long cooldownUntilMs) {
        if (pos == null) return;
        synchronized (pendingGraves) {
            int dropped = registerGraveFailure(pendingGraves, dim, pos, radius, cooldownUntilMs);
            saveGraves();
            if (dropped > 0) {
                DecisionLogger.log("TUMBA", "Descartadas " + dropped + " tumba(s) cerca de " + pos.toShortString()
                        + " tras " + MAX_GRAVE_ATTEMPTS + " intentos fallidos");
            }
        }
    }

    /**
     * Suma un intento fallido a las tumbas cercanas a pos. Las que llegan a MAX_GRAVE_ATTEMPTS se descartan;
     * al resto se les aplica enfriamiento. Devuelve cuantas se descartaron.
     */
    static int registerGraveFailure(List<GraveEntry> graves, String dim, BlockPos pos, double radius, long cooldownUntilMs) {
        if (graves == null || pos == null) return 0;
        String d = (dim == null) ? "" : dim;
        int dropped = 0;
        for (Iterator<GraveEntry> it = graves.iterator(); it.hasNext(); ) {
            GraveEntry g = it.next();
            if ((d.isEmpty() || d.equals(g.dimension))
                    && Math.hypot(g.x - pos.getX(), g.z - pos.getZ()) <= radius) {
                g.attempts++;
                if (g.attempts >= MAX_GRAVE_ATTEMPTS) {
                    it.remove();
                    dropped++;
                } else {
                    g.cooldownUntilMs = Math.max(g.cooldownUntilMs, cooldownUntilMs);
                }
            }
        }
        return dropped;
    }

    private void pruneExpiredDangerZones(long now) {
        synchronized (dangerZones) {
            dangerZones.removeIf(dz -> (now - dz.timestampMs) > DANGER_ZONE_EXPIRY_MS);
        }
    }

    private boolean isInsideDangerZone(String dim, int x, int z) {
        synchronized (dangerZones) {
            for (DangerZone dz : dangerZones) {
                if (dz.dimension.equals(dim) && Math.hypot(dz.x - x, dz.z - z) <= dz.radius) {
                    return true;
                }
            }
        }
        return false;
    }

    private DangerZone findTooCloseDangerZone(String dim, int x, int z, long now) {
        synchronized (dangerZones) {
            for (DangerZone dz : dangerZones) {
                if (dz.dimension.equals(dim) && (now - dz.timestampMs) > 12000L
                        && Math.hypot(dz.x - x, dz.z - z) <= (dz.radius * 0.65)) {
                    return dz;
                }
            }
        }
        return null;
    }

    private int[] computeTangentialEscapeXZ(int px, int pz, int dx, int dz, int distance,
                                            boolean hasHome, int hx, int hz) {
        double vx = px - dx;
        double vz = pz - dz;
        double len = Math.hypot(vx, vz);
        if (len < 1.0) {
            vx = 1.0;
            vz = 0.0;
            len = 1.0;
        }
        double ux = vx / len;
        double uz = vz / len;
        double ang = Math.toRadians(70.0);
        double c = Math.cos(ang);
        double s = Math.sin(ang);
        int ex1 = dx + (int) Math.round((ux * c - uz * s) * distance);
        int ez1 = dz + (int) Math.round((ux * s + uz * c) * distance);
        int ex2 = dx + (int) Math.round((ux * c + uz * s) * distance);
        int ez2 = dz + (int) Math.round((-ux * s + uz * c) * distance);
        if (hasHome) {
            double d1 = Math.hypot(ex1 - hx, ez1 - hz);
            double d2 = Math.hypot(ex2 - hx, ez2 - hz);
            return (d1 <= d2) ? new int[]{ex1, ez1} : new int[]{ex2, ez2};
        }
        return new int[]{ex1, ez1};
    }

    private long getConfigMtime() {
        try {
            if (Files.exists(AiConfig.CONFIG_PATH)) {
                return Files.getLastModifiedTime(AiConfig.CONFIG_PATH).toMillis();
            }
        } catch (Exception ignored) {
        }
        return 0L;
    }

    private void saveConfig() {
        config.save();
        lastConfigMtime = getConfigMtime();
        saveHome();
    }

    /** Guarda solo la casa en clanky_state.json, sin tocar la config del humano. */
    private void saveHome() {
        botState.copyFrom(config);
        botState.save();
    }

    private int[] computeEscapeXZ(int px, int pz, int dx, int dz, int distance) {
        double vx = px - dx;
        double vz = pz - dz;
        double len = Math.hypot(vx, vz);
        if (len < 1.0) {
            vx = 1.0;
            vz = 0.0;
            len = 1.0;
        }
        int ex = px + (int) Math.round((vx / len) * distance);
        int ez = pz + (int) Math.round((vz / len) * distance);
        return new int[]{ex, ez};
    }

    private String guardGotoAgainstDangerZones(MinecraftClient client, String safeCmd) {
        if (client.player == null || client.world == null) return safeCmd;
        String lower = safeCmd.toLowerCase(Locale.ROOT).trim();
        if (!lower.startsWith("goto ")) return safeCmd;
        String[] parts = safeCmd.trim().split("\\s+");
        if (parts.length < 3) return safeCmd;
        try {
            int gx = Integer.parseInt(parts[1]);
            int gz = (parts.length >= 4) ? Integer.parseInt(parts[3]) : Integer.parseInt(parts[2]);
            String dim = client.world.getRegistryKey().getValue().toString();
            synchronized (dangerZones) {
                for (DangerZone dz : dangerZones) {
                    if (dz.dimension.equals(dim) && Math.hypot(dz.x - gx, dz.z - gz) <= dz.radius) {
                        int[] esc = computeEscapeXZ(client.player.getBlockX(), client.player.getBlockZ(),
                                dz.x, dz.z, 45);
                        ClankyLog.out("[BaritoneAI] Anti-muerte bloqueo #goto hacia zona peligrosa ("
                                + gx + "," + gz + ") -> redirigiendo en direccion opuesta (" + esc[0] + "," + esc[1] + ").");
                        return "goto " + esc[0] + " " + esc[1];
                    }
                }
            }
        } catch (NumberFormatException ignored) {
        }
        return safeCmd;
    }

    private String buildPostDeathPrompt(boolean canSpeakPublic) {
        StringBuilder sb = new StringBuilder();
        sb.append("ACABAS DE MORIR Y RESPAWNEAR");
        if (!lastRecordedDeathSummary.isEmpty()) {
            sb.append(" (ultima muerte en ").append(lastRecordedDeathSummary).append(")");
        }
        sb.append(". Aprendiste la leccion: NO vuelvas hacia esas coordenadas peligrosas. ");
        sb.append("OBLIGATORIO en 'memoria': escribe 1 leccion concreta y corta empezando con 'leccion:' basada en como moriste (causa, bioma, equipo o error) para no repetirlo. ");
        sb.append("Elige alejarte en direccion opuesta o cambiar de actividad segura (ej. juntar madera/recursos en superficie lejos del peligro, o explore). ");
        sb.append(canSpeakPublic
                ? "Si quieres, comenta brevemente y en tono natural lo que paso sin drama."
                : "Deja 'chat': \"\" en este turno.");
        return sb.toString();
    }

    private String guardMineWithToolTier(MinecraftClient client, String safeCmd) {
        if (client.player == null || client.world == null) return safeCmd;
        String lower = safeCmd.toLowerCase(Locale.ROOT).trim();
        if (!lower.startsWith("mine ")) return safeCmd;
        String[] parts = safeCmd.trim().split("\\s+");
        if (parts.length < 2) return safeCmd;
        String blockToken = (parts.length >= 3 && parts[1].matches("\\d+")) ? parts[2] : parts[1];
        Identifier bid = Identifier.tryParse(blockToken.contains(":") ? blockToken : ("minecraft:" + blockToken));
        if (bid == null || !Registries.BLOCK.containsId(bid)) return "";
        Block block = Registries.BLOCK.get(bid);
        String path = bid.getPath().toLowerCase(Locale.ROOT);
        int requiredTier = ModKnowledge.requiredPickaxeTier(bid, block.getDefaultState().isToolRequired());

        int pickTier = SurvivalCrafter.getBestPickaxeTier(client.player);
        if (pickTier < 0 && (path.endsWith("_log") || path.endsWith("_stem"))) {
            String fullId = bid.getNamespace().equals("minecraft") ? path : bid.toString();
            int curCount = (parts.length >= 3 && parts[1].matches("\\d+")) ? Integer.parseInt(parts[1]) : 1;
            if (curCount < 4) {
                return "mine 4 " + fullId;
            }
            return safeCmd;
        }
        if (pickTier < requiredTier) {
            ClankyLog.out("[BaritoneAI] Anti-mano: bloque '" + bid + "' requiere pico nivel "
                    + requiredTier + " (tengo " + pickTier + ").");
            DecisionLogger.log("ANTI-MANO", "Bloqueado " + bid + " (pico=" + pickTier + ", req=" + requiredTier + ")");
            if (pickTier < 0) {
                String nearbyLog = findNearbyLogBlock(client.world, client.player.getBlockPos());
                return (nearbyLog != null) ? ("mine 4 " + nearbyLog) : "explore";
            }
            if (requiredTier == 1 && pickTier == 0) {
                return "mine 6 stone";
            }
            return "";
        }
        return safeCmd;
    }

    private String findNearbyLogBlock(ClientWorld w, BlockPos center) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        String bestId = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dx = -14; dx <= 14; dx += 2) {
            for (int dz = -14; dz <= 14; dz += 2) {
                for (int dy = -4; dy <= 10; dy++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    Identifier bid = Registries.BLOCK.getId(w.getBlockState(pos).getBlock());
                    String p = bid.getPath();
                    if (p.endsWith("_log") || p.endsWith("_stem")) {
                        double dSq = dx * dx + dy * dy + dz * dz;
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestId = bid.getNamespace().equals("minecraft") ? p : bid.toString();
                        }
                    }
                }
            }
        }
        return bestId;
    }

    /** Cada 30 s, una foto del estado del bot en la consola (para leer el log real sin la telemetria del LLM). */
    private void logHeartbeat(MinecraftClient client) {
        long now = System.currentTimeMillis();
        if ((now - lastHeartbeatMs) < 30000L) return;
        lastHeartbeatMs = now;
        ClientPlayerEntity p = client.player;
        ClientWorld w = client.world;
        if (p == null || w == null) return;
        long tod = Math.floorMod(w.getTimeOfDay(), 24000L);
        ClankyLog.info("ESTADO", String.format(Locale.US,
                "pos=(%d,%d,%d) dim=%s hp=%.1f comida=%d t=%d %s baritone=%s accion=%s crafteo=%s casa=%s llm=%s comiendo=%s fps=%d",
                p.getBlockX(), p.getBlockY(), p.getBlockZ(), w.getRegistryKey().getValue().getPath(),
                p.getHealth(), p.getHungerManager().getFoodLevel(), tod,
                w.isThundering() ? "tormenta" : (w.isRaining() ? "lluvia" : "despejado"),
                baritone.isPathing() ? "caminando" : "quieto", worldInteractor.getActiveDescription(),
                crafter.isBusy() ? "si" : "no", houseBuilder.isBuilding(baritone) ? "si" : "no",
                llm.isBusy() ? "pensando" : "libre", reflexes.isEating() ? "si" : "no", client.getCurrentFps()));
    }

    private void localFeedback(String msg) {
        ClankyLog.info("FEEDBACK", msg == null ? "" : msg.replaceAll("§.", ""));
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.inGameHud != null) {
            client.inGameHud.getChatHud().addMessage(Text.literal(msg));
        }
    }
}
