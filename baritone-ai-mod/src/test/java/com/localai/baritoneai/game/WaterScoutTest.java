package com.localai.baritoneai.game;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WaterScoutTest {
    private static boolean[] map(int from, int to) {
        boolean[] w = new boolean[49];
        for (int i = from; i <= to; i++) w[i] = true;
        return w;
    }

    @Test
    void soloCuentaAguaAnchaYCercana() {
        assertEquals(7, WaterScout.firstCrossing(map(6, 48)));
        assertEquals(-1, WaterScout.firstCrossing(map(6, 25)), "un rio se cruza nadando");
        assertEquals(-1, WaterScout.firstCrossing(map(18, 48)), "todavia queda lejos");
        assertEquals(-1, WaterScout.firstCrossing(new boolean[49]));
    }

    @Test
    void unaPiedraSueltaNoLoCorta() {
        boolean[] w = map(3, 48);
        w[20] = false;
        assertEquals(4, WaterScout.firstCrossing(w));
    }
}
