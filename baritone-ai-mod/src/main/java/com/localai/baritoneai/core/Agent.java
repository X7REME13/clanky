package com.localai.baritoneai.core;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * El bot: en cada tick, primero seguridad; si no hay peligro sigue la habilidad activa; si no hay ninguna,
 * pide la siguiente a las reglas y, si las reglas no tienen respuesta, al modelo.
 */
public class Agent {
    /** Tiempo sin peligro antes de devolverle el cuerpo a la mision. */
    static final long CALM_MS = 1000L;
    /** La misma orden terminando tantas veces en un minuto = las reglas estan en un bucle. */
    static final int LOOP_LIMIT = 4;

    /** Un viaje pedido por el modelo como parte de un plan no lo cortan las reglas, pero dura como mucho esto. */
    static final long PLAN_TRAVEL_MS = 180_000L;

    private record Finished(Order order, long ms) {}

    static final double PLAN_MIN_PROGRESS = 10.0;

    private final Body body;
    private final Skill.Factory skills;
    private final Memory mem;
    private final Journal journal;
    private final Rules rules = new Rules();
    private final ThreatAssessor safety = new ThreatAssessor();
    private final DecisionMaker decisions;
    private AgentListener listener = AgentListener.NONE;

    private Skill skill;
    private Order order;
    private boolean fromPlan;
    private boolean planYields;
    /** El viaje al destino se conserva entre interrupciones (noche, comida, camas) para no recalcular la ruta. */
    private Skill mainTravel;
    private Order mainTravelOrder;
    private long lastReviewMs;
    private long skillStartMs;
    private double skillStartDist;
    private long suspendedAtMs;
    private boolean suspended;
    private Reaction reaction = Reaction.NONE;
    private long lastDangerMs;
    private String lastReactionKey = "";
    private long lastReactionLogMs = Long.MIN_VALUE / 2;
    private final Deque<Finished> finished = new ArrayDeque<>();
    private boolean dead = true; // hasta el primer tick vivo
    private double lifeStartDist;
    private double lifeBestDist;

    public Agent(Body body, Skill.Factory skills, Memory mem, Advisor advisor, Journal journal) {
        this.body = body;
        this.skills = skills;
        this.mem = mem;
        this.journal = journal;
        this.decisions = new DecisionMaker(advisor, journal);
    }

    public void setListener(AgentListener listener) {
        this.listener = listener;
    }

    public Memory memory() { return mem; }
    public Order currentOrder() { return order; }
    public Reaction currentReaction() { return reaction; }
    public boolean isThinking() { return decisions.isThinking(); }

    public String describe() {
        if (reaction.active()) return "reaccionando: " + reaction.why();
        if (order != null) return order.toString();
        return decisions.isThinking() ? "pensando" : "eligiendo";
    }

    /** Devuelve true una sola vez, al llegar al destino. */
    public boolean pollArrival(WorldState s) {
        if (mem.saved.arrived || s.distTo(mem.targetX(), mem.targetZ()) > mem.arrivalRadius) return false;
        mem.saved.arrived = true;
        return true;
    }

    /** Orden de un jugador autorizado: cambia el destino o pausa, y la mision se adapta. */
    public void setTarget(int x, int z) {
        mem.saved.targetX = x;
        mem.saved.targetZ = z;
        mem.saved.paused = false;
        mem.pausedUntilMs = 0L;
        mem.saved.arrived = false;
        mem.saved.routes.clear(); // las estadisticas eran de otro viaje
        replan("nuevo destino " + x + "," + z);
    }

    /**
     * Tareas pedidas por un jugador: se hacen ya, y despues sigue con lo suyo (o en pausa, si estaba en pausa).
     * Seguridad sigue mandando. Devuelve null si las acepta, o el motivo por el que no.
     */
    public String command(List<Order> orders, WorldState s) {
        String no = PlanValidator.reject(orders, s, mem, List.of());
        if (no != null) return no;
        journal.log("MISION", "me pidieron " + orders);
        stopAll();
        decisions.command(orders);
        planYields = false;
        return null;
    }

    /** Como command, pero las reglas (noche, hambre, tormenta) lo cortan si hace falta. */
    public String adventure(List<Order> orders, WorldState s) {
        String no = PlanValidator.reject(orders, s, mem, List.of());
        if (no != null) return no;
        stopAll();
        decisions.command(orders);
        planYields = true;
        return null;
    }

    public boolean isRunningPlan() {
        return decisions.hasPlan() || (order != null && fromPlan);
    }

    /** Sin nada que hacer: libre, o esperando porque las reglas no tienen nada mejor. */
    public boolean isIdle() {
        return !isRunningPlan() && !decisions.isThinking() && !reaction.active()
                && (order == null || order.type() == Order.Type.ESPERAR);
    }

