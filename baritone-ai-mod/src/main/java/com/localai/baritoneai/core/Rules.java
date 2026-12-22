package com.localai.baritoneai.core;

import com.localai.baritoneai.core.Order.Type;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Reglas base de la mision, en orden de prioridad. Son puras: mismo estado, misma respuesta.
 * Cuando no alcanzan devuelven SIN RESPUESTA con las opciones, y decide el modelo.
 */
public class Rules {
    static final long PREP_MS = 10 * 60_000L;
    static final int FOOD_KIT = 8;
    static final int BLOCK_KIT = 16;
    /** Menos que esto no paga el tiempo de prender el horno. */
    static final int COOK_MIN = 3;
    /** Diferencia minima de puntaje para que las reglas elijan solas. */
    static final double TIE = 0.15;
    static final long DUSK = 11_800L;
    static final long SHELTER_FROM = 12_300L;
    static final long DAWN = 23_300L;

    public static boolean isNight(long tod) {
        return tod >= SHELTER_FROM && tod < DAWN;
    }

    public RuleResult next(WorldState s, Memory m) {
        if (m.saved.paused || s.nowMs < m.pausedUntilMs) return RuleResult.resolved(Order.waitSeconds(5), "me pidieron que pare");
        long tod = Math.floorMod(s.timeOfDay, 24_000L);
        double dist = s.distTo(m.targetX(), m.targetZ());

        if (!s.overworld) {
            return RuleResult.unresolved("OTRA_DIMENSION", "no estoy en el mundo normal y el destino queda alla",
                    List.of(new Option(Order.waitSeconds(30), "esperar", 0.1)));
        }
        boolean night = isNight(tod);
        boolean dusk = tod >= DUSK && tod < SHELTER_FROM;
        boolean badMoment = night || dusk || (m.waitOutRain && s.badWeather());
        if (dist <= m.arrivalRadius && (!m.adventure || badMoment)) return arrived(s, m);

        // A la vista del campamento conviene llegar, no cavar un refugio en terreno ajeno
        boolean camp = dist < Travel.CAMP_NO_BREAK;
        boolean almostThere = camp || (dist < 250 && dusk);
        if ((night || dusk) && !almostThere) {
            RuleResult r = night(s, m, night);
            if (r != null) return r;
        }

        boolean starving = s.food <= 6 && s.foodItems == 0;
        boolean takeCover = m.waitOutRain && s.badWeather() && !night && dist >= 250 && !starving;
        if (takeCover && s.thunder) {
            RuleResult r = weather(s, m);
            if (r != null) return r;
        }

        if (m.saved.grave != null && !m.graveTried && !night && s.hp >= 16
                && m.saved.grave.distXZ(s.x, s.z) <= 200 && !s.threatWithin(24)) {
            Memory.Danger d = m.dangerAt(m.saved.grave.x(), m.saved.grave.z());
            if (d == null || d.deaths < 2) return RuleResult.resolved(Order.of(Type.TUMBA), "mis cosas estan cerca");
        }
        if (s.craftable && !m.blocked(Type.CRAFTEAR, s.nowMs)) {
            return RuleResult.resolved(Order.of(Type.CRAFTEAR), "tengo materiales");
        }

        if (s.chest != null && s.freeSlots >= 3 && !camp && !s.threatWithin(16) && !m.blocked(Type.COFRE, s.nowMs)
                && s.chest.distXZ(s.x, s.z) <= 24) {
            return RuleResult.resolved(new Order(Type.COFRE, s.chest.x(), s.chest.z(), ""), "no es trampa");
        }

        boolean preparing = s.nowMs - m.lifeStartMs < PREP_MS;
        RuleResult food = food(s, m, preparing && !takeCover);
        if (food != null) return food;

        if (s.rawFood >= COOK_MIN && s.canFurnace && !camp && s.food > 6 && !s.threatWithin(16)) {
            if (s.fuel && !m.blocked(Type.COCINAR, s.nowMs)) {
                return RuleResult.resolved(Order.of(Type.COCINAR), "la carne cruda llena mucho menos");
            }
            if (!s.fuel && s.nearLog != null && !m.blocked(Type.MADERA, s.nowMs)) {
                return RuleResult.resolved(new Order(Type.MADERA, 0, 0, s.nearLog), "lena para cocinar");
            }
        }

        if (preparing && !camp) {
            if (s.pickTier < 0 && s.nearLog != null && !m.blocked(Type.MADERA, s.nowMs)) {
                return RuleResult.resolved(new Order(Type.MADERA, 0, 0, s.nearLog), "sin herramientas");
            }
            if (s.pickTier >= 0 && s.blocks < BLOCK_KIT && s.stoneNear && !m.blocked(Type.PIEDRA, s.nowMs)) {
                return RuleResult.resolved(Order.of(Type.PIEDRA), "me faltan bloques y herramientas de piedra");
            }
        }

        // Tocar una cama fija el punto de reaparicion tambien de dia: morir cuesta mucho menos
        if (s.bed != null && s.bed.distXZ(s.x, s.z) <= 24 && farFromCheckpoint(s.bed, m)
                && !s.threatWithin(12) && !m.blocked(Type.MARCAR_CAMA, s.nowMs)) {
            return RuleResult.resolved(Order.of(Type.MARCAR_CAMA), "nuevo punto de reaparicion");
        }
        if (takeCover) {
            RuleResult r = weather(s, m);
            if (r != null) return r;
        }
        if (m.saved.arrived && !(badMoment && dist < 250)) {
            return RuleResult.resolved(Order.waitSeconds(3), m.adventure ? "busco que hacer" : "espero que me pidan algo");
        }
        RuleResult boat = boat(s, m);
        return boat != null ? boat : travel(s, m);
    }

