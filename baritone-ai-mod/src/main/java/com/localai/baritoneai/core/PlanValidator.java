package com.localai.baritoneai.core;

import java.util.List;

/** Rechaza solo lo imposible, lo mortal o lo que ya fallo en esta misma situacion. Siempre dice por que. */
public final class PlanValidator {
    public static final int MAX_STEPS = 3;

    private PlanValidator() {}

    /** null = plan aceptado. */
    public static String reject(List<Order> plan, WorldState s, Memory m, List<Order> alreadyFailed) {
        if (plan == null || plan.isEmpty()) return "el plan vino vacio";
        if (plan.size() > MAX_STEPS) return "el plan tiene mas de " + MAX_STEPS + " pasos";
        if (alreadyFailed.contains(plan.get(0))) return plan.get(0) + " ya se probo en esta situacion y no la resolvio";
        for (int i = 0; i < plan.size(); i++) {
            String why = nearCamp(plan.get(i), s, m);
            if (why == null) why = reject(plan.get(i), s, m, i == 0);
            if (why != null) return plan.get(i) + ": " + why;
        }
        return null;
    }

    private static String nearCamp(Order o, WorldState s, Memory m) {
        boolean digs = switch (o.type()) {
            case MADERA, PIEDRA, MINAR, REFUGIO, COFRE -> true;
            default -> false;
        };
        return digs && s.distTo(m.targetX(), m.targetZ()) < Travel.CAMP_NO_BREAK
                ? "cerca del campamento no se rompe ni se saca nada" : null;
    }

    private static String reject(Order o, WorldState s, Memory m, boolean first) {
        switch (o.type()) {
            case VIAJAR, VIAJAR_ROMPIENDO -> {
                double d = s.distTo(o.x(), o.z());
                if (first && d < 4) return "ya estoy ahi";
                if (d > 6000) return "queda a mas de 6000m";
                Memory.Danger z = m.dangerAt(o.x(), o.z());
                boolean isGoal = o.x() == m.targetX() && o.z() == m.targetZ();
                if (z != null && z.deaths >= 2 && !isGoal) {
                    return "es una zona donde ya mori " + z.deaths + " veces (" + z.cause + ")";
                }
            }
            case CAZAR -> {
                if (first && s.animals.isEmpty()) return "no hay animales cazables cerca";
                if (first && !o.arg().isEmpty() && s.animals.stream().noneMatch(a -> a.id().equals(o.arg()))) {
                    return "ese animal no esta cerca o no se puede cazar";
                }
            }
            case DORMIR -> {
                if (first && s.bed == null && !s.bedItem) return "no hay cama cerca ni en el inventario";
                if (first && !s.canSleep) return "todavia no se puede dormir";
            }
            case MARCAR_CAMA -> {
                if (first && s.bed == null) return "no hay cama cerca";
            }
            case TUMBA -> {
                if (m.saved.grave == null) return "no hay ninguna tumba registrada";
            }
            case ACOMPANAR -> {
                if (first && !s.players.contains(o.arg())) return "no veo a ese jugador";
            }
            case COCINAR -> {
                if (first && s.rawFood == 0) return "no tengo comida cruda";
                if (first && !s.canFurnace) return "no tengo horno ni 8 piedras y una mesa para hacerlo";
                if (first && !s.fuel) return "no tengo nada para quemar";
            }
            case BARCO -> {
                if (first && s.waterAhead == null) return "no hay un gran cuerpo de agua adelante";
                if (first && !s.canBoat) return "no tengo barco ni madera para hacerlo";
            }
            case COFRE -> {
                if (first && s.chest == null) return "no hay ningun cofre seguro a la vista";
            }
            case MADERA -> {
                if (first && s.nearLog == null) return "no hay troncos cerca";
            }
            case MINAR -> {
                if (o.arg().isBlank()) return "falta el id del bloque";
            }
            case ESPERAR -> {
                if (o.x() < 1 || o.x() > 300) return "la espera tiene que ser de 1 a 300 segundos";
                if (s.threatWithin(10)) return "hay enemigos encima; quedarse quieto es morir";
            }
            default -> { }
        }
        return null;
    }
}
