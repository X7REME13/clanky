package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(5)
class DecisionMakerTest {
    private final SimWorld w = new SimWorld();
    private final List<Advisor.Question> asked = new ArrayList<>();
    private CompletableFuture<Advisor.Advice> reply = SimWorld.answer(Order.of(Order.Type.SUBIR));
    private final DecisionMaker d = new DecisionMaker(q -> {
        asked.add(q);
        return reply;
    }, w);

    private static final Order REFUGE = Order.of(Order.Type.REFUGIO);
    private static final Order UP = Order.of(Order.Type.SUBIR);

    private final RuleResult stuck = RuleResult.unresolved("TRABADO", "no avanzo",
            List.of(new Option(REFUGE, "a", 0.3), new Option(UP, "b", 0.5)));

    private WorldState at(long ms) {
        w.nowMs = ms;
        return w.snapshot();
    }

    @Test
    void laPreguntaLlegaConMotivoYOpciones() {
        assertNull(d.consult(stuck, at(1000), w.mem));

        assertEquals(1, asked.size());
        assertEquals("TRABADO", asked.get(0).situation());
        assertEquals("no avanzo", asked.get(0).reason());
        assertEquals(stuck.options(), asked.get(0).options());
        assertTrue(asked.get(0).tried().isEmpty());
    }

    @Test
    void mientrasPiensaNoVuelveAPreguntar() {
        reply = new CompletableFuture<>();
        for (int i = 0; i < 100; i++) assertNull(d.consult(stuck, at(1000 + i * 250L), w.mem));

        assertEquals(1, asked.size());
        assertTrue(d.isThinking());
    }

    @Test
    void planRechazadoSeVuelveAPreguntarConElMotivo() {
        reply = SimWorld.answer(Order.of(Order.Type.DORMIR)); // no hay cama
        d.consult(stuck, at(1000), w.mem);
        d.consult(stuck, at(1250), w.mem);
        assertFalse(d.hasPlan());
        d.consult(stuck, at(1500), w.mem);

        assertEquals(2, asked.size());
        assertTrue(asked.get(1).tried().get(0).contains("no hay cama"), asked.get(1).tried().toString());
    }

    @Test
    void noAceptaRepetirLaOrdenQueYaFallo() {
        d.consult(stuck, at(1000), w.mem);
        d.consult(stuck, at(1250), w.mem);
        assertEquals(UP, d.nextStep());
        d.stepDone(UP, SkillResult.failed("techo de obsidiana"), 2000);

        d.consult(stuck, at(2250), w.mem);
        d.consult(stuck, at(2500), w.mem);

        assertFalse(d.hasPlan());
        assertTrue(w.logged("ya se probo"));
        assertTrue(asked.get(1).tried().get(0).contains("techo de obsidiana"));
    }

    @Test
    void conElModeloCaidoUsaLaMejorOpcionPorPuntaje() {
        reply = CompletableFuture.completedFuture(Advisor.Advice.failed("conexion rechazada"));
        d.consult(stuck, at(1000), w.mem);
        d.consult(stuck, at(1250), w.mem);

        assertEquals(UP, d.nextStep());
    }

    @Test
    void unaExcepcionDelModeloCuentaComoCaido() {
        reply = CompletableFuture.failedFuture(new IllegalStateException("se rompio"));
        d.consult(stuck, at(1000), w.mem);
        d.consult(stuck, at(1250), w.mem);

        assertEquals(UP, d.nextStep());
    }

    @Test
    void siNoContestaEnElLimiteSigueConLaMejorOpcion() {
        reply = new CompletableFuture<>();
        d.consult(stuck, at(1000), w.mem);
        d.consult(stuck, at(1000 + DecisionMaker.ANSWER_LIMIT_MS - 1), w.mem);
        assertFalse(d.hasPlan());
        d.consult(stuck, at(1000 + DecisionMaker.ANSWER_LIMIT_MS), w.mem);

        assertEquals(UP, d.nextStep());
        assertTrue(reply.isCancelled());
    }

    @Test
    void trasTresIntentosSeRefugiaYPreguntaDeNuevoAlMinuto() {
        reply = SimWorld.answer(Order.of(Order.Type.DORMIR));
        long t = 1000;
        Order safe = null;
        while (safe == null && t < 20_000) safe = d.consult(stuck, at(t += 250), w.mem);

        assertEquals(REFUGE, safe);
        assertEquals(3, asked.size());
        long pausedAt = t;
        assertNull(d.consult(stuck, at(pausedAt + 59_000), w.mem));
        assertEquals(3, asked.size());
        d.consult(stuck, at(pausedAt + 60_000), w.mem);
        assertEquals(4, asked.size());
    }

    @Test
    void enElCampamentoEsperaEnVezDeCavar() {
        reply = SimWorld.answer(Order.of(Order.Type.DORMIR));
        w.z = 3000;
        long t = 1000;
        Order safe = null;
        while (safe == null && t < 20_000) safe = d.consult(stuck, at(t += 250), w.mem);

        assertEquals(Order.waitSeconds(30), safe);
    }

    /** Lo probado en un episodio viejo no puede prohibirse para siempre. */
    @Test
    void unEpisodioViejoSeOlvida() {
        d.consult(stuck, at(1000), w.mem);
        d.consult(stuck, at(1250), w.mem);
        assertEquals(UP, d.nextStep());
        assertTrue(d.stepDone(UP, SkillResult.ok(""), 2000));

        long nextDay = 2000 + DecisionMaker.FORGET_MS + 1;
        d.consult(stuck, at(nextDay), w.mem);
        d.consult(stuck, at(nextDay + 250), w.mem);

        assertTrue(asked.get(1).tried().isEmpty());
        assertEquals(UP, d.nextStep());
    }

    @Test
    void laSeguridadSigueActuandoMientrasElModeloPiensa() {
        SimWorld sim = new SimWorld();
        sim.mem.saved.routes.put(RoutePlanner.DIRECT, new Memory.RouteStats());
        sim.brain = q -> new CompletableFuture<>();
        sim.failing.add(Order.Type.REFUGIO);
        sim.timeOfDay = 14_000; // noche y el refugio falla: decide el modelo
        assertTrue(sim.runUntil(sim.agent::isThinking, 30_000));

        sim.spawn(Threat.Kind.CREEPER, sim.x, sim.z + 4);
        sim.run(5000);

        assertTrue(sim.reactions.contains(Reaction.Kind.FLEE));
        assertTrue(sim.agent.isThinking());
        assertEquals(1, sim.questions.size());
    }
}
