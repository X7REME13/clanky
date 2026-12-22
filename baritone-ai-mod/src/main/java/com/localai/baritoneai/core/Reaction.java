package com.localai.baritoneai.core;

/** Lo que pide la capa de seguridad en este tick. x/z: hacia donde escapar. */
public record Reaction(Kind kind, Threat threat, int x, int z, String why) {
    public enum Kind { NONE, SWIM_UP, FLEE, COVER, FIGHT, EAT }

    public static final Reaction NONE = new Reaction(Kind.NONE, null, 0, 0, "");

    public boolean active() {
        return kind != Kind.NONE;
    }
}
