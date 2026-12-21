package com.localai.baritoneai.core;

/** Mide si el viaje avanza: en cada ventana de 60 s se tiene que acercar al menos 10 m al punto actual. */
public class TravelMonitor {
    static final long WINDOW_MS = 60_000L;
    static final double MIN_PROGRESS = 10.0;
    /** Baritone quieto (sin ruta) tanto tiempo = hay que volver a pedirla. */
    static final long IDLE_MS = 5_000L;
    static final int MAX_IDLE_RETRIES = 3;

    private long windowStart;
    private double windowDist;
    private long idleSince = -1;
    private int idleRetries;

    public enum Verdict { FINE, RETRY, STUCK }

    public void restart(long nowMs, double dist) {
        windowStart = nowMs;
        windowDist = dist;
        idleSince = -1;
        idleRetries = 0;
    }

    /** Hubo una interrupcion: ese tiempo no cuenta, pero tampoco se perdona lo que ya llevaba sin avanzar. */
    public void skip(long pausedMs) {
        windowStart += Math.max(0, pausedMs);
        idleSince = -1;
    }

    public Verdict check(long nowMs, double dist, boolean pathing) {
        if (windowDist - dist >= MIN_PROGRESS) {
            restart(nowMs, dist);
            return Verdict.FINE;
        }
        if (nowMs - windowStart >= WINDOW_MS) return Verdict.STUCK;
        if (pathing) {
            idleSince = -1;
            return Verdict.FINE;
        }
        if (idleSince < 0) idleSince = nowMs;
        if (nowMs - idleSince < IDLE_MS) return Verdict.FINE;
        idleSince = nowMs;
        return ++idleRetries > MAX_IDLE_RETRIES ? Verdict.STUCK : Verdict.RETRY;
    }
}
