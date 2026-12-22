package com.localai.baritoneai.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Atiende un pedido por vez. Los de otros jugadores esperan su turno, en orden y uno por jugador. */
public class RequestDesk<T> {
    public enum Outcome { START, QUEUED, UPDATED, FULL }

    public record Entry<T>(String player, T job) {}

    static final int MAX_WAITING = 10;

    private Entry<T> active;
    private final Map<String, Entry<T>> waiting = new LinkedHashMap<>();

    public Entry<T> active() {
        return active;
    }

    public int waitingCount() {
        return waiting.size();
    }

    /** START: hacerlo ya (estaba libre, o el mismo jugador cambio de idea). */
    public Outcome submit(String player, T job) {
        Entry<T> e = new Entry<>(player, job);
        if (active == null || active.player().equalsIgnoreCase(player)) {
            active = e;
            return Outcome.START;
        }
        String key = player.toLowerCase(java.util.Locale.ROOT);
        if (waiting.containsKey(key)) {
            waiting.put(key, e); // conserva el lugar en la fila
            return Outcome.UPDATED;
        }
        if (waiting.size() >= MAX_WAITING) return Outcome.FULL;
        waiting.put(key, e);
        return Outcome.QUEUED;
    }

    /** Termino el pedido activo: devuelve el que sigue (ya activo), o null. */
    public Entry<T> finish() {
        active = null;
        var it = waiting.values().iterator();
        if (it.hasNext()) {
            active = it.next();
            it.remove();
        }
        return active;
    }

    public void clear() {
        active = null;
        waiting.clear();
    }
}
