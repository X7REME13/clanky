package com.localai.baritoneai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class StrategyRL {
    public static final Path RL_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/clanky_rl.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static class StratStats {
        public int count = 0;
        public double totalReward = 0.0;
        public double avgReward = 0.0;
    }

    public static class RLState {
        public int targetX = 0;
        public int targetZ = 3000;
        public double bestDist = Double.MAX_VALUE;
        public double lastDist = -1.0;
        public String lastStrategy = "";
        public int totalSteps = 0;
        public double lastReward = 0.0;
        public Map<String, StratStats> stats = new LinkedHashMap<>();
    }

    private RLState state = new RLState();

    public synchronized void load() {
        if (!Files.exists(RL_PATH)) {
            state = new RLState();
            return;
        }
        try (Reader r = Files.newBufferedReader(RL_PATH, StandardCharsets.UTF_8)) {
            RLState loaded = GSON.fromJson(r, RLState.class);
            if (loaded != null) {
                state = loaded;
                if (state.stats == null) state.stats = new LinkedHashMap<>();
            }
        } catch (Exception ex) {
            System.err.println("[BaritoneAI] Error cargando clanky_rl.json: " + ex.getMessage());
        }
    }

    public synchronized void save() {
        try {
            Path parent = RL_PATH.getParent();
            if (parent != null) Files.createDirectories(parent);
            try (Writer w = Files.newBufferedWriter(RL_PATH, StandardCharsets.UTF_8)) {
                GSON.toJson(state, w);
            }
        } catch (Exception ex) {
            System.err.println("[BaritoneAI] Error guardando clanky_rl.json: " + ex.getMessage());
        }
    }

    public synchronized void setTarget(int x, int z) {
        state.targetX = x;
        state.targetZ = z;
        state.bestDist = Double.MAX_VALUE;
        state.lastDist = -1.0;
        save();
    }

    public synchronized int getTargetX() { return state.targetX; }
    public synchronized int getTargetZ() { return state.targetZ; }

    public synchronized void recordOutcome(int px, int pz, String nextStrategy, boolean died) {
        double dist = Math.hypot(px - state.targetX, pz - state.targetZ);
        if (state.lastDist >= 0.0 && !state.lastStrategy.isEmpty()) {
            double delta = state.lastDist - dist; // positivo = se acerco
            double reward = computeReward(state.lastStrategy, delta, dist, died);
            state.lastReward = reward;
            state.totalSteps++;
            StratStats s = state.stats.computeIfAbsent(state.lastStrategy, k -> new StratStats());
            s.count++;
            s.totalReward += reward;
            s.avgReward = s.totalReward / s.count;
            DecisionLogger.log("RL", String.format(Locale.US,
                    "strat=%s reward=%.2f avg=%.2f dist=%.0fm best=%.0fm (target=%d,%d)",
                    state.lastStrategy, reward, s.avgReward, dist,
                    Math.min(state.bestDist, dist), state.targetX, state.targetZ));
        }
        if (dist < state.bestDist) state.bestDist = dist;
        state.lastDist = dist;
        state.lastStrategy = (nextStrategy == null || nextStrategy.isBlank()) ? "idle" : nextStrategy;
        save();
    }

    /** Estrategias que no son para avanzar: no se castigan por quedarse quieto. */
    static boolean isRestStrategy(String strategy) {
        return "sleep".equals(strategy);
    }

    static double computeReward(String strategy, double delta, double dist, boolean died) {
        if (died) return -15.0;
        double reward = delta * 0.2;
        if (delta >= 3.0) reward += 1.0;
        if (dist <= 16.0) reward += 100.0;
        // penaliza quedarse quieto, salvo al dormir (antes dormir promediaba -3.2 y el LLM lo evitaba)
        if (Math.abs(delta) < 1.5 && !isRestStrategy(strategy)) reward -= 0.8;
        return reward;
    }

    public static String classifyStrategy(String baritoneCmd, String actionCmd) {
        String b = (baritoneCmd == null) ? "" : baritoneCmd.trim().toLowerCase(Locale.ROOT);
        String a = (actionCmd == null) ? "" : actionCmd.trim().toLowerCase(Locale.ROOT);
        if (a.startsWith("recover_grave")) return "recover_grave";
        if (a.startsWith("sleep")) return "sleep";
        if (a.startsWith("hunt")) return "hunt_food";
        if (a.startsWith("store_chest")) return "store_chest";
        if (a.startsWith("interact") || a.startsWith("inspect")) return "mod_interact";
        if (b.startsWith("goto")) return "goto_move";
        if (b.startsWith("mine")) return "mine";
        if (b.startsWith("explore")) return "explore";
        if (b.startsWith("farm")) return "farm";
        if (b.startsWith("surface")) return "surface";
        return "idle";
    }

    public synchronized String formatForPrompt(int px, int pz, boolean nightCanSleep) {
        double dist = Math.hypot(px - state.targetX, pz - state.targetZ);
        double dx = state.targetX - px;
        double dz = state.targetZ - pz;
        double step = Math.min(200.0, dist);
        int wx = (dist > 1.0) ? px + (int) Math.round((dx / dist) * step) : state.targetX;
        int wz = (dist > 1.0) ? pz + (int) Math.round((dz / dist) * step) : state.targetZ;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US,
                "- OBJETIVO FINAL RL: (X=%d, Z=%d) | dist=%dm | mejor=%dm | ultimo_reward=%.1f (%s)\n"
                        + (nightCanSleep
                                ? "- SIGUIENTE WAYPOINT (para cuando amanezca; de noche primero dormir o refugiarse): goto %d %d\n"
                                : "- SIGUIENTE WAYPOINT RECOMENDADO (usa exactamente este comando para avanzar): goto %d %d\n"),
                state.targetX, state.targetZ, Math.round(dist),
                state.bestDist == Double.MAX_VALUE ? Math.round(dist) : Math.round(state.bestDist),
                state.lastReward, state.lastStrategy.isEmpty() ? "ninguna" : state.lastStrategy,
                wx, wz));
        if (!state.stats.isEmpty()) {
            List<Map.Entry<String, StratStats>> ranked = new ArrayList<>(state.stats.entrySet());
            ranked.sort((x, y) -> Double.compare(y.getValue().avgReward, x.getValue().avgReward));
            sb.append("  Estrategias RL (mejor -> peor): ");
            int shown = 0;
            for (Map.Entry<String, StratStats> e : ranked) {
                if (isRestStrategy(e.getKey())) continue; // dormir no compite con las estrategias de avance
                if (shown > 0) sb.append(", ");
                sb.append(String.format(Locale.US, "%s=%.1f(n=%d)", e.getKey(), e.getValue().avgReward, e.getValue().count));
                if (++shown >= 5) break;
            }
            sb.append("\n");
        }
        return sb.toString();
    }
}
