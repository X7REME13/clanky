package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    private final Rules rules = new Rules();
    private final Memory m = new Memory();

    private static WorldState state() {
        WorldState s = new WorldState();
        s.nowMs = 1000;
        s.foodItems = 16;
        s.pickTier = 1;
        s.blocks = 32;
        return s;
    }

    @Test
    void sinViajesAnterioresVaDirecto() {
        RuleResult r = rules.next(state(), m);
        assertEquals(Order.travel(0, 3000, RoutePlanner.DIRECT), r.order());
    }

    @Test
    void rutasParejasLasDecideElModelo() {
        Memory.RouteStats st = new Memory.RouteStats();
        st.attempts = 1;
        m.saved.routes.put(RoutePlanner.DIRECT, st);
        RuleResult r = rules.next(state(), m);
        assertEquals("RUTA", r.situation());
        assertEquals(3, r.options().size());
    }

    @Test
    void enPausaEspera() {
        m.saved.paused = true;
        assertEquals(Order.Type.ESPERAR, rules.next(state(), m).order().type());
    }

    @Test
    void deNocheDuermeSiTieneCamaYSiNoSeRefugia() {
        WorldState s = state();
        s.timeOfDay = 14_000;
        assertEquals(Order.Type.REFUGIO, rules.next(s, m).order().type());
        s.bedItem = true;
        assertEquals(Order.Type.DORMIR, rules.next(s, m).order().type());
    }

    @Test
    void refugioFallidoDeNocheQuedaSinRespuesta() {
        WorldState s = state();
        s.timeOfDay = 14_000;
        m.fail(Order.Type.REFUGIO, 1000, "lecho de roca");
        RuleResult r = rules.next(s, m);
        assertEquals("NOCHE_SIN_REFUGIO", r.situation());
        assertTrue(r.reason().contains("lecho de roca"));
    }

    @Test
    void trabadoOfreceRodeosYSalirSiEstaBajoTecho() {
        m.travelStuck = "trabado";
        WorldState s = state();
        assertEquals(2, rules.next(s, m).options().size());
        s.sky = false;
        assertEquals(3, rules.next(s, m).options().size());
    }

    @Test
    void bloqueoDeNoventaSegundosYDeCincoMinutosDesdeElTercerFallo() {
        m.fail(Order.Type.CAZAR, 0, "x");
        assertTrue(m.blocked(Order.Type.CAZAR, 89_999));
        assertFalse(m.blocked(Order.Type.CAZAR, 90_000));
        m.fail(Order.Type.CAZAR, 0, "x");
        m.fail(Order.Type.CAZAR, 0, "x");
        assertTrue(m.blocked(Order.Type.CAZAR, 299_999));
        assertFalse(m.blocked(Order.Type.CAZAR, 300_000));
    }

    @Test
    void sinCamaPrefiereCazarUnaOveja() {
        WorldState s = state();
        s.foodItems = 0;
        s.animals = List.of(new Animal("minecraft:pig", 5), new Animal("minecraft:sheep", 20));
        assertEquals("minecraft:sheep", rules.next(s, m).order().arg());
        s.bedItem = true;
        assertEquals("minecraft:pig", rules.next(s, m).order().arg());
    }

    @Test
    void sinComidaYCazaFallidaDosVecesDecideElModelo() {
        WorldState s = state();
        s.foodItems = 0;
        s.food = 4;
        m.fail(Order.Type.CAZAR, 1000, "no alcance");
        m.fail(Order.Type.CAZAR, 1000, "no alcance");
        assertEquals("SIN_COMIDA", rules.next(s, m).situation());
    }

    @Test
    void enElCampamentoEsperaOMarcaLaCama() {
        WorldState s = state();
        s.z = 2990;
        assertEquals(Order.Type.ESPERAR, rules.next(s, m).order().type());
        s.bed = new Pos(0, 70, 2995);
        assertEquals(Order.Type.MARCAR_CAMA, rules.next(s, m).order().type());
    }

    @Test
    void deNocheYaCercaDelCampamentoLlegaEnVezDeCavar() {
        WorldState s = state();
        s.timeOfDay = 15_000;
        s.z = 2950;
        assertTrue(rules.next(s, m).order().isTravel());
        s.z = 2000;
        assertEquals(Order.Type.REFUGIO, rules.next(s, m).order().type());
    }

    @Test
    void abreCofresSegurosPeroNoLosDelCampamentoNiConEnemigos() {
        WorldState s = state();
        s.chest = new Pos(5, 70, 5);
        assertEquals(Order.Type.COFRE, rules.next(s, m).order().type());
        s.freeSlots = 1;
        assertTrue(rules.next(s, m).order().isTravel(), "sin lugar no vale la pena");
        s.freeSlots = 20;
        s.threats = List.of(new Threat(1, "zombie", Threat.Kind.MELEE, 0, 70, 10, 10, true));
        assertTrue(rules.next(s, m).order().isTravel());
        s.threats = List.of();
        s.z = 2950;
        s.chest = new Pos(0, 70, 2955);
        assertTrue(rules.next(s, m).order().isTravel(), "los del campamento son ajenos");
    }
}
