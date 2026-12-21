package com.localai.baritoneai.core;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** El modelo. Responde con un plan de 1 a 3 ordenes, o con error si no esta disponible. */
public interface Advisor {
    record Question(String situation, String reason, WorldState state, Memory memory,
                    List<Option> options, List<String> tried) {}

    record Advice(List<Order> plan, String why, String error) {
        public static Advice failed(String error) {
            return new Advice(List.of(), "", error);
        }
    }

    CompletableFuture<Advice> ask(Question q);
}
