package com.localai.baritoneai.game.skills;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoatPilotTest {
    private final BoatPilot p = new BoatPilot();

    @Test
    void apuntaAlDestino() {
        assertEquals(new BoatPilot.Keys(true, false, false), p.steer(0, 0, 0, 100)); // +Z es yaw 0
        assertEquals(new BoatPilot.Keys(true, false, true), p.steer(0, -30, 0, 100));
        assertEquals(new BoatPilot.Keys(true, true, false), p.steer(0, 30, 0, 100));
        assertFalse(p.steer(0, 180, 0, 100).forward(), "de espaldas primero gira");
        assertEquals(new BoatPilot.Keys(true, false, false), p.steer(0, 90, -100, 0));
        assertEquals(new BoatPilot.Keys(true, false, false), p.steer(0, 720, 0, 100));
    }

    @Test
    void navegaHastaLaOtraOrilla() {
        double x = 0, z = 0, yaw = 170;
        long t = 0;
        while (z < 200 && t < 120_000) {
            BoatPilot.Keys k = p.steer(t, yaw, 40 - x, 1000 - z);
            yaw += (k.right() ? 5 : 0) - (k.left() ? 5 : 0);
            if (k.forward()) {
                x -= Math.sin(Math.toRadians(yaw)) * 0.4;
                z += Math.cos(Math.toRadians(yaw)) * 0.4;
            }
            assertFalse(p.finished(t, x, z, z));
            t += 50;
        }
        assertTrue(z >= 200, "z=" + z);
        long shore = t;
        while (!p.finished(t, x, z, z)) t += 50;
        assertTrue(t - shore <= BoatPilot.STALL_MS + 100, "al tocar tierra se baja enseguida");
    }

    @Test
    void siChocaAlSalirPruebaEsquivarAntesDeRendirse() {
        long t = 0;
        while (!p.finished(t, 0, 0, 0)) t += 50;
        assertTrue(t >= 3 * BoatPilot.STALL_MS && t < 20_000, "t=" + t);
    }
}
