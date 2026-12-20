package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MemoryStoreRulesTest {

    private static MemoryStore.MemoryEntry entry(int id, String text, int score, long lastUsed) {
        MemoryStore.MemoryEntry e = new MemoryStore.MemoryEntry();
        e.id = id;
        e.text = text;
        e.score = score;
        e.lastUsedMs = lastUsed;
        return e;
    }

    @Test
    void differentLessonsWithSamePrefixAreNotMerged() {
        // Antes compartir los primeros 18 caracteres alcanzaba para sumar el voto a la otra memoria
        assertFalse(MemoryStore.isSameLesson(
                "Evitar zonas con hostiles cercanos si tengo poca vida",
                "Evitar zonas con hostiles de noche sin armadura"));
        assertFalse(MemoryStore.isSameLesson(
                "Cama cercana en (225,21,1130) para respawn",
                "Cama cercana en (900,64,2100) para respawn"), "Coordenadas distintas son datos distintos");
    }

    @Test
    void sameLessonWithMinorDifferencesIsMerged() {
        assertTrue(MemoryStore.isSameLesson("Evitar zonas peligrosas donde morí", "evitar zonas peligrosas donde mori"));
        assertTrue(MemoryStore.isSameLesson("Hay hierro en la cueva del rio.", "hay hierro en la cueva del rio"));
        assertFalse(MemoryStore.isSameLesson("", "algo"));
    }

    @Test
    void scoresAreCapped() {
        assertEquals(MemoryStore.MAX_SCORE, MemoryStore.clampScore(87));
        assertEquals(MemoryStore.MIN_SCORE, MemoryStore.clampScore(-40));
        assertEquals(3, MemoryStore.clampScore(3));
    }

    @Test
    void evictionNeverRemovesTheNewEntry() {
        List<MemoryStore.MemoryEntry> list = new ArrayList<>();
        list.add(entry(1, "vieja fuerte", 5, 100L));
        list.add(entry(2, "vieja debil olvidada", 2, 50L));
        list.add(entry(3, "vieja debil reciente", 2, 900L));
        MemoryStore.MemoryEntry fresh = entry(4, "nueva", 1, 1000L);
        list.add(fresh);

        MemoryStore.evictWeakest(list, fresh);

        assertTrue(list.contains(fresh), "La memoria recien agregada no se borra");
        assertEquals(3, list.size());
        assertTrue(list.stream().noneMatch(e -> e.id == 2), "Se borra la mas debil y usada hace mas tiempo");
    }
}
