package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ThreatAssessorTest {
    private final ThreatAssessor safety = new ThreatAssessor();

    private static Threat at(Threat.Kind k, double x, double z) {
        return new Threat(1, k.name(), k, x, 70, z, Math.hypot(x, z), true);
    }

    private static WorldState with(Threat... t) {
        WorldState s = new WorldState();
        s.nowMs = 100_000;
        s.threats = List.of(t);
        return s;
    }

    private Reaction assess(WorldState s) {
        return safety.assess(s, 0, 3000);
    }

    @Test
    void laLavaGanaATodo() {
        WorldState s = with(at(Threat.Kind.CREEPER, 0, 3));
        s.inLava = true;
        assertEquals(Reaction.Kind.SWIM_UP, assess(s).kind());
    }

    @Test
    void creeperHuyeHastaDoceMetros() {
        assertEquals(Reaction.Kind.NONE, assess(with(at(Threat.Kind.CREEPER, 0, 9))).kind());
        assertEquals(Reaction.Kind.FLEE, assess(with(at(Threat.Kind.CREEPER, 0, 6))).kind());
        assertEquals(Reaction.Kind.FLEE, assess(with(at(Threat.Kind.CREEPER, 0, 11))).kind());
        assertEquals(Reaction.Kind.NONE, assess(with(at(Threat.Kind.CREEPER, 0, 12))).kind());
    }

    @Test
    void creeperEnElCaminoSeEsquivaEnDiagonalAlejandose() {
        Reaction r = assess(with(at(Threat.Kind.CREEPER, 0, 6)));
        assertTrue(r.z() < 0, "se aleja");
        assertTrue(Math.abs(r.x()) >= 5, "y se corre al costado: " + r.x());
    }

    @Test
    void loQueNoLoVeNoEsUrgente() {
        Threat hidden = new Threat(1, "zombie", Threat.Kind.MELEE, 0, 70, 2, 2, false);
        assertEquals(Reaction.NONE, assess(with(hidden)));
    }

    @Test
    void arqueroSinArmaYHeridoSeCubre() {
        WorldState s = with(at(Threat.Kind.ARCHER, 0, 10));
        assertEquals(Reaction.Kind.NONE, assess(s).kind());
        s.recentlyHurt = true;
        Reaction r = assess(s);
        assertEquals(Reaction.Kind.COVER, r.kind());
        assertEquals(-20, r.z());
    }

    @Test
    void cuerpoACuerpoPeleaArmadoYHuyeSiEstaDebil() {
        WorldState s = with(at(Threat.Kind.MELEE, 0, 3));
        s.swordTier = 1;
        assertEquals(Reaction.Kind.FIGHT, assess(s).kind());
        s.hp = 6;
        assertEquals(Reaction.Kind.FLEE, assess(s).kind());
    }

    @Test
    void comeConHambreSiNoHayNadieEncima() {
        WorldState s = with();
        s.food = 12;
        s.foodItems = 2;
        assertEquals(Reaction.Kind.EAT, assess(s).kind());
        s.foodItems = 0;
        assertEquals(Reaction.Kind.NONE, assess(s).kind());
    }

    @Test
    void escapaHaciaElDestinoSiNoLoAcercaALaAmenaza() {
        int[] p = ThreatAssessor.escapeTowardGoal(0, 0, 5, 0, 0, 100, 14);
        assertTrue(p[0] < 0);
        assertTrue(p[1] > 0);
    }
}
