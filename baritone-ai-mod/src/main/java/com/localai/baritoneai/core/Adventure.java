package com.localai.baritoneai.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * Modo aventura: cuando nadie le pide nada, el modelo inventa capitulos y el agente los juega.
 * Sobrevivir sigue primero: las reglas (noche, hambre, tormenta) cortan un capitulo si hace falta.
 */
public class Adventure {
    static final long ANSWER_LIMIT_MS = 90_000L;
    static final long BETWEEN_CHAPTERS_MS = 30_000L;
    static final int MAX_REJECTS = 2;
    /** Cada tramo de aventura, desde donde esta. */
    public static final int MAX_STEP_METERS = 600;

    private final Agent agent;
    private final Story story;
    private final Storyteller teller;
    private final Journal journal;
    private final Consumer<String> say;
    private final DoubleSupplier random;

    private boolean active;
    private String title;
    private final List<String> results = new ArrayList<>();
    private CompletableFuture<Storyteller.Chapter> pending;
    private long askedMs;
    private long nextAskMs;
    private final List<String> rejected = new ArrayList<>();

    public Adventure(Agent agent, Story story, Storyteller teller, Journal journal, Consumer<String> say, DoubleSupplier random) {
        this.agent = agent;
        this.story = story;
        this.teller = teller;
        this.journal = journal;
        this.say = say;
        this.random = random;
    }

    public boolean isActive() {
        return active;
    }

    /** Titulo del capitulo en curso, o "". */
    public String title() {
        return title == null ? "" : title;
    }

    /** Llamar en cada tick, antes de agent.tick. allowed: nadie lo necesita. */
    public void tick(WorldState s, boolean allowed) {
        if (!allowed || agent.memory().saved.paused || s.nowMs < agent.memory().pausedUntilMs) {
            stop(s, "lo deje a medias porque me necesitaban");
            return;
        }
        if (!active) {
            active = true;
            agent.memory().adventure = true;
            nextAskMs = s.nowMs;
            journal.log("AVENTURA", "Nadie me pide nada: modo aventura");
            say.accept("nadie me necesita por ahora, me voy de aventura");
        }
        if (title != null) {
            if (!agent.isRunningPlan()) close(s, results.isEmpty() ? "la tuve que cortar para cuidarme" : String.join("; ", results));
            return;
        }
        if (pending != null) {
            if (pending.isDone()) {
                Storyteller.Chapter c = pending.getNow(Storyteller.Chapter.failed("sin respuesta"));
                pending = null;
                accept(c, s);
            } else if (s.nowMs - askedMs > ANSWER_LIMIT_MS) {
                pending.cancel(true);
                pending = null;
                accept(Storyteller.Chapter.failed("tardo demasiado"), s);
            }
            return;
        }
        if (s.nowMs < nextAskMs || !agent.isIdle() || s.threatWithin(16)) return;
        askedMs = s.nowMs;
        pending = teller.next(s, agent.memory(), story, List.copyOf(rejected));
    }

    public void stop(WorldState s, String why) {
        if (!active) return;
        active = false;
        agent.memory().adventure = false;
        if (pending != null) pending.cancel(true);
        pending = null;
        rejected.clear();
        if (title != null) {
            results.add(why);
            close(s, String.join("; ", results));
        }
        journal.log("AVENTURA", "Fin del modo aventura");
    }

    /** El agente termino una orden. */
    public void onFinish(Order o, SkillResult r) {
        if (title == null || o.type() == Order.Type.ESPERAR || !agent.isRunningPlan()) return;
        results.add(Narrator.report(o, r).equals("listo") ? "listo: " + Narrator.doing(o) : Narrator.report(o, r));
    }

    private void close(WorldState s, String outcome) {
        String when = Story.when(s.day, s.timeOfDay);
        story.closeChapter(when, title, outcome);
        journal.log("HISTORIA", "Capitulo " + story.data().chapters + " \"" + title + "\": " + outcome);
        title = null;
        results.clear();
        nextAskMs = s.nowMs + BETWEEN_CHAPTERS_MS;
    }

    private void accept(Storyteller.Chapter c, WorldState s) {
        if (c.error().isEmpty()) {
            String no = tooFar(c.plan(), s);
            if (no == null && agent.isIdle()) no = agent.adventure(c.plan(), s);
            else if (no == null) no = "tuve que ocuparme de otra cosa";
            if (no != null) {
                journal.log("AVENTURA", "Capitulo descartado: " + no);
                rejected.add(no);
                nextAskMs = s.nowMs + 5000L;
                if (rejected.size() > MAX_REJECTS) improvise(s);
                return;
            }
            story.tell(c.tale());
            if (story.addLore(c.lore())) journal.log("LORE", c.lore());
            begin(c.title(), c.say());
            return;
        }
        journal.log("AVENTURA", "El modelo no pudo escribir (" + c.error() + "); improviso");
        improvise(s);
    }

    private void begin(String name, String line) {
        title = name == null || name.isBlank() ? "sin nombre" : name;
        rejected.clear();
        results.clear();
        journal.log("HISTORIA", "Empieza \"" + title + "\"");
        if (line != null && !line.isBlank()) say.accept(line);
    }

    /** Sin modelo tambien hay aventura: una caminata al azar que no pase por donde ya murio. */
    private void improvise(WorldState s) {
        rejected.clear();
        for (int i = 0; i < 6; i++) {
            double angle = random.getAsDouble() * 2 * Math.PI;
            double dist = 120 + random.getAsDouble() * 180;
            int x = (int) Math.round(s.x + Math.cos(angle) * dist);
            int z = (int) Math.round(s.z + Math.sin(angle) * dist);
            if (agent.memory().dangerAt(x, z) != null) continue;
            if (agent.adventure(List.of(Order.travel(x, z, "")), s) == null) {
                begin("caminata sin rumbo", "voy a caminar un rato a ver que encuentro");
                return;
            }
        }
        nextAskMs = s.nowMs + BETWEEN_CHAPTERS_MS;
    }

    static String tooFar(List<Order> plan, WorldState s) {
        for (Order o : plan) {
            if (o.isTravel() && s.distTo(o.x(), o.z()) > MAX_STEP_METERS) {
                return o + ": queda a mas de " + MAX_STEP_METERS + "m; elegi algo mas cerca";
            }
        }
        return null;
    }
}
