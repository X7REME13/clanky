package com.localai.baritoneai.core;

import java.util.List;

/** Las reglas resuelven, o declaran que no tienen respuesta final: en ese caso decide el modelo. */
public record RuleResult(Order order, String situation, String reason, List<Option> options) {
    public static RuleResult resolved(Order o, String why) {
        return new RuleResult(o, "", why, List.of());
    }

    public static RuleResult unresolved(String situation, String reason, List<Option> options) {
        return new RuleResult(null, situation, reason, List.copyOf(options));
    }

    public boolean isResolved() {
        return order != null;
    }
}
