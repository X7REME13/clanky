package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StoryTest {
    private final Story s = new Story(new Story.Data());

    @Test
    void elRelatoNoPisaElHecho() {
        s.closeChapter("dia 1", "el lago", "no pude llegar");
        assertTrue(s.untoldFact().contains("no pude llegar"));
        s.tell("casi me ahogo buscando el lago");
        Story.Entry e = s.data().memories.get(0);
        assertTrue(e.fact.contains("no pude llegar"));
        assertEquals("casi me ahogo buscando el lago", e.tale);
        assertEquals("", s.untoldFact(), "se cuenta una sola vez");
        s.tell("otra version");
        assertEquals("casi me ahogo buscando el lago", e.tale);
    }

    @Test
    void elLoreNoSeRepiteYLoFundacionalNoSeOlvida() {
        assertTrue(s.addLore("Mi abuelo era un golem oxidado del desierto"));
        assertFalse(s.addLore("mi abuelo era un golem oxidado del desierto."));
        assertFalse(s.addLore("  "));
        for (int i = 0; i < 100; i++) s.addLore("palabra" + i + " distinta" + i + " leyenda" + i);
        assertEquals(Story.MAX_LORE, s.data().lore.size());
        assertTrue(s.data().lore.get(0).contains("golem"));
        assertTrue(s.data().lore.get(Story.MAX_LORE - 1).contains("palabra99"));
    }

    @Test
    void recuerdaLoQueVieneAlCaso() {
        s.remember("dia 1", "me mori en el pantano por un creeper");
        for (int i = 0; i < 20; i++) s.remember("dia 2", "camine un rato " + i);
        assertTrue(s.digest("¿te acordás del PANTANO?", 4, 4).contains("creeper"));
        assertFalse(s.digest("", 4, 4).contains("creeper"));
        s.asked("Ana");
        s.asked("Ana");
        assertTrue(s.digest("", 1, 1).contains("Ana (2 pedidos)"));
    }

    @Test
    void cadaBiomaSeDescubreUnaVez() {
        assertTrue(s.discover("dia 1", "dark_forest"));
        assertFalse(s.discover("dia 1", "dark_forest"));
        assertEquals(1, s.data().memories.size());
    }
}
