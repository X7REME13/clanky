package com.localai.baritoneai.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Convierte una situacion SIN RESPUESTA en ordenes del modelo. Le cuenta lo que ya se probo, no acepta que
 * repita lo que no funciono y, tras 3 intentos, manda a refugiarse y vuelve a preguntar despues.
 */
public class DecisionMaker {
    static final int MAX_ATTEMPTS = 3;
    static final long RETRY_AFTER_MS = 60_000L;
    /** Sin respuesta tras este tiempo se trata como modelo caido. */
    static final long ANSWER_LIMIT_MS = 90_000L;
    /** Pasado este tiempo sin volver a una situacion, lo que se probo entonces ya no cuenta. */
    static final long FORGET_MS = 10 * 60_000L;

    private final Advisor advisor;
    private final Journal journal;

    private String situation = "";
    private final List<String> tried = new ArrayList<>();
    private final List<Order> failedFirst = new ArrayList<>();
    private int attempts = 0;
    private long pauseUntilMs = 0L;
    private long askedMs;
    private long lastActiveMs;
    private CompletableFuture<Advisor.Advice> pending;
    private List<Option> pendingOptions = List.of();
    private final Deque<Order> plan = new ArrayDeque<>();
    private Order firstStep;
    private String planReason = "";

    public DecisionMaker(Advisor advisor, Journal journal) {
        this.advisor = advisor;
        this.journal = journal;
    }

    public void reset() {
        situation = "";
        tried.clear();
        failedFirst.clear();
        attempts = 0;
        pauseUntilMs = 0L;
        abandonPlan();
    }

    /** Deja el plan en curso (murio, o llego una orden de un jugador). */
    public void abandonPlan() {
        if (pending != null) pending.cancel(true);
        pending = null;
        plan.clear();
        firstStep = null;
    }

    /** Por que el modelo eligio el plan en curso. */
    public String planReason() {
        return planReason;
    }

    public String situation() {
        return situation;
    }

    /** Ordenes de un jugador: ocupan el lugar del plan. */
    public void command(List<Order> orders) {
        reset();
        accept(orders, "me lo pidieron");
    }

    public boolean isThinking() {
        return pending != null;
    }

    public boolean hasPlan() {
        return !plan.isEmpty();
    }

    public Order nextStep() {
        return plan.poll();
    }

    /** Un paso del plan termino. Devuelve true si el plan quedo completo y salio bien. */
    public boolean stepDone(Order step, SkillResult r, long nowMs) {
        if (firstStep == null) return false;
        lastActiveMs = nowMs;
        if (!r.isOk()) {
            note(step + " -> fallo: " + r.reason());
            plan.clear();
            firstStep = null;
            return false;
        }
        if (!plan.isEmpty()) return false;
        note(firstStep + " -> se hizo, pero la situacion volvio");
        firstStep = null;
        return true;
    }

    private void note(String t) {
        tried.add(t);
        while (tried.size() > 6) tried.remove(0);
        if (firstStep != null) failedFirst.add(firstStep);
    }

    /**
     * Llamar en cada tick mientras las reglas no tengan respuesta. Devuelve null mientras el modelo piensa,
     * o una orden inmediata si hay que cubrirse hasta poder preguntar de nuevo.
     */
    public Order consult(RuleResult r, WorldState s, Memory m) {
        if (!r.situation().equals(situation) || s.nowMs - lastActiveMs > FORGET_MS) {
            reset();
            situation = r.situation();
        }
        lastActiveMs = s.nowMs;
        if (pending == null) {
            if (s.nowMs < pauseUntilMs) return null;
            if (attempts >= MAX_ATTEMPTS) {
                journal.log("DECISION", situation + ": " + attempts + " intentos sin resolver; me refugio y vuelvo a preguntar en 60s");
                attempts = 0;
                failedFirst.clear();
                pauseUntilMs = s.nowMs + RETRY_AFTER_MS;
                return safeOrder(s, m);
            }
            attempts++;
            pendingOptions = r.options();
            journal.log("CONSULTA", situation + " (intento " + attempts + "): " + r.reason());
            askedMs = s.nowMs;
            pending = advisor.ask(new Advisor.Question(situation, r.reason(), s, m, r.options(), List.copyOf(tried)));
            return null;
        }
        Advisor.Advice a;
        if (!pending.isDone()) {
            if (s.nowMs - askedMs < ANSWER_LIMIT_MS) return null;
            pending.cancel(true);
            a = Advisor.Advice.failed("tardo mas de " + ANSWER_LIMIT_MS / 1000 + "s");
        } else {
            try {
                a = pending.join();
            } catch (RuntimeException e) {
                a = Advisor.Advice.failed(String.valueOf(e.getMessage()));
            }
        }
        pending = null;
        if (!a.error().isEmpty()) {
            Order best = bestOption(s, m);
            journal.log("DECISION", situation + ": el modelo no respondio (" + a.error() + "); uso " + best);
            accept(List.of(best), "");
            return null;
        }
        String no = PlanValidator.reject(a.plan(), s, m, failedFirst);
        if (no != null) {
            journal.log("DECISION", situation + ": rechazado -> " + no);
            tried.add("rechazado: " + no);
            return null; // el proximo tick vuelve a preguntar, con el motivo
        }
        journal.log("DECISION", situation + ": " + a.plan() + " porque " + a.why());
        accept(a.plan(), a.why());
        return null;
    }

    private void accept(List<Order> orders, String why) {
        planReason = why;
        plan.clear();
        plan.addAll(orders);
        firstStep = orders.get(0);
    }

    private Order bestOption(WorldState s, Memory m) {
        Option best = null;
        for (Option o : pendingOptions) {
            if (PlanValidator.reject(List.of(o.order()), s, m, failedFirst) != null) continue;
            if (best == null || o.score() > best.score()) best = o;
        }
        return best != null ? best.order() : safeOrder(s, m);
    }

    /** Refugio, salvo en el campamento (ahi no se cava). */
    private static Order safeOrder(WorldState s, Memory m) {
        boolean camp = s.distTo(m.targetX(), m.targetZ()) < Travel.CAMP_NO_BREAK;
        return camp ? Order.waitSeconds(30) : Order.of(Order.Type.REFUGIO);
    }
}
