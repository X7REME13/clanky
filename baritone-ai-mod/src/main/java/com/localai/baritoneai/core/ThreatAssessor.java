package com.localai.baritoneai.core;

/**
 * Seguridad: decide en cada tick si hay que dejar todo y reaccionar. Nunca espera al modelo.
 * Orden: ahogo/lava, creeper, arqueros, cuerpo a cuerpo, comer.
 */
public class ThreatAssessor {
    public static final double CREEPER_START = 7.0;
    public static final double CREEPER_END = 12.0;
    public static final double ARCHER_RANGE = 16.0;
    public static final double MELEE_REACH = 3.6;
    public static final int EAT_AT = 14;
    /** Tras tanto tiempo cubierto sin que pase nada, se retoma la mision. */
    static final long COVER_HOLD_MS = 4000L;

    private boolean fleeingCreeper = false;
    private long lastShotAtMs = Long.MIN_VALUE / 2;

    public void reset() {
        fleeingCreeper = false;
        lastShotAtMs = Long.MIN_VALUE / 2;
    }

    public Reaction assess(WorldState s, double goalX, double goalZ) {
        if (s.riding) return Reaction.NONE; // en el barco lo mas seguro es seguir remando
        if (s.sleeping) return Reaction.NONE;
        if (s.inLava || s.lowAir) {
            return new Reaction(Reaction.Kind.SWIM_UP, null, 0, 0, s.inLava ? "lava" : "sin aire");
        }

        Threat creeper = null;
        Threat archer = null;
        Threat melee = null;
        int meleeClose = 0;
        int othersClose = 0;
        int archersSeeing = 0;
        for (Threat t : s.threats) {
            if (!t.seesMe()) continue; // detras de una pared no es urgente (y no lo saca del refugio)
            switch (t.kind()) {
                case CREEPER -> { if (creeper == null || t.dist() < creeper.dist()) creeper = t; }
                case ARCHER -> {
                    if (t.dist() < ARCHER_RANGE) {
                        archersSeeing++;
                        if (archer == null || t.dist() < archer.dist()) archer = t;
                    }
                }
                case MELEE -> {
                    if (melee == null || t.dist() < melee.dist()) melee = t;
                    if (t.dist() < 6) meleeClose++;
                }
            }
            if (t.dist() < 8) othersClose++;
        }

        fleeingCreeper = creeper != null && creeper.dist() < (fleeingCreeper ? CREEPER_END : CREEPER_START);
        if (fleeingCreeper) {
            return flee(s, creeper, 14, goalX, goalZ, "creeper a " + Math.round(creeper.dist()) + "m");
        }

        boolean armed = s.swordTier >= 0;
        if (archer != null) {
            boolean alone = archersSeeing == 1 && othersClose <= 1;
            boolean canFight = armed && alone
                    && ((s.hp >= 14 && archer.dist() <= 6) || (s.shield && s.hp >= 12 && archer.dist() <= 10));
            if (canFight || archer.dist() <= MELEE_REACH) {
                return new Reaction(Reaction.Kind.FIGHT, archer, 0, 0, "peleo con " + archer.name());
            }
            if (s.recentlyHurt || s.hp < 12) {
                lastShotAtMs = s.nowMs;
                return cover(s, archer);
            }
        }
        if (melee != null && melee.dist() <= 6) {
            boolean outmatched = s.hp < 8 || (!armed && meleeClose >= 2) || meleeClose >= 4;
            if (outmatched) {
                return flee(s, melee, 18, goalX, goalZ, "no me conviene pelear con " + melee.name());
            }
            if (melee.dist() <= MELEE_REACH) {
                return new Reaction(Reaction.Kind.FIGHT, melee, 0, 0, "peleo con " + melee.name());
            }
        }

        boolean hungry = s.food <= EAT_AT || (s.hp < 14 && s.food < 20);
        if (s.foodItems > 0 && hungry && (!s.threatWithin(6) || s.hp < 8)) {
            return new Reaction(Reaction.Kind.EAT, null, 0, 0, "hambre " + s.food + "/20");
        }

        // Ya nadie lo ve pero le tiraron recien: aguantar un poco a cubierto
        if (s.nowMs - lastShotAtMs < COVER_HOLD_MS) {
            for (Threat t : s.threats) {
                if (t.kind() == Threat.Kind.ARCHER && t.dist() < ARCHER_RANGE) return cover(s, t);
            }
        }
        return Reaction.NONE;
    }

    private static Reaction cover(WorldState s, Threat archer) {
        int[] p = escapePoint(s.x, s.z, archer.x(), archer.z(), 20);
        return new Reaction(Reaction.Kind.COVER, archer, p[0], p[1], archer.name() + " a " + Math.round(archer.dist()) + "m");
    }

    private static Reaction flee(WorldState s, Threat t, int dist, double goalX, double goalZ, String why) {
        int[] p = escapeTowardGoal(s.x, s.z, t.x(), t.z(), goalX, goalZ, dist);
        return new Reaction(Reaction.Kind.FLEE, t, p[0], p[1], why);
    }

    /** Punto a dist bloques en direccion opuesta a la amenaza. */
    static int[] escapePoint(double px, double pz, double tx, double tz, double dist) {
        double vx = px - tx;
        double vz = pz - tz;
        double len = Math.hypot(vx, vz);
        if (len < 0.2) { vx = 1; vz = 0; len = 1; }
        return new int[]{(int) Math.round(px + vx / len * dist), (int) Math.round(pz + vz / len * dist)};
    }

    /** Escapa alejandose de la amenaza, inclinado hacia el destino si eso no lo acerca a ella. */
    static int[] escapeTowardGoal(double px, double pz, double tx, double tz, double gx, double gz, double dist) {
        double ax = px - tx;
        double az = pz - tz;
        double al = Math.hypot(ax, az);
        if (al < 0.2) return escapePoint(px, pz, tx, tz, dist);
        ax /= al;
        az /= al;
        double gl = Math.hypot(gx - px, gz - pz);
        if (gl > 1) {
            double dx = (gx - px) / gl;
            double dz = (gz - pz) / gl;
            if (ax * dx + az * dz > -0.5) { // el destino no queda del lado de la amenaza
                ax += dx * 0.7;
                az += dz * 0.7;
            } else {
                // La amenaza esta en el camino: escapar derecho hacia atras y volver seria un ida y vuelta
                // sin fin. Se abre hacia el costado donde ya esta, asi en cada intento queda mas lejos.
                double side = -ax * dz + az * dx >= 0 ? 0.7 : -0.7;
                ax += -dz * side;
                az += dx * side;
            }
            double l = Math.hypot(ax, az);
            ax /= l;
            az /= l;
        }
        return new int[]{(int) Math.round(px + ax * dist), (int) Math.round(pz + az * dist)};
    }
}
