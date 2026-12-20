package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GravePromptLimitTest {

    /** Tumba de prueba: nombre, dimension y distancia al jugador. */
    private record G(String name, String dim, double dist) {}

    private static List<String> names(List<G> gs) {
        List<String> out = new ArrayList<>();
        for (G g : gs) out.add(g.name());
        return out;
    }

    @Test
    void keepsOnlyTheNearestInCurrentDimensionFirst() {
        List<G> graves = List.of(
                new G("lejos", "overworld", 900),
                new G("nether-cerca", "nether", 5),
                new G("cerca", "overworld", 10),
                new G("medio", "overworld", 200),
                new G("muy-lejos", "overworld", 3000));

        List<G> shown = BaritoneAiClient.nearestFirst(graves, g -> g.dim().equals("overworld"), G::dist, 3);

        assertEquals(List.of("cerca", "medio", "lejos"), names(shown));
    }

    @Test
    void otherDimensionsFillRemainingSlotsAndListIsNotModified() {
        List<G> graves = new ArrayList<>(List.of(
                new G("nether-lejos", "nether", 50),
                new G("over", "overworld", 400),
                new G("nether-cerca", "nether", 5)));

        List<G> shown = BaritoneAiClient.nearestFirst(graves, g -> g.dim().equals("overworld"), G::dist, 3);

        assertEquals(List.of("over", "nether-cerca", "nether-lejos"), names(shown));
        assertEquals("nether-lejos", graves.get(0).name(), "La lista original no se reordena");
    }

    @Test
    void limitEdgeCases() {
        List<G> graves = List.of(new G("a", "overworld", 1));
        assertTrue(BaritoneAiClient.nearestFirst(graves, g -> true, G::dist, 0).isEmpty());
        assertEquals(1, BaritoneAiClient.nearestFirst(graves, g -> true, G::dist, 10).size());
        assertTrue(BaritoneAiClient.nearestFirst(List.<G>of(), g -> true, G::dist, 3).isEmpty());
    }
}
