package com.localai.baritoneai.core;

import java.util.ArrayList;
import java.util.List;

/** Viaje de punta a punta: una meta, desvios cuando se traba y un motivo claro si no hay salida. */
public class Travel implements Skill {
    static final int CAMP_NO_BREAK = 64;
    private static final String[] STEPS = {
            "desvio a la izquierda", "desvio a la derecha", "romper bloques", "rodeo largo rompiendo"};

    private final Order order;
    private final Body body;
    private final Memory mem;
    private final Journal journal;
    private final int arrival;
    private final TravelMonitor monitor = new TravelMonitor();
    private final List<int[]> waypoints = new ArrayList<>();
    private int[] leg;
    private boolean legIsGoal;
    private int step = 0;
    private boolean breaking;
    private double distAtStuck = Double.MAX_VALUE;
    private boolean started;
    private long lastTickMs;

    public Travel(Order order, Body body, Memory mem, Journal journal, int arrival) {
        this.order = order;
        this.body = body;
        this.mem = mem;
        this.journal = journal;
        this.arrival = arrival;
        this.breaking = order.type() == Order.Type.VIAJAR_ROMPIENDO;
    }

    @Override
    public String cannotStart(WorldState s) {
        return null;
    }

    @Override
    public void start(WorldState s) {
        if (started && leg != null) { // vuelve de la noche, la caza o una cama
            resume(s);
            return;
        }
        if (!started) {
            started = true;
            waypoints.addAll(RoutePlanner.waypoints(s.x, s.z, order.x(), order.z(), order.arg()));
        }
        nextLeg(s);
    }

    @Override
    public void resume(WorldState s) {
        if (leg == null) {
            nextLeg(s);
            return;
        }
        command(s);
        monitor.skip(s.nowMs - lastTickMs);
    }

    private void nextLeg(WorldState s) {
        while (waypoints.size() > 1 && s.distTo(waypoints.get(0)[0], waypoints.get(0)[1]) < 12) waypoints.remove(0);
        int[] target = waypoints.get(0);
        int[] around = RoutePlanner.avoid(s.x, s.z, target[0], target[1], mem.saved.dangers);
        if (around != null) {
            journal.log("VIAJE", "Rodeo una zona de muerte por (" + around[0] + "," + around[1] + ")");
            leg = around;
            legIsGoal = false;
        } else {
            leg = target;
            legIsGoal = waypoints.size() == 1;
        }
        issue(s);
    }

    private void issue(WorldState s) {
        command(s);
        monitor.restart(s.nowMs, s.distTo(leg[0], leg[1]));
    }

    private void command(WorldState s) {
        boolean nearCamp = Math.hypot(s.x - mem.targetX(), s.z - mem.targetZ()) < CAMP_NO_BREAK;
        body.travelTo(leg[0], leg[1], breaking && !nearCamp, !nearCamp);
    }

    @Override
    public SkillResult tick(WorldState s) {
        lastTickMs = s.nowMs;
        double goalDist = s.distTo(order.x(), order.z());
        if (goalDist <= arrival) {
            body.stop();
            return SkillResult.ok("llegue a " + order.x() + "," + order.z());
        }
        body.setSprint(maySprint(s));

        // Cerca del campamento no se rompe ni se pone nada, aunque la ruta haya empezado antes
        double campDist = Math.hypot(s.x - mem.targetX(), s.z - mem.targetZ());
        if (campDist < CAMP_NO_BREAK && !campMode) {
            campMode = true;
            issue(s);
        }
        if (step > 0 && distAtStuck - goalDist > 60) { // salio de la traba: volver a lo normal
            step = 0;
            breaking = order.type() == Order.Type.VIAJAR_ROMPIENDO;
            issue(s);
        }

        double legDist = s.distTo(leg[0], leg[1]);
        if (!legIsGoal && legDist < 12) {
            nextLeg(s);
            return SkillResult.RUNNING;
        }
        switch (monitor.check(s.nowMs, legDist, body.isPathing())) {
            case RETRY -> body.travelTo(leg[0], leg[1], breaking && campDist >= CAMP_NO_BREAK, campDist >= CAMP_NO_BREAK);
            case STUCK -> {
                if (step >= STEPS.length) {
                    body.stop();
                    return SkillResult.failed("trabado en " + s.bx() + "," + s.by() + "," + s.bz() + " a "
                            + Math.round(goalDist) + "m del destino; ya probe: " + String.join(", ", STEPS));
                }
                distAtStuck = Math.min(distAtStuck, goalDist);
                String what = STEPS[step];
                breaking = breaking || step >= 2;
                leg = switch (step) {
                    case 0 -> RoutePlanner.lateral(s.x, s.z, order.x(), order.z(), 10, -40);
                    case 1 -> RoutePlanner.lateral(s.x, s.z, order.x(), order.z(), 10, 40);
                    case 2 -> new int[]{order.x(), order.z()};
                    default -> RoutePlanner.lateral(s.x, s.z, order.x(), order.z(), -20, 120);
                };
                legIsGoal = step == 2;
                step++;
                journal.log("TRABA", "Sin avanzar en " + s.bx() + "," + s.by() + "," + s.bz() + "; pruebo " + what);
                issue(s);
            }
            default -> { }
        }
        return SkillResult.RUNNING;
    }

    private boolean campMode = false;

    /** Caminar no gasta hambre y correr si: solo se corre con peligro cerca o con comida de sobra. */
    static boolean maySprint(WorldState s) {
        return s.threatWithin(20) || (s.food >= 18 && s.foodItems >= 4);
    }

    @Override
    public void cancel() {
        body.stop();
    }

    @Override
    public long timeoutMs() {
        return 40L * 60_000L;
    }
}
