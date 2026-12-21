package com.localai.baritoneai.core;

import java.util.ArrayList;
import java.util.List;

/** Puntos intermedios: rutas alternativas y rodeo de zonas de muerte. */
public final class RoutePlanner {
    public static final String DIRECT = "directo";
    public static final String LEFT = "desvio izquierda";
    public static final String RIGHT = "desvio derecha";
    static final double SIDE_OFFSET = 250;
    private static final double MARGIN = 12;

    private RoutePlanner() {}

    /** Punto al costado del rumbo actual. side: +1 derecha, -1 izquierda. */
    public static int[] lateral(double x, double z, double gx, double gz, double forward, double side) {
        double l = Math.hypot(gx - x, gz - z);
        if (l < 1) return new int[]{(int) Math.round(x + side), (int) Math.round(z)};
        double dx = (gx - x) / l;
        double dz = (gz - z) / l;
        return new int[]{
                (int) Math.round(x + dx * forward - dz * side),
                (int) Math.round(z + dz * forward + dx * side)};
    }

    public static List<int[]> waypoints(double x, double z, int gx, int gz, String route) {
        List<int[]> out = new ArrayList<>();
        double d = Math.hypot(gx - x, gz - z);
        if (d > 400 && (LEFT.equals(route) || RIGHT.equals(route))) {
            double off = Math.min(SIDE_OFFSET, d / 4);
            out.add(lateral(x, z, gx, gz, d / 3, RIGHT.equals(route) ? off : -off));
        }
        out.add(new int[]{gx, gz});
        return out;
    }

    /**
     * Si la recta hasta (tx,tz) cruza una zona de muerte, devuelve un punto para rodearla; si no, null.
     * Ignora las zonas donde ya esta parado o donde queda el destino: ahi no hay rodeo posible.
     */
    public static int[] avoid(double x, double z, int tx, int tz, List<Memory.Danger> dangers) {
        double l = Math.hypot(tx - x, tz - z);
        if (l < 1) return null;
        double dx = (tx - x) / l;
        double dz = (tz - z) / l;
        Memory.Danger first = null;
        double firstAlong = Double.MAX_VALUE;
        for (Memory.Danger d : dangers) {
            double r = d.radius();
            if (Math.hypot(d.x - x, d.z - z) <= r + MARGIN || Math.hypot(d.x - tx, d.z - tz) <= r) continue;
            double along = (d.x - x) * dx + (d.z - z) * dz;
            if (along <= 0 || along >= l) continue;
            double across = Math.abs((d.x - x) * -dz + (d.z - z) * dx);
            if (across < r && along < firstAlong) {
                first = d;
                firstAlong = along;
            }
        }
        if (first == null) return null;
        double signed = (first.x - x) * -dz + (first.z - z) * dx; // de que lado del rumbo esta el centro
        double side = (signed >= 0 ? -1 : 1) * (first.radius() + MARGIN);
        return new int[]{
                (int) Math.round(first.x - dz * side),
                (int) Math.round(first.z + dx * side)};
    }
}