    /** Con lluvia o tormenta no se camina. null = no hay donde cubrirse: seguir es mejor que quedarse parado. */
    private RuleResult weather(WorldState s, Memory m) {
        if (s.canSleep && (s.bed != null || s.bedItem) && !m.blocked(Type.DORMIR, s.nowMs)) {
            return RuleResult.resolved(Order.of(Type.DORMIR), "hay tormenta y tengo cama");
        }
        if (m.blocked(Type.REFUGIO, s.nowMs)) return null;
        return RuleResult.resolved(Order.of(Type.REFUGIO), s.thunder
                ? "hay tormenta y aparecen mobs de dia" : "llueve y los mobs no se queman con el sol");
    }

    /** null = no hay agua grande adelante, o no hay forma de tener un barco. */
    private RuleResult boat(WorldState s, Memory m) {
        if (s.waterAhead == null || m.travelStuck != null || s.threatWithin(16) || m.blocked(Type.BARCO, s.nowMs)) return null;
        if (s.canBoat) return RuleResult.resolved(Order.of(Type.BARCO), "nadando tardo mucho mas");
        if (s.wood < 6 && s.nearLog != null && !m.blocked(Type.MADERA, s.nowMs)) {
            return RuleResult.resolved(new Order(Type.MADERA, 0, 0, s.nearLog), "necesito un barco para cruzar el agua");
        }
        return null;
    }

    static boolean farFromCheckpoint(Pos bed, Memory m) {
        return m.saved.checkpointX == null
                || Math.hypot(bed.x() - m.saved.checkpointX, bed.z() - m.saved.checkpointZ) > 150;
    }

    private RuleResult arrived(WorldState s, Memory m) {
        if (s.bed != null && s.canSleep && !m.blocked(Type.DORMIR, s.nowMs)) {
            return RuleResult.resolved(Order.of(Type.DORMIR), "llegue; duermo en el campamento");
        }
        if (s.bed != null && farFromCheckpoint(s.bed, m) && !m.blocked(Type.MARCAR_CAMA, s.nowMs)) {
            return RuleResult.resolved(Order.of(Type.MARCAR_CAMA), "llegue; reaparezco en el campamento");
        }
        return RuleResult.resolved(Order.waitSeconds(10), "llegue al campamento");
    }

    /** null = todavia no hace falta parar. */
    private RuleResult night(WorldState s, Memory m, boolean night) {
        boolean starving = s.food <= 6 && s.foodItems == 0;
        boolean canSleepSoon = (s.bed != null || s.bedItem) && !m.blocked(Type.DORMIR, s.nowMs);
        boolean canHunt = !s.animals.isEmpty() && !m.blocked(Type.CAZAR, s.nowMs);
        if (night && starving && canHunt && !canSleepSoon) {
            if (!s.threatWithin(24)) return RuleResult.resolved(hunt(s), "hambre critica y nadie cerca");
            return RuleResult.unresolved("HAMBRE_DE_NOCHE",
                    "hambre critica (" + s.food + "/20) sin comida, es de noche y hay enemigos a menos de 24m",
                    List.of(new Option(hunt(s), "consigue comida; expuesto a los enemigos", 0.5),
                            new Option(Order.of(Type.REFUGIO), "seguro, pero sin curarse hasta el amanecer", 0.5)));
        }
        if (canSleepSoon) return RuleResult.resolved(Order.of(Type.DORMIR), "anochece y tengo cama");
        if (!night) return null;
        if (!m.blocked(Type.REFUGIO, s.nowMs)) return RuleResult.resolved(Order.of(Type.REFUGIO), "noche sin cama");
        return RuleResult.unresolved("NOCHE_SIN_REFUGIO", "es de noche, no tengo cama y el refugio fallo: "
                        + m.failure(Type.REFUGIO).reason(),
                List.of(new Option(Order.travel(m.targetX(), m.targetZ(), ""), "seguir de noche; muy expuesto", 0.3),
                        new Option(Order.of(Type.REFUGIO), "insistir con el refugio en otro lugar", 0.5),
                        new Option(Order.waitSeconds(30), "quedarse quieto; expuesto", 0.1)));
    }

