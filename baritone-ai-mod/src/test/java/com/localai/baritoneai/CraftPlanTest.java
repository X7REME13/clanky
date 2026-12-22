package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CraftPlanTest {
    private static CraftPlan.Inv inv(int pick, int logs, int planks, int sticks, int iron, int wool, boolean table) {
        return new CraftPlan.Inv(pick, pick, pick, logs, planks, sticks, 0, iron, wool,
                false, false, false, false, false, false, false, table, 10);
    }

    @Test
    void sinMaterialesNoHayNadaPendiente() {
        assertNull(CraftPlan.next(inv(-1, 0, 0, 0, 0, 0, false), false));
        // Alcanza para el pico y los palos, pero no para la mesa
        assertNull(CraftPlan.next(inv(-1, 0, 5, 0, 0, 0, false), false));
    }

    @Test
    void picoDeMaderaPasoAPaso() {
        assertEquals(new CraftPlan.Step(CraftPlan.Kind.PLANKS, "wooden_pickaxe", 3),
                CraftPlan.next(inv(-1, 3, 0, 0, 0, 0, false), false));
        assertEquals(CraftPlan.Kind.STICKS, CraftPlan.next(inv(-1, 0, 9, 0, 0, 0, false), false).kind());
        assertEquals(CraftPlan.Kind.TABLE, CraftPlan.next(inv(-1, 0, 7, 4, 0, 0, false), false).kind());
        assertEquals(CraftPlan.Kind.TARGET, CraftPlan.next(inv(-1, 0, 3, 4, 0, 0, true), false).kind());
    }

    @Test
    void noGastaEnPalosLosTablonesDelEscudo() {
        assertEquals(new CraftPlan.Step(CraftPlan.Kind.TARGET, "shield", 0),
                CraftPlan.next(inv(4, 0, 6, 0, 1, 0, true), false));
    }

    @Test
    void camaYHorno() {
        assertEquals("bed", CraftPlan.next(inv(4, 0, 3, 0, 0, 3, true), false).target());
        CraftPlan.Inv stone = new CraftPlan.Inv(1, 1, 1, 0, 0, 0, 11, 0, 0,
                false, false, false, false, false, false, false, true, 10);
        assertNull(CraftPlan.next(stone, false));
        assertEquals("furnace", CraftPlan.next(stone, true).target());
    }

    @Test
    void barcoYHornoAPedido() {
        assertEquals(new CraftPlan.Step(CraftPlan.Kind.TARGET, "boat", 0), CraftPlan.boat(inv(0, 0, 5, 0, 0, 0, true)));
        assertEquals(CraftPlan.Kind.TABLE, CraftPlan.boat(inv(0, 0, 9, 0, 0, 0, false)).kind());
        assertEquals(new CraftPlan.Step(CraftPlan.Kind.PLANKS, "boat", 2), CraftPlan.boat(inv(0, 3, 0, 0, 0, 0, true)));
        assertNull(CraftPlan.boat(inv(0, 1, 0, 0, 0, 0, true)));
        assertNull(CraftPlan.furnace(inv(1, 5, 0, 0, 0, 0, true)), "sin piedra no hay horno");
    }
}
