package com.localai.baritoneai.core;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** El autor: inventa el proximo capitulo y cuenta el anterior. */
public interface Storyteller {
    /**
     * @param plan lo que va a hacer (1 a 3 ordenes)
     * @param say  lo que dice al arrancar
     * @param tale como cuenta el capitulo anterior
     * @param lore algo nuevo sobre su pasado o el mundo; puede ser vacio
     */
    record Chapter(String title, List<Order> plan, String say, String tale, String lore, String error) {
        public static Chapter failed(String error) {
            return new Chapter("", List.of(), "", "", "", error);
        }
    }

    CompletableFuture<Chapter> next(WorldState s, Memory m, Story story, List<String> rejected);
}
