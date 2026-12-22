package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import static com.localai.baritoneai.core.RequestDesk.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class RequestDeskTest {
    private final RequestDesk<String> d = new RequestDesk<>();

    @Test
    void deAUnoYEnOrden() {
        assertEquals(START, d.submit("Ana", "tala"));
        assertEquals(QUEUED, d.submit("Beto", "veni"));
        assertEquals(QUEUED, d.submit("Caro", "caza"));
        assertEquals("Ana", d.active().player(), "el primero no se interrumpe");
        assertEquals("Beto", d.finish().player());
        assertEquals("Caro", d.finish().player());
        assertNull(d.finish());
        assertEquals(START, d.submit("Beto", "x"));
    }

    @Test
    void cadaUnoPuedeCambiarLoSuyoSinPerderElLugar() {
        d.submit("Ana", "tala");
        d.submit("Beto", "veni");
        d.submit("Caro", "caza");
        assertEquals(UPDATED, d.submit("beto", "cocina"));
        assertEquals(START, d.submit("ANA", "para"), "quien pidio puede cambiar de idea ya");
        assertEquals("cocina", d.finish().job());
    }

    @Test
    void laFilaTieneLimite() {
        d.submit("Ana", "tala");
        for (int i = 0; i < RequestDesk.MAX_WAITING; i++) assertEquals(QUEUED, d.submit("j" + i, "x"));
        assertEquals(FULL, d.submit("tarde", "x"));
    }
}
