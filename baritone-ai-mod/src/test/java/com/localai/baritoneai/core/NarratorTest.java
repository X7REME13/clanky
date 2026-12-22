package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NarratorTest {
    private final Narrator n = new Narrator(k -> 0);

    @Test
    void cuentaQueHaceYPorQue() {
        n.setNow(1000);
        n.onStart(new Order(Order.Type.CAZAR, 0, 0, "minecraft:sheep"), false, "comida 2/8");
        assertEquals("voy a cazar (sheep): comida 2/8", n.poll(0));
        assertNull(n.poll(0), "se dice una sola vez");
    }

    @Test
    void todasLasOrdenesTienenTexto() {
        for (Order.Type t : Order.Type.values()) {
            assertEquals(Narrator.silent().contains(t), Narrator.doing(Order.of(t)).isEmpty(), t.name());
        }
    }

    @Test
    void respetaLaSeparacionYNoRepiteElTema() {
        n.setNow(1000);
        n.onStart(Order.of(Order.Type.MADERA), false, "");
        assertNotNull(n.poll(20_000));
        n.setNow(10_000);
        n.onStart(Order.of(Order.Type.CRAFTEAR), false, "");
        assertNull(n.poll(20_000), "muy seguido");
        n.setNow(21_500);
        assertNotNull(n.poll(20_000));
        n.setNow(60_000);
        n.onStart(Order.of(Order.Type.MADERA), false, "");
        assertNull(n.poll(20_000), "mismo tema hace un minuto");
        n.setNow(200_000);
        n.onStart(Order.of(Order.Type.MADERA), false, "");
        assertNotNull(n.poll(20_000));
    }

    @Test
    void elPeligroLeGanaALoRutinarioYLoViejoSeDescarta() {
        n.setNow(1000);
        n.onReaction(new Reaction(Reaction.Kind.FLEE, null, 0, 0, "creeper a 5m"));
        n.onStart(Order.of(Order.Type.MADERA), false, "");
        assertTrue(n.poll(0).contains("creeper"));
        n.onStart(Order.of(Order.Type.PIEDRA), false, "");
        n.setNow(1000 + Narrator.STALE_MS + 1);
        assertNull(n.poll(0));
    }

    @Test
    void lasFallasDelViajeNoPublicanCoordenadas() {
        n.setNow(1000);
        n.onFinish(Order.travel(0, 3000, ""), SkillResult.failed("trabado en 100,70,900"));
        assertFalse(n.poll(0).contains("900"));
    }
}
