package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArcherFleeTest {

    @Test
    void fleesWhenShotWithoutShield() {
        assertTrue(SurvivalReflexes.shouldFleeArcher(true, 10f, true, 20f, false),
                "Le pegaron, sin escudo: huye aunque tenga vida llena");
        assertTrue(SurvivalReflexes.shouldFleeArcher(true, 10f, false, 8f, false),
                "Con poca vida huye aunque no le hayan pegado recien");
        assertFalse(SurvivalReflexes.shouldFleeArcher(true, 10f, false, 20f, false),
                "Vida llena y sin dano reciente: sigue con lo suyo");
    }

    @Test
    void ignoresArchersThatCannotShoot() {
        assertFalse(SurvivalReflexes.shouldFleeArcher(false, 10f, true, 8f, false), "Sin linea de vision no le puede tirar");
        assertFalse(SurvivalReflexes.shouldFleeArcher(true, 16f, true, 8f, false), "Fuera de alcance");
        assertFalse(SurvivalReflexes.shouldFleeArcher(true, 2f, true, 8f, false), "Pegado: lo resuelve el cuerpo a cuerpo");
    }

    @Test
    void shieldHoldsUnlessLowHealth() {
        assertFalse(SurvivalReflexes.shouldFleeArcher(true, 10f, true, 20f, true), "Con escudo y vida aguanta");
        assertTrue(SurvivalReflexes.shouldFleeArcher(true, 10f, true, 6f, true), "Con escudo pero poca vida huye");
    }

    @Test
    void escapePointGoesAwayFromThreat() {
        // Arquero al este (x mayor): huye al oeste.
        int[] p = SurvivalReflexes.escapePoint(100, 50, 100.5, 50.5, 110.5, 50.5, 22);
        assertArrayEquals(new int[] {78, 50}, p);
        // Amenaza encima del jugador: direccion por defecto, sin NaN.
        int[] q = SurvivalReflexes.escapePoint(0, 0, 0.5, 0.5, 0.5, 0.5, 14);
        assertArrayEquals(new int[] {14, 0}, q);
    }
}
