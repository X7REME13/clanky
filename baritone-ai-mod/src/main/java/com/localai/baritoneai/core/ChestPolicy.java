package com.localai.baritoneai.core;

import java.util.Collection;
import java.util.Set;

/** Distingue un cofre normal de uno trampa, mirando el bloque y lo que tiene alrededor. */
public final class ChestPolicy {
    public enum Kind { SAFE, TRAPPED, RIGGED, NOT_A_CHEST }

    /** Mecanismos que cerca de un cofre huelen a trampa (o a una maquina ajena). */
    private static final Set<String> MECHANISMS = Set.of(
            "tnt", "tripwire", "tripwire_hook", "redstone_wire", "observer", "dispenser", "dropper", "comparator",
            "repeater", "sculk_sensor", "calibrated_sculk_sensor", "sculk_shrieker", "piston", "sticky_piston");

    private ChestPolicy() {}

    /**
     * @param chestLike el bloque es un cofre o barril (tambien los de mods)
     * @param path      id del bloque sin el mod
     * @param around    ids (sin el mod) de los bloques cercanos
     */
    public static Kind classify(boolean chestLike, String path, Collection<String> around) {
        if (!chestLike || path.contains("ender")) return Kind.NOT_A_CHEST;
        if (path.contains("trap")) return Kind.TRAPPED;
        for (String a : around) {
            if (MECHANISMS.contains(a) || a.endsWith("_pressure_plate") || a.endsWith("_tnt")) return Kind.RIGGED;
        }
        return Kind.SAFE;
    }
}
