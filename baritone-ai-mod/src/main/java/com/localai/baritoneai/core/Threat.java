package com.localai.baritoneai.core;

/** Un hostil cercano. seesMe: tiene linea de vision con el jugador. */
public record Threat(int id, String name, Kind kind, double x, double y, double z, double dist, boolean seesMe) {
    public enum Kind { CREEPER, ARCHER, MELEE }
}
