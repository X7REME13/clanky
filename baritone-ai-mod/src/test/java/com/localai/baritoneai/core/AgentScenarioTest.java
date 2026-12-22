package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(5)
class AgentScenarioTest {
    static final long MIN = 60_000L;

    @Test
    void viajaTresMilMetrosYDuermeCuandoAnochece() {
        SimWorld w = new SimWorld();
        w.timeOfDay = 8000;
        w.bedItem = true;

        assertTrue(w.runUntil(w::arrived, 20 * MIN), () -> "no llego, z=" + w.z);
        assertTrue(w.logged("[regla] DORMIR"));
        assertTrue(w.questions.isEmpty(), "un viaje sin problemas no consulta al modelo");
        assertEquals(1, w.created.stream().filter(Order::isTravel).count(), "el viaje se conserva entre pausas");
        assertTrue(w.agent.pollArrival(w.snapshot()));
        assertFalse(w.agent.pollArrival(w.snapshot()));
    }

    @Test
    void sinCamaPasaLaNocheEnUnRefugioYSigue() {
        SimWorld w = new SimWorld();
        w.timeOfDay = 8000;

        assertTrue(w.runUntil(w::arrived, 30 * MIN), () -> "no llego, z=" + w.z);
        assertTrue(w.logged("[regla] REFUGIO"));
        assertTrue(w.questions.isEmpty());
    }