    /** Las reglas tienen algo mas importante que la aventura. */
    private boolean rulesNeedMe(WorldState s) {
        RuleResult r = rules.next(s, mem);
        return !r.isResolved() || r.order().type() != Order.Type.ESPERAR;
    }

    /** Pausa pedida por chat: se vence sola. */
    public void pauseFor(long nowMs, long ms) {
        mem.pausedUntilMs = nowMs + ms;
        replan("pausa pedida por " + ms / 60_000 + " min");
    }

    public void setPaused(boolean paused) {
        mem.saved.paused = paused;
        mem.pausedUntilMs = 0L;
        replan(paused ? "pausa pedida" : "sigo");
    }

    public void replan(String why) {
        journal.log("MISION", why);
        mem.route = "";
        mem.travelStuck = null;
        lifeStartDist = -1;
        stopAll();
        decisions.reset();
    }

    public void stopAll() {
        if (skill != null) skill.cancel();
        skill = null;
        order = null;
        mainTravel = null;
        mainTravelOrder = null;
        suspended = false;
        if (reaction.active()) body.endReaction();
        reaction = Reaction.NONE;
        safety.reset();
        body.stop();
    }

    public void onDeath(WorldState s, String cause) {
        if (dead) return;
        dead = true;
        double gained = lifeStartDist < 0 ? 0 : lifeStartDist - lifeBestDist;
        journal.log("VIDA_RESUMEN", "duro=" + (s.nowMs - mem.lifeStartMs) / 1000 + "s gano=" + Math.round(gained)
                + "m ruta=" + (mem.route.isEmpty() ? "ninguna" : mem.route) + " haciendo=" + describe() + " causa=" + cause);
        mem.addDanger(s.bx(), s.bz(), cause);
        closeRoute(gained, true);
        stopAll();
        decisions.reset();
    }

    private void closeRoute(double gained, boolean died) {
        if (mem.route.isEmpty()) return;
        Memory.RouteStats st = mem.saved.routes.computeIfAbsent(mem.route, k -> new Memory.RouteStats());
        st.attempts++;
        st.meters += gained;
        if (died) st.deaths++;
    }

    public void tick(WorldState s) {
        if (!s.alive) {
            onDeath(s, "desconocida");
            return;
        }
        double dist = s.distTo(mem.targetX(), mem.targetZ());
        if (dead) {
            dead = false;
            finished.clear();
            mem.startLife(s.nowMs);
            lifeStartDist = -1;
            journal.log("MISION", "Nueva vida en " + s.bx() + "," + s.by() + "," + s.bz() + "; faltan " + Math.round(dist) + "m");
        }
        if (lifeStartDist < 0) {
            lifeStartDist = dist;
            lifeBestDist = dist;
        }
        lifeBestDist = Math.min(lifeBestDist, dist);

        if (tickSafety(s)) return;
        if (skill != null) tickSkill(s);
        if (skill == null) choose(s);
    }

    /** true = la seguridad tiene el cuerpo en este tick. */
    private boolean tickSafety(WorldState s) {
        Reaction r = safety.assess(s, mem.targetX(), mem.targetZ());
        if (r.active()) {
            lastDangerMs = s.nowMs;
            if (!reaction.active() && skill != null && !suspended) {
                suspended = true;
                suspendedAtMs = s.nowMs;
                skill.cancel();
            }
            String key = r.kind() + (r.threat() == null ? "" : ":" + r.threat().id());
            if (!key.equals(lastReactionKey) || s.nowMs - lastReactionLogMs > 10_000L) {
                journal.log("REFLEJO", r.kind() + " " + r.why() + " (hp=" + Math.round(s.hp) + ")");
                listener.onReaction(r);
                lastReactionKey = key;
                lastReactionLogMs = s.nowMs;
            }
            if (reaction.active() && reaction.kind() != r.kind()) body.endReaction();
            reaction = r;
            body.react(r, s);
            return true;
        }
        if (reaction.active()) {
            boolean quick = reaction.kind() == Reaction.Kind.EAT;
            if (!quick && s.nowMs - lastDangerMs < CALM_MS) {
                return true;
            }
            body.endReaction();
            reaction = Reaction.NONE;
        }
        if (suspended) {
            suspended = false;
            skillStartMs += s.nowMs - suspendedAtMs; // el peligro no le come el tiempo a la tarea
            skill.resume(s);
        }
        return false;
    }

