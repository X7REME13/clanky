package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NightRestTest {

    @Test
    void sleepWindowMatchesVanilla() {
        assertFalse(NightRest.canSleepNow(6000, false, false), "Mediodia");
        assertFalse(NightRest.canSleepNow(12541, false, false), "Un tick antes de poder dormir");
        assertTrue(NightRest.canSleepNow(12542, false, false));
        assertTrue(NightRest.canSleepNow(18000, false, false), "Medianoche");
        assertFalse(NightRest.canSleepNow(23460, false, false), "Ya amanecio");
        assertTrue(NightRest.canSleepNow(12010, true, false), "Con lluvia se puede antes");
        assertTrue(NightRest.canSleepNow(6000, false, true), "Con tormenta siempre");
        assertTrue(NightRest.canSleepNow(24000L * 5 + 18000, false, false), "Dias siguientes");
    }

    @Test
    void bedRefusalsAreExplained() {
        assertEquals("hay monstruos cerca de la cama", NightRest.bedRefusalReason("block.minecraft.bed.not_safe"));
        assertEquals("solo se puede dormir de noche o con tormenta", NightRest.bedRefusalReason("block.minecraft.bed.no_sleep"));
        assertNull(NightRest.bedRefusalReason("multiplayer.player.joined"));
        assertNull(NightRest.bedRefusalReason(null));
    }

    @Test
    void promptLinePushesSleepAtNight() {
        String withBed = NightRest.promptLine(true, true, "red_bed", 23, null, false);
        assertTrue(withBed.contains("red_bed a 23m"), withBed);
        assertTrue(withBed.contains("PRIORIDAD"), withBed);
        String noBed = NightRest.promptLine(true, true, null, -1, "hay monstruos cerca de la cama", false);
        assertTrue(noBed.contains("No hay camas"), noBed);
        assertTrue(noBed.contains("monstruos"), noBed);
        assertTrue(NightRest.promptLine(true, false, null, -1, null, true).contains("EXPLOTAN"));
    }

    @Test
    void ownBedInInventoryIsOfferedWhenNoBedNearby() {
        String line = NightRest.promptLine(true, true, null, -1, null, true);
        assertTrue(line.contains("TENES UNA CAMA"), line);
        assertFalse(line.contains("refugiate"), line);
        // Si hay una cama en el mundo cerca, se usa esa
        assertTrue(NightRest.promptLine(true, true, "red_bed", 10, null, true).contains("red_bed a 10m"));
    }

    @Test
    void pickingUpOwnBedIsOffByDefault() {
        assertFalse(new AiConfig().pickUpOwnBed, "Juntarla pierde el respawn: tiene que activarse a mano");
    }

    @Test
    void bedRangeMatchesVanilla() {
        // Caso real del log: cama en (298,76,857) y el bot en (297,72,855) -> 4 bloques abajo, "muy lejos"
        assertFalse(NightRest.bedWithinRange(297.5, 72, 855.5, 298, 76, 857));
        assertTrue(NightRest.bedWithinRange(297.5, 76, 855.5, 298, 76, 857));
        assertTrue(NightRest.bedWithinRange(301.0, 77, 857.5, 298, 76, 857), "3 bloques en X y 1 en Y esta bien");
        assertFalse(NightRest.bedWithinRange(302.0, 76, 857.5, 298, 76, 857), "3,5 bloques en X ya es lejos");
    }

    @Test
    void onlySomeRefusalsKeepTheSpawn() {
        assertTrue(NightRest.refusalStillSetsSpawn("block.minecraft.bed.no_sleep"));
        assertTrue(NightRest.refusalStillSetsSpawn("block.minecraft.bed.not_safe"));
        assertFalse(NightRest.refusalStillSetsSpawn("block.minecraft.bed.too_far_away"));
        assertFalse(NightRest.refusalStillSetsSpawn("block.minecraft.bed.occupied"));
        assertFalse(NightRest.refusalStillSetsSpawn(null));
    }

    @Test
    void rlDoesNotPunishSleeping() {
        assertEquals(0.0, StrategyRL.computeReward("sleep", 0.0, 2000, false), 1e-9);
        assertEquals(-0.8, StrategyRL.computeReward("idle", 0.0, 2000, false), 1e-9);
        assertEquals(-15.0, StrategyRL.computeReward("sleep", 0.0, 2000, true), 1e-9, "Morir sigue castigado");
    }
}
