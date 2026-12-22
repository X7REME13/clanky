package com.localai.baritoneai.game;

import com.localai.baritoneai.core.Pos;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/** Mira si en linea recta hacia el destino hay un cuerpo de agua que valga la pena cruzar en barco. */
public final class WaterScout {
    /** Hasta donde puede empezar el agua. */
    static final int START_WITHIN = 14;
    static final int MIN_WIDTH = 30;
    private static final int LOOK = START_WITHIN + MIN_WIDTH + 4;

    private WaterScout() {}

    public static Pos find(ClientPlayerEntity p, ClientWorld w, double goalX, double goalZ) {
        double dx = goalX - p.getX();
        double dz = goalZ - p.getZ();
        double len = Math.hypot(dx, dz);
        if (len < LOOK) return null;
        boolean[] water = new boolean[LOOK + 1];
        BlockPos[] cells = new BlockPos[LOOK + 1];
        for (int d = 1; d <= LOOK; d++) {
            int x = (int) Math.floor(p.getX() + dx / len * d);
            int z = (int) Math.floor(p.getZ() + dz / len * d);
            if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) break;
            BlockPos top = new BlockPos(x, w.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) - 1, z);
            cells[d] = top;
            water[d] = w.getFluidState(top).isIn(FluidTags.WATER) && Math.abs(top.getY() - p.getY()) <= 8;
        }
        int at = firstCrossing(water);
        return at < 0 ? null : new Pos(cells[at].getX(), cells[at].getY(), cells[at].getZ());
    }

    /** Indice de la primera celda de un tramo de agua ancho que empieza cerca, o -1. Tolera piedras sueltas. */
    static int firstCrossing(boolean[] water) {
        for (int start = 1; start <= START_WITHIN && start < water.length; start++) {
            if (!water[start]) continue;
            int end = start;
            for (int d = start; d < water.length; d++) {
                if (water[d]) end = d;
                else if (d - end > 2) break;
            }
            if (end - start + 1 >= MIN_WIDTH) return Math.min(start + 1, end);
            start = end;
        }
        return -1;
    }
}
