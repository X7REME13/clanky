package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlanValidatorTest {
    private final Memory m = new Memory();
    private final WorldState s = new WorldState();

    private String reject(Order... o) {
        return PlanValidator.reject(List.of(o), s, m, List.of());
    }

    @Test
    void vacioOLargoSeRechaza() {
        assertNotNull(PlanValidator.reject(List.of(), s, m, List.of()));
        Order w = Order.waitSeconds(5);
        assertNotNull(reject(w, w, w, w));
        assertNull(reject(w, w, w));
    }

    @Test
    void loImposibleSeRechazaConMotivo() {
        assertTrue(reject(Order.of(Order.Type.CAZAR)).contains("animales"));
        assertTrue(reject(Order.of(Order.Type.DORMIR)).contains("cama"));
        assertNotNull(reject(Order.of(Order.Type.TUMBA)));
        assertNotNull(reject(Order.of(Order.Type.MADERA)));
        assertNotNull(reject(Order.travel(0, 9000, "")));
        assertNotNull(reject(Order.travel(1, 1, "")));
        assertNotNull(reject(Order.waitSeconds(301)));
    }

    @Test
    void noAceptaEsperarConEnemigosEncima() {
        s.threats = List.of(new Threat(1, "zombie", Threat.Kind.MELEE, 0, 70, 3, 3, true));
        assertNotNull(reject(Order.waitSeconds(10)));
    }

    @Test
    void zonaMortalRechazadaSalvoQueSeaElDestino() {
        m.addDanger(100, 100, "lava");
        m.addDanger(100, 100, "lava");
        assertTrue(reject(Order.travel(100, 100, "")).contains("mori 2 veces"));
        m.addDanger(0, 3000, "x");
        m.addDanger(0, 3000, "x");
        assertNull(reject(Order.travel(0, 3000, "")));
    }

    @Test
    void cercaDelCampamentoNoSeMina() {
        Order mine = new Order(Order.Type.MINAR, 0, 0, "minecraft:coal_ore");
        assertNull(reject(mine));
        s.z = 2980;
        assertNotNull(reject(mine));
    }

    @Test
    void cercaDelCampamentoNoSeRompeNiSeCava() {
        s.nearLog = "oak_log";
        for (Order.Type t : List.of(Order.Type.MADERA, Order.Type.PIEDRA, Order.Type.REFUGIO)) {
            s.z = m.targetZ() - 40;
            assertTrue(reject(Order.of(t)).contains("campamento"), t.name());
            s.z = 0;
            assertNull(reject(Order.of(t)), t.name());
        }
    }
}
