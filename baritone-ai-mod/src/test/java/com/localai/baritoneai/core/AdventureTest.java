package com.localai.baritoneai.core;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(5)
class AdventureTest {
    private final SimWorld w = new SimWorld();
    private final Story story = new Story(new Story.Data());
    private final List<String> said = new ArrayList<>();
    private final List<List<String>> rejections = new ArrayList<>();
    private Supplier<Storyteller.Chapter> author = () -> chapter(Order.travel((int) w.x + 100, (int) w.z, ""));
    private final Adventure a = new Adventure(w.agent, story, (s, m, st, rejected) -> {
        rejections.add(rejected);
        return CompletableFuture.completedFuture(author.get());
    }, w, said::add, () -> 0.25);
    private boolean allowed = true;

    private static Storyteller.Chapter chapter(Order... plan) {
        return new Storyteller.Chapter("el cerro", List.of(plan), "me voy al cerro", "la pase bien", "naci en un volcan", "");
    }

    @BeforeEach
    void arrived() {
        w.mem.configTargetZ = 0;
        w.mem.saved.arrived = true;
        w.agent.setListener(new AgentListener() {
            @Override
            public void onFinish(Order o, SkillResult r) {
                a.onFinish(o, r);
            }
        });
    }

    private void run(long ms) {
        for (long end = w.nowMs + ms; w.nowMs < end; ) {
            a.tick(w.snapshot(), allowed);
            w.step();
        }
    }

    @Test
    void viveCapitulosYLosRecuerda() {
        run(3 * 60_000L);
        assertTrue(story.data().chapters >= 2, "capitulos: " + story.data().chapters);
        assertTrue(w.x > 150, "se movio de verdad: x=" + w.x);
        assertTrue(story.data().memories.get(0).fact.contains("el cerro"));
        assertEquals("la pase bien", story.data().memories.get(0).tale);
        assertEquals(1, story.data().lore.size());
        assertTrue(said.contains("me voy al cerro"));
    }

    @Test
    void cuandoLoNecesitanDejaTodoYNoVuelveAlCampamento() {
        run(10_000);
        assertFalse(a.title().isEmpty());
        allowed = false;
        assertNull(w.agent.command(List.of(Order.of(Order.Type.CRAFTEAR)), w.snapshot()));
        run(1000);
        assertEquals(Order.Type.CRAFTEAR, w.agent.currentOrder().type(), "el pedido no lo corta el fin de la aventura");
        assertTrue(story.data().memories.get(0).fact.contains("me necesitaban"));
        double x = w.x;
        run(60_000);
        assertEquals(x, w.x, 1, "queda a disposicion donde esta");
    }

    @Test
    void laNocheCortaLaAventura() {
        author = () -> chapter(Order.travel((int) w.x + 500, (int) w.z, ""), Order.travel((int) w.x + 550, (int) w.z, ""));
        w.x = 1000;
        w.timeOfDay = Rules.SHELTER_FROM - 600;
        run(60_000);
        assertTrue(w.logged("REFUGIO"));
        assertTrue(a.isActive());
    }

    @Test
    void siElModeloProponeDisparatesOEstaCaidoImprovisa() {
        author = () -> chapter(Order.travel(90_000, 0, ""));
        run(30_000);
        assertTrue(rejections.get(1).get(0).contains("600m"), "le dice por que no");
        assertEquals("caminata sin rumbo", a.title());
        author = () -> Storyteller.Chapter.failed("HTTP 503");
        run(5 * 60_000L);
        assertTrue(story.data().chapters >= 2);
        assertTrue(story.data().lore.isEmpty());
    }

    @Test
    void pausaPorChatVenceSola() {
        w.agent.pauseFor(w.nowMs, 10_000);
        run(5000);
        assertEquals(0, w.x, 0.1);
        run(60_000);
        assertTrue(w.x > 10);
    }
}
