package com.localai.baritoneai.game.skills;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TunnelPlanTest {
    /** Todo piedra salvo los huecos (cueva o liquido). */
    private static SkillLogic.Cells rock(String... holes) {
        Set<String> h = Set.of(holes);
        return new SkillLogic.Cells() {
            public boolean free(int x, int y, int z) { return h.contains(x + "," + y + "," + z); }
            public boolean dry(int x, int y, int z) { return true; }
            public boolean falls(int x, int y, int z) { return false; }
            public boolean wall(int x, int y, int z) { return !free(x, y, z); }
            public boolean diggable(int x, int y, int z) { return !free(x, y, z); }
        };
    }

    @Test
    void avanzaHaciaElDestino() {
        assertArrayEquals(new int[]{0, 1}, TunnelPlan.next(rock("0,60,0", "0,61,0"), 0, 60, 0, 50, 2000, 0, 0));
        assertArrayEquals(new int[]{-1, 0}, TunnelPlan.next(rock(), 0, 60, 0, -900, 20, 0, 0));
    }

    @Test
    void rodeaUnaCuevaSinAbrirla() {
        assertArrayEquals(new int[]{1, 0}, TunnelPlan.next(rock("0,60,2"), 0, 60, 0, 50, 2000, 0, 1));
        assertArrayEquals(new int[]{1, 0}, TunnelPlan.next(rock("0,62,1"), 0, 60, 0, 50, 2000, 0, 1), "techo abierto");
        assertArrayEquals(new int[]{1, 0}, TunnelPlan.next(rock("0,59,1"), 0, 60, 0, 50, 2000, 0, 1), "sin piso");
    }

    @Test
    void siNoHayLadoSeguroOVuelveAtrasPara() {
        assertNull(TunnelPlan.next(rock("0,60,2", "2,60,0"), 0, 60, 0, 50, 2000, 0, 1));
        assertNull(TunnelPlan.next(rock("0,60,2"), 0, 60, 0, 50, 2000, -1, 0), "no vuelve por donde vino");
    }

    @Test
    void soloPicaVetasConFondoSolido() {
        assertTrue(TunnelPlan.oreSafe(rock(), 1, 60, 0, 1, 0));
        assertFalse(TunnelPlan.oreSafe(rock("2,60,0"), 1, 60, 0, 1, 0));
    }
}
