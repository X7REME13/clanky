package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RandomPhraseTest {
    @Test
    void sorteaUnaVezCadaVeinteTicks() {
        int[] draws = {0};
        RandomPhrase p = new RandomPhrase(() -> { draws[0]++; return 0.0; });
        int said = 0;
        for (int i = 0; i < 200; i++) if (p.tick()) said++;
        assertEquals(10, draws[0]);
        assertEquals(10, said);
    }

    @Test
    void laChanceEsUnaEnCienMil() {
        assertEquals(1.0 / 100_000, RandomPhrase.CHANCE, 1e-12);
        assertEquals("SKIBIDI TOILET SIX SEVEN", RandomPhrase.TEXT);
        Random r = new Random(7);
        RandomPhrase p = new RandomPhrase(r::nextDouble);
        int said = 0;
        for (int i = 0; i < 20 * 5_000_000; i++) if (p.tick()) said++;
        assertTrue(said > 25 && said < 80, "esperado cerca de 50: " + said);
    }
}
