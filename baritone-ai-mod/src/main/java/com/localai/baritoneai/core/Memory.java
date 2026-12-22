package com.localai.baritoneai.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Lo que el bot recuerda. La parte Persistent se guarda en clanky_state.json. */
public class Memory {
    public static class Danger {
        public int x;
        public int z;
        public int deaths;
        public String cause = "";

        public Danger() {}

        public Danger(int x, int z, String cause) {
            this.x = x;
            this.z = z;
            this.cause = cause;
            this.deaths = 1;
        }

        public int radius() {
            return Math.min(60, 24 + 12 * deaths);
        }
    }

    /** Resultados reales de cada ruta: reemplaza a las recompensas de StrategyRL. */
    public static class RouteStats {
        public int attempts;
        public double meters;
        public int deaths;
    }

    public static class Persistent {
        /** Destino pedido por chat; null = el de la config. */
        public Integer targetX;
        public Integer targetZ;
        public boolean paused;
        /** Ya llego al destino: no vuelve solo, queda a disposicion o de aventura. */
        public boolean arrived;
        public List<Danger> dangers = new ArrayList<>();
        public Map<String, RouteStats> routes = new java.util.LinkedHashMap<>();
        public Integer checkpointX;
        public Integer checkpointZ;
        public Pos grave;
        /** Cofres ya abiertos (o que no se dejaron abrir), para no volver. */
        public List<Pos> chests = new ArrayList<>();
    }

    public record Failure(int count, long lastMs, String reason) {}

    static final int MAX_DANGERS = 12;
    static final int MAX_CHESTS = 300;

    public Persistent saved = new Persistent();
    public int configTargetX = 0;
    public int configTargetZ = 3000;
    public int arrivalRadius = 24;
    /** No viajar con lluvia ni tormenta. */
    public boolean waitOutRain = true;
    /** Modo aventura activo: lo maneja Adventure. */
    public boolean adventure = false;
    /** Pausa pedida por chat: se vence sola. */
    public long pausedUntilMs = 0L;

    public long lifeStartMs = 0L;
    public String route = "";
    public boolean graveTried = false;
    /** Motivo por el que el viaje se quedo sin recursos; se borra cuando un plan del modelo sale bien. */
    public String travelStuck = null;
    private final Map<Order.Type, Failure> failures = new EnumMap<>(Order.Type.class);

    public int targetX() { return saved.targetX != null ? saved.targetX : configTargetX; }
    public int targetZ() { return saved.targetZ != null ? saved.targetZ : configTargetZ; }

    public void startLife(long nowMs) {
        lifeStartMs = nowMs;
        route = "";
        travelStuck = null;
        graveTried = false;
        failures.clear();
    }

    public void fail(Order.Type t, long nowMs, String reason) {
        Failure f = failures.get(t);
        failures.put(t, new Failure(f == null ? 1 : f.count() + 1, nowMs, reason));
    }

    public void succeed(Order.Type t) {
        failures.remove(t);
    }

    public Failure failure(Order.Type t) {
        return failures.get(t);
    }

    /** Fallo hace poco: las reglas no lo repiten (90 s; 5 min desde el tercer fallo). */
    public boolean blocked(Order.Type t, long nowMs) {
        Failure f = failures.get(t);
        return f != null && nowMs - f.lastMs() < (f.count() >= 3 ? 300_000L : 90_000L);
    }

    public int failCount(Order.Type t) {
        Failure f = failures.get(t);
        return f == null ? 0 : f.count();
    }

    public void rememberChest(Pos p) {
        if (saved.chests.contains(p)) return;
        saved.chests.add(p);
        while (saved.chests.size() > MAX_CHESTS) saved.chests.remove(0);
    }

    public void addDanger(int x, int z, String cause) {
        for (Danger d : saved.dangers) {
            if (Math.hypot(d.x - x, d.z - z) < 28) {
                d.x = (d.x + x) / 2;
                d.z = (d.z + z) / 2;
                d.deaths++;
                d.cause = cause;
                return;
            }
        }
        saved.dangers.add(new Danger(x, z, cause));
        while (saved.dangers.size() > MAX_DANGERS) saved.dangers.remove(0);
    }

    public Danger dangerAt(double x, double z) {
        for (Danger d : saved.dangers) {
            if (Math.hypot(d.x - x, d.z - z) <= d.radius()) return d;
        }
        return null;
    }
}
