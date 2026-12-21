package com.localai.baritoneai.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** Mundo simulado: es el cuerpo, la fabrica de habilidades, el modelo falso y el diario a la vez. */
class SimWorld implements Body, Skill.Factory, Journal {
    static final long TICK_MS = 250L;
    static final double WALK = 4.3;
    static final double RUN = 5.6;

    static final class Hostile {
        final int id;
        final Threat.Kind kind;
        double x;
        double z;
        /** false = nunca tiene linea de vision (o ya la perdio). */
        boolean sees = true;
        /** Si es arquero, le saca vida cada 2 s mientras lo vea. */
        boolean shoots;
        int hitsToDie = 8;

        Hostile(int id, Threat.Kind kind, double x, double z) {
            this.id = id;
            this.kind = kind;
            this.x = x;
            this.z = z;
        }
    }

    /** Rectangulo que no se puede atravesar (salvo rompiendo, si es rompible). */
    record Wall(double x1, double x2, double z1, double z2, boolean breakable) {
        boolean contains(double x, double z) {
            return x >= x1 && x <= x2 && z >= z1 && z <= z2;
        }
    }

    final Memory mem = new Memory();
    final List<String> journal = new ArrayList<>();
    final List<Advisor.Question> questions = new ArrayList<>();
    final List<Order> created = new ArrayList<>();
    final List<Reaction.Kind> reactions = new ArrayList<>();
    final List<Hostile> hostiles = new ArrayList<>();
    final List<Wall> walls = new ArrayList<>();
    List<Animal> animals = new ArrayList<>();
    final Set<Order.Type> failing = EnumSet.noneOf(Order.Type.class);
    /** Respuesta del modelo falso. Por defecto, la primera opcion. */
    Function<Advisor.Question, CompletableFuture<Advisor.Advice>> brain =
            q -> answer(q.options().get(0).order());
    Consumer<Order> onSkillDone = o -> {};

    long nowMs = 1_000L;
    double timeOfDay = 1000;
    double x;
    double z;
    float hp = 20;
    int food = 20;
    int foodItems = 16;
    int swordTier = -1;
    int pickTier = 1;
    int blocks = 32;
    boolean bedItem;
    Pos bed;
    boolean alive = true;
    double walked;

    private int[] target;
    private boolean breaking;
    private boolean sprintAllowed;
    private boolean reacting;
    private double hunger;
    private long lastHurtMs = Long.MIN_VALUE / 2;
    private long lastShotMs;
    private int eatTicks;
    private int nextId = 1;

    final Agent agent = new Agent(this, this, mem,
            q -> {
                questions.add(q);
                return brain.apply(q);
            }, this);

    static CompletableFuture<Advisor.Advice> answer(Order... plan) {
        return CompletableFuture.completedFuture(new Advisor.Advice(List.of(plan), "prueba", ""));
    }

    Hostile spawn(Threat.Kind kind, double hx, double hz) {
        Hostile h = new Hostile(nextId++, kind, hx, hz);
        hostiles.add(h);
        return h;
    }

    WorldState snapshot() {
        WorldState s = new WorldState();
        s.nowMs = nowMs;
        s.alive = alive;
        s.x = x;
        s.z = z;
        s.hp = hp;
        s.recentlyHurt = nowMs - lastHurtMs < 3000;
        s.food = food;
        s.foodItems = foodItems;
        s.swordTier = swordTier;
        s.pickTier = pickTier;
        s.blocks = blocks;
        s.bedItem = bedItem;
        s.bed = bed;
        s.timeOfDay = (long) timeOfDay;
        s.canSleep = Rules.isNight(Math.floorMod((long) timeOfDay, 24_000L));
        s.animals = List.copyOf(animals);
        List<Threat> t = new ArrayList<>();
        for (Hostile h : hostiles) {
            double d = Math.hypot(h.x - x, h.z - z);
            if (d < 48) t.add(new Threat(h.id, h.kind.name().toLowerCase(), h.kind, h.x, 70, h.z, d, h.sees));
        }
        s.threats = t;
        return s;
    }

    void step() {
        agent.tick(snapshot());
        nowMs += TICK_MS;
        timeOfDay += 20.0 * TICK_MS / 1000.0;
        if (!alive) return;
        if (!reacting && target != null) {
            move(target[0], target[1], sprintAllowed ? RUN : WALK, breaking);
        }
        for (Hostile h : hostiles) {
            if (h.shoots && h.sees && Math.hypot(h.x - x, h.z - z) < 16 && nowMs - lastShotMs >= 2000) {
                lastShotMs = nowMs;
                lastHurtMs = nowMs;
                hp -= 2;
            }
        }
    }

    private void move(double tx, double tz, double speed, boolean canBreak) {
        double l = Math.hypot(tx - x, tz - z);
        if (l < 0.5) return;
        double len = Math.min(l, speed * TICK_MS / 1000.0);
        double nx = x + (tx - x) / l * len;
        double nz = z + (tz - z) / l * len;
        // Si choca, se desliza por un eje, como haria el pathfinder pegado a una pared
        if (blocked(nx, nz, canBreak)) {
            if (!blocked(nx, z, canBreak)) nz = z;
            else if (!blocked(x, nz, canBreak)) nx = x;
            else return;
        }
        double moved = Math.hypot(nx - x, nz - z);
        walked += moved;
        x = nx;
        z = nz;
        if (speed >= RUN) {
            hunger += moved;
            while (hunger >= 40) {
                hunger -= 40;
                if (food > 0) food--;
            }
        }
    }

