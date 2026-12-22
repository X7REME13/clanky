package com.localai.baritoneai.core;

import com.localai.baritoneai.core.ChestPolicy.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChestPolicyTest {
    private static Kind of(String path, String... around) {
        return ChestPolicy.classify(true, path, List.of(around));
    }

    @Test
    void distingueNormalesDeTrampa() {
        assertEquals(Kind.SAFE, of("chest", "stone", "torch", "chest"));
        assertEquals(Kind.SAFE, of("barrel"));
        assertEquals(Kind.SAFE, of("oak_chest"));
        assertEquals(Kind.TRAPPED, of("trapped_chest"));
        assertEquals(Kind.TRAPPED, of("oak_trapped_chest"));
        assertEquals(Kind.NOT_A_CHEST, of("ender_chest"));
        assertEquals(Kind.NOT_A_CHEST, ChestPolicy.classify(false, "furnace", List.of()));
    }

    @Test
    void desconfiaDeMecanismosAlLado() {
        assertEquals(Kind.RIGGED, of("chest", "stone", "tnt"));
        assertEquals(Kind.RIGGED, of("chest", "stone_pressure_plate"));
        assertEquals(Kind.RIGGED, of("chest", "tripwire"));
    }
}
