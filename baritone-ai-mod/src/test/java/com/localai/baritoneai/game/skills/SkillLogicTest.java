package com.localai.baritoneai.game.skills;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SkillLogicTest {
    @Test
    void plazoDeCazaCreceConLaDistancia() {
        assertEquals(20_000L, SkillLogic.huntDeadlineMs(0));
        assertEquals(44_000L, SkillLogic.huntDeadlineMs(48));
    }

    @Test
    void metasYNombres() {
        assertEquals(5, SkillLogic.woodUnits(3, 11));
        assertEquals("coarse_dirt", SkillLogic.blockQuery("Coarse Dirt"));
        assertEquals("mod:tin_ore", SkillLogic.blockQuery("Mena de estano [mod:tin_ore] (3m)"));
        assertEquals(3, SkillLogic.gained(Map.of("pan", 5, "piedra", 2), Map.of("pan", 1, "piedra", 5)));
    }

    @Test
    void horaSeguraYResultadoDeCama() {
        assertTrue(SkillLogic.isSafeDaytime(23_500));
        assertTrue(SkillLogic.isSafeDaytime(24_000));
        assertFalse(SkillLogic.isSafeDaytime(11_500));
        assertFalse(SkillLogic.isSafeDaytime(23_499));
        assertEquals(SkillLogic.BedOutcome.SLEPT, SkillLogic.bedOutcome("Dormi en red_bed."));
        assertEquals(SkillLogic.BedOutcome.OTHERS_AWAKE, SkillLogic.bedOutcome("Descanse en red_bed."));
        assertEquals(SkillLogic.BedOutcome.TOUCHED, SkillLogic.bedOutcome("Toque la cama red_bed."));
    }

    /** Terreno plano: todo solido por debajo de y=64 salvo los huecos indicados. */
    private static SkillLogic.Cells flat(Set<String> holes) {
        return new SkillLogic.Cells() {
            private boolean solid(int x, int y, int z) {
                return y < 64 && !holes.contains(x + "," + y + "," + z);
            }

            public boolean free(int x, int y, int z) { return !solid(x, y, z); }
            public boolean dry(int x, int y, int z) { return true; }
            public boolean falls(int x, int y, int z) { return false; }
            public boolean wall(int x, int y, int z) { return solid(x, y, z); }
            public boolean diggable(int x, int y, int z) { return solid(x, y, z); }
        };
    }

    @Test
    void columnaDeRefugioNoSeAbreACuevas() {
        assertTrue(SkillLogic.shelterColumnOk(flat(new HashSet<>()), 0, 64, 0));
        assertFalse(SkillLogic.shelterColumnOk(flat(Set.of("1,62,0")), 0, 64, 0)); // cueva al costado
        assertFalse(SkillLogic.shelterColumnOk(flat(Set.of("0,60,0")), 0, 64, 0)); // sin piso
        assertTrue(SkillLogic.shelterColumnOk(flat(Set.of("1,60,0")), 0, 64, 0));
    }

    @Test
    void tiempoActivoNoCuentaLasInterrupciones() {
        SkillLogic.ActiveTimer t = new SkillLogic.ActiveTimer();
        t.tick(0);
        assertEquals(50, t.tick(50));
        assertEquals(1050, t.tick(30_000));
    }
}
