package com.localai.baritoneai.game.skills;

/** Elige hacia donde seguir el tunel nocturno sin abrirse a cuevas, agua, lava ni grava. */
public final class TunnelPlan {
    private TunnelPlan() {}

    /**
     * @param x,y,z  celda actual (pies)
     * @param dx,dz  metros que faltan hasta el destino en cada eje
     * @param lastX,lastZ ultima direccion (0,0 si todavia no se movio): nunca se vuelve por donde vino
     * @return {dirX, dirZ} o null si no hay ningun lado seguro
     */
    public static int[] next(SkillLogic.Cells c, int x, int y, int z, double dx, double dz, int lastX, int lastZ) {
        int sx = dx >= 0 ? 1 : -1;
        int sz = dz >= 0 ? 1 : -1;
        // Primero los dos lados que acercan; los que alejan no valen el pico
        int[][] order = Math.abs(dx) > Math.abs(dz)
                ? new int[][]{{sx, 0}, {0, sz}} : new int[][]{{0, sz}, {sx, 0}};
        for (int[] d : order) {
            if (d[0] == -lastX && d[1] == -lastZ && (lastX != 0 || lastZ != 0)) continue;
            if (safe(c, x + d[0], y, z + d[1], d[0], d[1])) return d;
        }
        return null;
    }

    /** La celda (2 de alto) se puede cavar y todo lo que la rodea, menos por donde se entra, es solido. */
    static boolean safe(SkillLogic.Cells c, int x, int y, int z, int dirX, int dirZ) {
        if (!c.diggable(x, y, z) || !c.diggable(x, y + 1, z)) return false;
        if (!c.wall(x, y - 1, z) || !c.wall(x, y + 2, z)) return false;
        for (int h = 0; h <= 1; h++) {
            if (!c.wall(x + dirX, y + h, z + dirZ)) return false;
            if (!c.wall(x + dirZ, y + h, z + dirX) || !c.wall(x - dirZ, y + h, z - dirX)) return false;
        }
        return true;
    }

    /** Una veta pegada al tunel se puede picar si lo que tiene detras es solido. */
    static boolean oreSafe(SkillLogic.Cells c, int x, int y, int z, int dirX, int dirZ) {
        return c.diggable(x, y, z) && c.wall(x + dirX, y, z + dirZ) && c.wall(x, y + 1, z) && c.wall(x, y - 1, z)
                && c.wall(x + dirZ, y, z + dirX) && c.wall(x - dirZ, y, z - dirX);
    }
}