    private boolean blocked(double px, double pz, boolean canBreak) {
        for (Wall w : walls) {
            if (w.contains(px, pz) && !(canBreak && w.breakable())) return true;
        }
        return false;
    }

    /** Avanza hasta que se cumpla la condicion o pase el tiempo simulado. Devuelve si se cumplio. */
    boolean runUntil(BooleanSupplier done, long maxSimMs) {
        long end = nowMs + maxSimMs;
        while (nowMs < end) {
            if (done.getAsBoolean()) return true;
            step();
        }
        return done.getAsBoolean();
    }

    void run(long simMs) {
        runUntil(() -> false, simMs);
    }

    boolean arrived() {
        return Math.hypot(mem.targetX() - x, mem.targetZ() - z) <= mem.arrivalRadius;
    }

    /** Muere donde esta, pasa un rato muerto y reaparece en (0,0). */
    void dieAndRespawn(String cause) {
        agent.onDeath(snapshot(), cause);
        alive = false;
        run(2000);
        alive = true;
        x = 0;
        z = 0;
        hp = 20;
        food = 20;
    }

    long count(String tag) {
        return journal.stream().filter(l -> l.startsWith(tag + " ")).count();
    }

    boolean logged(String fragment) {
        return journal.stream().anyMatch(l -> l.contains(fragment));
    }

    // --- Journal ---

    @Override
    public void log(String tag, String text) {
        journal.add(tag + " " + text);
    }

    // --- Body ---

    @Override
    public void travelTo(int tx, int tz, boolean breakBlocks, boolean placeBlocks) {
        target = new int[]{tx, tz};
        breaking = breakBlocks;
    }

    @Override
    public void setSprint(boolean allowed) {
        sprintAllowed = allowed;
    }

    @Override
    public void stop() {
        target = null;
    }

    @Override
    public boolean isPathing() {
        return target != null && Math.hypot(target[0] - x, target[1] - z) >= 0.5;
    }

    @Override
    public void react(Reaction r, WorldState s) {
        reacting = true;
        if (reactions.isEmpty() || reactions.get(reactions.size() - 1) != r.kind()) reactions.add(r.kind());
        switch (r.kind()) {
            case FLEE -> move(r.x(), r.z(), RUN, false);
            case COVER -> {
                move(r.x(), r.z(), RUN, false);
                // A los 14 m encontro donde taparse: el arquero lo pierde de vista
                for (Hostile h : hostiles) {
                    if (h.id == r.threat().id() && Math.hypot(h.x - x, h.z - z) > 14) h.sees = false;
                }
            }
            case FIGHT -> hostiles.removeIf(h -> h.id == r.threat().id() && --h.hitsToDie <= 0);
            case EAT -> {
                if (++eatTicks >= 6) {
                    eatTicks = 0;
                    foodItems--;
                    food = Math.min(20, food + 6);
                }
            }
            default -> { }
        }
    }

    @Override
    public void endReaction() {
        reacting = false;
    }

    // --- Habilidades ---

    @Override
    public Skill create(Order o) {
        created.add(o);
        if (o.isTravel()) {
            boolean goal = o.x() == mem.targetX() && o.z() == mem.targetZ();
            return new Travel(o, this, mem, this, goal ? mem.arrivalRadius : 8);
        }
        return new Fake(o);
    }

    /** Habilidad de mentira: tarda un poco y termina OK (o falla si el test lo pide). */
    private final class Fake implements Skill {
        private final Order order;
        private int ticks;

        Fake(Order order) {
            this.order = order;
        }

        @Override
        public String cannotStart(WorldState s) {
            return null;
        }

        @Override
        public void start(WorldState s) {
            target = null;
        }

        @Override
        public SkillResult tick(WorldState s) {
            ticks++;
            boolean done = switch (order.type()) {
                case REFUGIO -> failing.contains(Order.Type.REFUGIO) || ticks >= 8 && !Rules.isNight(Math.floorMod(s.timeOfDay, 24_000L));
                case ESPERAR -> ticks * TICK_MS >= order.x() * 1000L;
                default -> ticks >= 8;
            };
            if (!done) return SkillResult.RUNNING;
            if (failing.contains(order.type())) return SkillResult.failed("fallo de prueba");
            switch (order.type()) {
                case CAZAR -> foodItems += 4;
                case DORMIR -> timeOfDay = (Math.floor(timeOfDay / 24_000) + 1) * 24_000;
                case MARCAR_CAMA -> {
                    mem.saved.checkpointX = bed.x();
                    mem.saved.checkpointZ = bed.z();
                }
                default -> { }
            }
            onSkillDone.accept(order);
            return SkillResult.ok("");
        }

        @Override
        public void cancel() { }

        @Override
        public long timeoutMs() {
            return 20 * 60_000L;
        }
    }
}
