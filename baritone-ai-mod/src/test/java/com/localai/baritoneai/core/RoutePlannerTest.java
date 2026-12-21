package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoutePlannerTest {
    @Test
    void lateralPositivoEsLaDerecha() {
        // Mirando hacia +z (sur), la derecha es -x
        assertArrayEquals(new int[]{-40, 10}, RoutePlanner.lateral(0, 0, 0, 100, 10, 40));
    }

    @Test
    void rutaLateralLargaAgregaUnPuntoIntermedio() {
        List<int[]> w = RoutePlanner.waypoints(0, 0, 0, 3000, RoutePlanner.RIGHT);
        assertEquals(2, w.size());
        assertArrayEquals(new int[]{-250, 1000}, w.get(0));
        assertEquals(1, RoutePlanner.waypoints(0, 0, 0, 3000, RoutePlanner.DIRECT).size());
        assertEquals(1, RoutePlanner.waypoints(0, 0, 0, 300, RoutePlanner.LEFT).size());
    }

    @Test
    void rodeaLaZonaDeMuerteDelCamino() {
        int[] p = RoutePlanner.avoid(0, 0, 0, 3000, List.of(new Memory.Danger(5, 500, "x")));
        assertNotNull(p);
        assertEquals(500, p[1]);
        assertTrue(p[0] < 5 - 36, "rodea por el lado contrario al centro: " + p[0]);
    }

    @Test
    void noRodeaSiYaEstaAdentroOElDestinoEstaAdentro() {
        assertNull(RoutePlanner.avoid(0, 490, 0, 3000, List.of(new Memory.Danger(0, 500, "x"))));
        assertNull(RoutePlanner.avoid(0, 0, 0, 500, List.of(new Memory.Danger(0, 500, "x"))));
    }
}
