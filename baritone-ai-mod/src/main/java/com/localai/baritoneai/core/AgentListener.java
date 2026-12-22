package com.localai.baritoneai.core;

/** Avisos de lo que hace el agente, para contarlo. No puede cambiar nada. */
public interface AgentListener {
    default void onStart(Order order, boolean fromModel, String why) {}

    default void onFinish(Order order, SkillResult result) {}

    default void onReaction(Reaction reaction) {}

    AgentListener NONE = new AgentListener() {};
}