    @Test
    void paredObligaADesviarseYSeSupera() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-30, 30, 500, 503, false));

        assertTrue(w.runUntil(w::arrived, 25 * MIN), () -> "no llego: " + w.x + "," + w.z);
        assertTrue(w.logged("TRABA Sin avanzar"));
        assertTrue(w.questions.isEmpty(), "el desvio lo resuelve el viaje solo");
    }

    @Test
    void trabaTotalConsultaAlModeloYEjecutaSuPlan() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-5000, 5000, 500, 503, false));
        w.brain = q -> SimWorld.answer(Order.of(Order.Type.SUBIR));
        w.onSkillDone = o -> {
            if (o.type() == Order.Type.SUBIR) w.walls.clear();
        };

        assertTrue(w.runUntil(w::arrived, 30 * MIN), () -> "no llego: " + w.z);
        assertEquals(1, w.questions.size());
        assertEquals("TRABADO", w.questions.get(0).situation());
        assertTrue(w.logged("[modelo] SUBIR"));
    }

    @Test
    void trabaSinSalidaNoInundaAlModelo() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-50_000, 50_000, 500, 503, false));

        w.run(60 * MIN);

        assertFalse(w.arrived());
        assertTrue(w.questions.size() >= 2);
        assertTrue(w.questions.size() <= 30, () -> "demasiadas consultas en una hora: " + w.questions.size());
    }

    @Test
    void sinComidaPausaElViajeParaCazarYDespuesLoRetoma() {
        SimWorld w = new SimWorld();
        w.foodItems = 1;
        w.animals = List.of(new Animal("minecraft:pig", 10));
        w.bedItem = true;

        assertTrue(w.runUntil(w::arrived, 30 * MIN));
        assertTrue(w.logged("[regla] CAZAR minecraft:pig"));
        assertTrue(w.questions.isEmpty());
    }

    @Test
    void comidaBajaEnPlenoViajeFrenaCazaYSigue() {
        SimWorld w = new SimWorld();
        w.bedItem = true;
        w.runUntil(() -> w.z > 600, 10 * MIN);
        w.foodItems = 0;
        w.animals = List.of(new Animal("minecraft:cow", 12));

        assertTrue(w.runUntil(w::arrived, 30 * MIN));
        assertTrue(w.logged("PAUSA Freno el viaje"));
        assertTrue(w.logged("HECHO CAZAR minecraft:cow"));
        assertEquals(1, w.created.stream().filter(Order::isTravel).count());
    }

    @Test
    void arqueroArmadoPeleaYElViajeRetomaSolo() {
        SimWorld w = new SimWorld();
        w.swordTier = 1;
        w.runUntil(() -> w.z > 300, 5 * MIN);
        SimWorld.Hostile a = w.spawn(Threat.Kind.ARCHER, 3, w.z + 3); // aparece ya encima
        a.shoots = true;

        assertTrue(w.runUntil(w::arrived, 30 * MIN), () -> "no llego: " + w.z);
        assertTrue(w.reactions.contains(Reaction.Kind.FIGHT));
        assertTrue(w.hostiles.isEmpty());
        assertTrue(w.questions.isEmpty());
    }

    @Test
    void arqueroSinArmaSeCubreYElViajeRetomaSolo() {
        SimWorld w = new SimWorld();
        SimWorld.Hostile a = w.spawn(Threat.Kind.ARCHER, 3, 300);
        a.shoots = true;

        assertTrue(w.runUntil(w::arrived, 30 * MIN), () -> "no llego: " + w.z);
        assertTrue(w.reactions.contains(Reaction.Kind.COVER));
        assertTrue(w.hp > 0);
        assertTrue(w.questions.isEmpty());
    }

    /** Un creeper quieto justo en el camino: huir en linea recta y volver seria un bucle infinito. */
    @Test
    void creeperEnElCaminoNoDejaYendoYViniendo() {
        SimWorld w = new SimWorld();
        w.spawn(Threat.Kind.CREEPER, 0, 200);

        assertTrue(w.runUntil(w::arrived, 30 * MIN), () -> "no paso al creeper: " + w.x + "," + w.z);
        assertTrue(w.reactions.contains(Reaction.Kind.FLEE));
        assertTrue(w.count("REFLEJO") < 20, () -> "huyo demasiadas veces: " + w.count("REFLEJO"));
    }

    @Test
    void muerteDejaZonaDePeligroEstadisticaDeRutaYNuevaVida() {
        SimWorld w = new SimWorld();
        w.runUntil(() -> w.z > 800, 10 * MIN);

        w.dieAndRespawn("zombie");

        assertEquals(1, w.mem.saved.dangers.size());
        Memory.RouteStats st = w.mem.saved.routes.get(RoutePlanner.DIRECT);
        assertEquals(1, st.attempts);
        assertEquals(1, st.deaths);
        assertEquals(800, st.meters, 30);
        assertTrue(w.logged("VIDA_RESUMEN"));
        assertTrue(w.runUntil(w::arrived, 30 * MIN));
        assertEquals(2, w.journal.stream().filter(l -> l.startsWith("MISION Nueva vida")).count());
        assertTrue(w.logged("Rodeo una zona de muerte"));
    }

    @Test
    void pausaQuedaQuietoYNuevoDestinoSeCumple() {
        SimWorld w = new SimWorld();
        w.run(30_000);
        w.agent.setPaused(true);
        double z = w.z;
        w.run(MIN);
        assertEquals(z, w.z, 0.01);

        w.agent.setTarget(400, 200);
        assertTrue(w.runUntil(w::arrived, 10 * MIN));
        assertTrue(w.agent.pollArrival(w.snapshot()));
        assertTrue(w.mem.saved.routes.isEmpty());
    }

    @Test
    void unPlanDeViajeDuraComoMuchoTresMinutos() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-50_000, 50_000, 500, 503, false));
        w.brain = q -> SimWorld.answer(new Order(Order.Type.VIAJAR, 5000, 400, ""));
        assertTrue(w.runUntil(() -> w.logged("[modelo] VIAJAR 5000 400"), 10 * MIN));
        long start = w.nowMs;

        assertTrue(w.runUntil(() -> w.logged("reviso como sigo"), 10 * MIN));
        assertEquals(Agent.PLAN_TRAVEL_MS, w.nowMs - start, 2000);
    }

    @Test
    void modeloQueNuncaContestaNoDejaAlBotParadoParaSiempre() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-30, 30, 500, 503, false));
        w.walls.add(new SimWorld.Wall(-5000, 5000, 900, 903, true));
        w.walls.add(new SimWorld.Wall(-5000, 5000, 500, 503, false));
        w.brain = q -> new CompletableFuture<>();
        assertTrue(w.runUntil(() -> !w.questions.isEmpty(), 20 * MIN));

        assertTrue(w.runUntil(() -> w.logged("el modelo no respondio"), 3 * MIN),
                "sin respuesta del modelo tiene que seguir con la mejor opcion");
    }

    @Test
    void unPlanDeViajeQueNoAcercaCuentaComoFallo() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-50_000, 50_000, 500, 503, false));
        w.brain = q -> {
            // Encerrado en un pozo de 6x6: no hay forma de acercarse
            w.walls.add(new SimWorld.Wall(w.x - 5, w.x - 3, w.z - 5, w.z + 5, false));
            w.walls.add(new SimWorld.Wall(w.x + 3, w.x + 5, w.z - 5, w.z + 5, false));
            w.walls.add(new SimWorld.Wall(w.x - 5, w.x + 5, w.z - 5, w.z - 3, false));
            w.walls.add(new SimWorld.Wall(w.x - 5, w.x + 5, w.z + 3, w.z + 5, false));
            return SimWorld.answer(new Order(Order.Type.VIAJAR_ROMPIENDO, 0, 1500, ""));
        };
        assertTrue(w.runUntil(() -> w.logged("[modelo] VIAJAR_ROMPIENDO"), 10 * MIN));
        assertTrue(w.runUntil(() -> w.logged("no me acerque"), 4 * MIN));
        assertTrue(w.runUntil(() -> w.questions.size() >= 2, 10 * MIN), "pasa la noche refugiado y vuelve a preguntar");
        assertTrue(w.questions.get(1).tried().toString().contains("no me acerque"));
    }

    @Test
    void lasInterrupcionesSeguidasNoTapanUnaTraba() {
        SimWorld w = new SimWorld();
        w.walls.add(new SimWorld.Wall(-50_000, 50_000, 60, 63, false));
        // Come cada 20 s de juego: antes cada interrupcion reiniciaba la ventana de avance
        for (int i = 0; i < 60 && !w.logged("Sin avanzar"); i++) {
            w.run(20_000);
            w.food = 12;
        }
        assertTrue(w.logged("Sin avanzar"));
        assertTrue(w.nowMs < 5 * MIN, "la traba se detecta a tiempo, no a los " + w.nowMs / 1000 + "s");
    }

    @Test
    void cumpleLoQueLePidenYDespuesSigueViaje() {
        SimWorld w = new SimWorld();
        w.run(10_000);
        WorldState s = w.snapshot();
        assertNotNull(w.agent.command(List.of(Order.of(Order.Type.MADERA)), s), "sin troncos cerca explica por que no");
        s.nearLog = "oak_log";
        assertNull(w.agent.command(List.of(Order.of(Order.Type.MADERA), Order.waitSeconds(5)), s));
        w.run(1000);
        assertEquals(Order.Type.MADERA, w.agent.currentOrder().type());
        assertTrue(w.runUntil(() -> w.agent.currentOrder() != null && w.agent.currentOrder().isTravel(), MIN), "retoma el viaje");
        assertTrue(w.questions.isEmpty());
    }

    @Test
    void enPausaCumpleElPedidoYVuelveAEsperar() {
        SimWorld w = new SimWorld();
        w.run(1000);
        w.agent.setPaused(true);
        w.run(1000);
        assertNull(w.agent.command(List.of(Order.of(Order.Type.CRAFTEAR)), w.snapshot()));
        w.run(500);
        assertEquals(Order.Type.CRAFTEAR, w.agent.currentOrder().type());
        w.run(20_000);
        assertEquals(Order.Type.ESPERAR, w.agent.currentOrder().type());
    }
}