    private void tickSkill(WorldState s) {
        if (order.isTravel()) {
            if (fromPlan && s.nowMs - skillStartMs > PLAN_TRAVEL_MS) {
                double gained = skillStartDist - s.distTo(order.x(), order.z());
                finish(s, gained >= PLAN_MIN_PROGRESS ? SkillResult.ok("avance " + Math.round(gained) + "m, reviso como sigo")
                        : SkillResult.failed("en 3 minutos no me acerque"));
                return;
            }
            if (fromPlan && planYields && s.nowMs - lastReviewMs >= 1000L) {
                lastReviewMs = s.nowMs;
                if (rulesNeedMe(s)) {
                    finish(s, SkillResult.failed("primero tengo que cuidarme"));
                    return;
                }
            }
            if (!fromPlan && s.nowMs - lastReviewMs >= 1000L) {
                lastReviewMs = s.nowMs;
                RuleResult r = rules.next(s, mem);
                if (!r.isResolved() || !r.order().isTravel()) {
                    journal.log("PAUSA", "Freno el viaje: " + r.reason());
                    skill.cancel();
                    skill = null;
                    order = null;
                    return; // choose() corre en este mismo tick
                }
            }
        }
        SkillResult r = s.nowMs - skillStartMs > skill.timeoutMs()
                ? SkillResult.failed("se acabo el tiempo") : skill.tick(s);
        if (!r.running()) finish(s, r);
    }

    private void finish(WorldState s, SkillResult r) {
        Order done = order;
        listener.onFinish(done, r);
        if (skill == mainTravel) mainTravel = null;
        skill.cancel();
        skill = null;
        order = null;
        if (done.type() != Order.Type.ESPERAR) {
            journal.log(r.isOk() ? "HECHO" : "FALLO", done + (r.reason().isEmpty() ? "" : ": " + r.reason()));
        }
        // Cazar varias veces seguidas con exito no es un bucle
        if (!(r.isOk() && done.type() == Order.Type.CAZAR)) finished.addLast(new Finished(done, s.nowMs));
        boolean plan = fromPlan;
        if (plan && decisions.stepDone(done, r, s.nowMs)) {
            mem.travelStuck = null; // el modelo encontro una salida
        }
        if (r.isOk()) {
            mem.succeed(done.type());
        } else {
            mem.fail(done.type(), s.nowMs, r.reason());
            if (done.isTravel() && !plan) mem.travelStuck = r.reason();
        }
        if (done.type() == Order.Type.TUMBA) mem.graveTried = true;
    }

    private void choose(WorldState s) {
        if (decisions.hasPlan() && planYields && rulesNeedMe(s)) decisions.abandonPlan();
        if (decisions.hasPlan()) {
            begin(decisions.nextStep(), true, decisions.planReason(), s);
            return;
        }
        RuleResult r = rules.next(s, mem);
        if (r.isResolved() && looping(r.order(), s.nowMs)) {
            r = RuleResult.unresolved("BUCLE", "las reglas repiten " + r.order() + " y no cambia nada",
                    java.util.List.of(new Option(Order.of(Order.Type.REFUGIO), "esperar a salvo", 0.3),
                            new Option(Order.travel(mem.targetX(), mem.targetZ(), RoutePlanner.LEFT), "irme de aca", 0.4)));
        }
        if (!r.isResolved()) planYields = false; // lo que decida ahora el modelo es para salir del problema
        Order o = r.isResolved() ? r.order() : decisions.consult(r, s, mem);
        if (o != null) begin(o, false, r.isResolved() ? r.reason() : "todavia no encuentro la salida", s);
    }

    private boolean looping(Order o, long now) {
        while (!finished.isEmpty() && now - finished.peekFirst().ms() > 60_000L) finished.removeFirst();
        if (o.type() == Order.Type.ESPERAR) return false;
        int n = 0;
        for (Finished f : finished) if (f.order().equals(o)) n++;
        return n >= LOOP_LIMIT;
    }

    private void begin(Order o, boolean plan, String why, WorldState s) {
        listener.onStart(o, plan, why);
        boolean routeChoice = plan && o.type() == Order.Type.VIAJAR && mem.route.isEmpty()
                && decisions.situation().equals("RUTA");
        if (routeChoice) {
            // Eligio la ruta del viaje: desde aca es el viaje normal, que las reglas pueden pausar
            mem.route = o.arg().isEmpty() ? RoutePlanner.DIRECT : o.arg();
            if (o.x() == mem.targetX() && o.z() == mem.targetZ()) {
                decisions.abandonPlan();
                plan = false;
                o = Order.travel(o.x(), o.z(), mem.route);
            }
        }
        order = o;
        fromPlan = plan;
        if (!plan && o.type() == Order.Type.VIAJAR) {
            if (mainTravel == null || !o.equals(mainTravelOrder)) {
                mainTravel = skills.create(o);
                mainTravelOrder = o;
            }
            skill = mainTravel;
        } else {
            skill = skills.create(o);
        }
        skillStartMs = s.nowMs;
        skillStartDist = s.distTo(o.x(), o.z());
        if (o.isTravel() && !o.arg().isEmpty()) mem.route = o.arg();
        if (o.type() != Order.Type.ESPERAR) journal.log("ORDEN", (plan ? "[modelo] " : "[regla] ") + o);
        String no = skill.cannotStart(s);
        if (no != null) {
            finish(s, SkillResult.failed(no));
            return;
        }
        skill.start(s);
    }
}
