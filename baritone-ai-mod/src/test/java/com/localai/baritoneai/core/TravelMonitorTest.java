package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import static com.localai.baritoneai.core.TravelMonitor.Verdict.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TravelMonitorTest {
    private final TravelMonitor mon = new TravelMonitor();

    @Test
    void sinDiezMetrosEnUnMinutoEstaTrabado() {
        mon.restart(0, 100);
        assertEquals(FINE, mon.check(59_999, 91, true));
        assertEquals(STUCK, mon.check(60_000, 91, true));
    }

    @Test
    void avanzarReiniciaLaVentana() {
        mon.restart(0, 100);
        assertEquals(FINE, mon.check(50_000, 90, true));
        assertEquals(FINE, mon.check(100_000, 85, true));
        assertEquals(STUCK, mon.check(110_000, 85, true));
    }

    @Test
    void quietoPideLaRutaTresVecesYDespuesSeRinde() {
        mon.restart(0, 100);
        assertEquals(FINE, mon.check(0, 100, false));
        for (int i = 1; i <= 3; i++) assertEquals(RETRY, mon.check(i * 5000L, 100, false));
        assertEquals(STUCK, mon.check(20_000, 100, false));
    }

    @Test
    void laPausaNoCuentaPeroNoPerdonaLoAnterior() {
        mon.restart(0, 100);
        assertEquals(FINE, mon.check(50_000, 95, true));
        mon.skip(30_000);
        assertEquals(FINE, mon.check(89_999, 95, true));
        assertEquals(STUCK, mon.check(90_000, 95, true));
    }
}
