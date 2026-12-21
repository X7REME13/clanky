package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShieldReflexTest {

    @Test
    void shieldOnlyWithArcherShieldAndNotEating() {
        assertTrue(SurvivalReflexes.shouldHoldShield(true, true, false));
        assertFalse(SurvivalReflexes.shouldHoldShield(false, true, false), "Sin arquero se baja el escudo");
        assertFalse(SurvivalReflexes.shouldHoldShield(true, false, false), "Sin escudo no hay nada que levantar");
        assertFalse(SurvivalReflexes.shouldHoldShield(true, true, true), "Comiendo no se levanta el escudo");
    }
}
