package com.localai.baritoneai.core;

/** Una tarea con principio y fin. Solo hay una activa y es la unica que usa el cuerpo. */
public interface Skill {
    /** null si puede arrancar; si no, el motivo. */
    String cannotStart(WorldState s);

    void start(WorldState s);

    SkillResult tick(WorldState s);

    /** Suelta todo (teclas, pantallas, rutas). Puede llamarse en cualquier momento. */
    void cancel();

    /** Seguridad le devolvio el cuerpo: retomar donde estaba. */
    default void resume(WorldState s) {
        start(s);
    }

    long timeoutMs();

    interface Factory {
        Skill create(Order order);
    }
}
