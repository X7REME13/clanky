package com.localai.baritoneai.game.skills;

/** Timon del barco: que teclas apretar y cuando dar por terminado el cruce. Sin Minecraft, para poder probarlo. */
public final class BoatPilot {
    /** Menos de esto en STALL_MS = choco con algo. */
    static final double STALL_METERS = 2.0;
    static final long STALL_MS = 3000L;
    static final long VEER_MS = 5000L;
    static final int MAX_VEERS = 3;
    /** Con este avance, chocar significa que llego a la otra orilla. */
    public static final double CROSSED_METERS = 20.0;

    public record Keys(boolean forward, boolean left, boolean right) {}

    private long markMs = -1;
    private double markX;
    private double markZ;
    private long veerUntilMs;
    private int veers;

    public void restart() {
        markMs = -1;
        veers = 0;
        veerUntilMs = 0;
    }

    /** yaw de Minecraft (0 = +Z, 90 = -X) para ir hacia (dx,dz). */
    static double yawTo(double dx, double dz) {
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    static double wrap(double deg) {
        double d = deg % 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    /** Desvio en curso para esquivar algo, en grados. */
    private double veer(long nowMs) {
        if (nowMs >= veerUntilMs) return 0;
        return veers % 2 == 1 ? 75 : -75;
    }

    public Keys steer(long nowMs, double yaw, double dx, double dz) {
        double diff = wrap(yawTo(dx, dz) + veer(nowMs) - yaw);
        return new Keys(Math.abs(diff) < 60, diff < -6, diff > 6);
    }

    /** true = no avanza mas: bajarse. progress: metros ganados hacia el destino desde que subio. */
    public boolean finished(long nowMs, double x, double z, double progress) {
        if (markMs < 0 || Math.hypot(x - markX, z - markZ) > STALL_METERS) {
            markMs = nowMs;
            markX = x;
            markZ = z;
            return false;
        }
        if (nowMs - markMs < STALL_MS) return false;
        if (progress >= CROSSED_METERS || veers >= MAX_VEERS) return true;
        veers++;
        veerUntilMs = nowMs + VEER_MS;
        markMs = nowMs;
        return false;
    }
}