    private RuleResult food(WorldState s, Memory m, boolean preparing) {
        int want = preparing ? FOOD_KIT : 3;
        if (s.foodItems >= want) return null;
        boolean canHunt = !s.animals.isEmpty() && !m.blocked(Type.CAZAR, s.nowMs);
        if (canHunt) return RuleResult.resolved(hunt(s), "comida " + s.foodItems + "/" + want);
        // Caminando hacia el destino tambien se encuentran animales: solo frena si ya es critico y venia fallando
        if (s.foodItems == 0 && s.food <= 6 && m.failCount(Type.CAZAR) >= 2 && !m.blocked(Type.ESPERAR, s.nowMs)) {
            List<Option> opts = new ArrayList<>();
            opts.add(new Option(Order.travel(m.targetX(), m.targetZ(), ""), "caminar no gasta hambre y puede aparecer comida", 0.5));
            if (!s.animals.isEmpty()) opts.add(new Option(hunt(s), "ya fallo " + m.failCount(Type.CAZAR) + " veces", 0.45));
            int[] side = RoutePlanner.lateral(s.x, s.z, m.targetX(), m.targetZ(), 60, 120);
            opts.add(new Option(Order.travel(side[0], side[1], ""), "buscar animales en otra zona", 0.45));
            return RuleResult.unresolved("SIN_COMIDA", "hambre " + s.food + "/20 sin comida; la caza fallo: "
                    + m.failure(Type.CAZAR).reason(), opts);
        }
        return null;
    }

    /** Oveja si todavia no tiene cama (da lana); si no, el animal mas cercano. */
    static Order hunt(WorldState s) {
        Animal best = null;
        for (Animal a : s.animals) {
            if (best == null || a.dist() < best.dist()) best = a;
        }
        if (!s.bedItem) {
            for (Animal a : s.animals) {
                if (a.id().endsWith("sheep") && a.dist() <= 32) return new Order(Type.CAZAR, 0, 0, a.id());
            }
        }
        return new Order(Type.CAZAR, 0, 0, best == null ? "" : best.id());
    }

    private RuleResult travel(WorldState s, Memory m) {
        int gx = m.targetX();
        int gz = m.targetZ();
        if (m.travelStuck != null) {
            double d = s.distTo(gx, gz);
            int[] l = RoutePlanner.lateral(s.x, s.z, gx, gz, 0, -200);
            int[] r = RoutePlanner.lateral(s.x, s.z, gx, gz, 0, 200);
            List<Option> opts = new ArrayList<>();
            opts.add(new Option(new Order(Type.VIAJAR_ROMPIENDO, l[0], l[1], ""), "rodeo de 200m por la izquierda", 0.4));
            opts.add(new Option(new Order(Type.VIAJAR_ROMPIENDO, r[0], r[1], ""), "rodeo de 200m por la derecha", 0.4));
            if (!s.sky) opts.add(new Option(Order.of(Type.SUBIR), "estoy bajo techo o en una cueva", 0.45));
            return RuleResult.unresolved("TRABADO", m.travelStuck + " (faltan " + Math.round(d) + "m)", opts);
        }
        if (m.route.isEmpty()) {
            List<Option> opts = routeOptions(gx, gz, m);
            if (opts.get(0).score() * (1 - TIE) <= opts.get(1).score()) {
                return RuleResult.unresolved("RUTA", "las rutas estan parejas segun los viajes anteriores", opts);
            }
            return RuleResult.resolved(opts.get(0).order(), "mejor ruta segun los viajes anteriores");
        }
        return RuleResult.resolved(Order.travel(gx, gz, m.route), "sigo viaje");
    }

    /** Rutas ordenadas por metros ganados por intento (con un intento supuesto de 600 m para las no probadas). */
    static List<Option> routeOptions(int gx, int gz, Memory m) {
        List<Option> out = new ArrayList<>();
        for (String r : List.of(RoutePlanner.DIRECT, RoutePlanner.LEFT, RoutePlanner.RIGHT)) {
            Memory.RouteStats st = m.saved.routes.getOrDefault(r, new Memory.RouteStats());
            double prior = r.equals(RoutePlanner.DIRECT) ? 1.0 : 0.8;
            double score = prior * (600 + Math.max(0, st.meters)) / (1 + st.attempts);
            String note = st.attempts == 0 ? "sin probar"
                    : st.attempts + " viajes, " + Math.round(st.meters / st.attempts) + "m ganados en promedio, "
                    + st.deaths + " muertes";
            out.add(new Option(Order.travel(gx, gz, r), note, score));
        }
        out.sort(Comparator.comparingDouble(Option::score).reversed());
        return out;
    }
}
