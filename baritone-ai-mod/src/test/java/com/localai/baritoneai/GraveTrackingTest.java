package com.localai.baritoneai;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GraveTrackingTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    @Test
    void graveIsDroppedAfterMaxFailedAttempts() {
        List<BaritoneAiClient.GraveEntry> graves = new ArrayList<>();
        graves.add(new BaritoneAiClient.GraveEntry(100, 64, 200, OVERWORLD, 0L));
        BlockPos at = new BlockPos(102, 64, 201);

        for (int i = 1; i < BaritoneAiClient.MAX_GRAVE_ATTEMPTS; i++) {
            assertEquals(0, BaritoneAiClient.registerGraveFailure(graves, OVERWORLD, at, 14.0, 1000L * i));
            assertEquals(1, graves.size());
            assertEquals(i, graves.get(0).attempts);
            assertEquals(1000L * i, graves.get(0).cooldownUntilMs, "Antes del limite se aplica enfriamiento");
        }
        assertEquals(1, BaritoneAiClient.registerGraveFailure(graves, OVERWORLD, at, 14.0, 9999L));
        assertTrue(graves.isEmpty(), "Al llegar al limite la tumba se descarta");
    }

    @Test
    void onlyGravesNearbyAndInSameDimensionAreAffected() {
        List<BaritoneAiClient.GraveEntry> graves = new ArrayList<>();
        BaritoneAiClient.GraveEntry near = new BaritoneAiClient.GraveEntry(0, 64, 0, OVERWORLD, 0L);
        BaritoneAiClient.GraveEntry far = new BaritoneAiClient.GraveEntry(500, 64, 500, OVERWORLD, 0L);
        BaritoneAiClient.GraveEntry otherDim = new BaritoneAiClient.GraveEntry(0, 64, 0, NETHER, 0L);
        graves.add(near);
        graves.add(far);
        graves.add(otherDim);

        BaritoneAiClient.registerGraveFailure(graves, OVERWORLD, new BlockPos(3, 64, 4), 14.0, 5000L);

        assertEquals(1, near.attempts);
        assertEquals(0, far.attempts);
        assertEquals(0, otherDim.attempts);
        assertEquals(3, graves.size());
    }

    @Test
    void nullPositionDoesNothing() {
        List<BaritoneAiClient.GraveEntry> graves = new ArrayList<>();
        graves.add(new BaritoneAiClient.GraveEntry(0, 64, 0, OVERWORLD, 0L));
        assertEquals(0, BaritoneAiClient.registerGraveFailure(graves, OVERWORLD, null, 14.0, 5000L));
        assertEquals(0, graves.get(0).attempts);
    }
}
