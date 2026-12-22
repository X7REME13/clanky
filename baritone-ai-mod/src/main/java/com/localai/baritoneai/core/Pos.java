package com.localai.baritoneai.core;

/** Posicion de bloque, sin depender de Minecraft. */
public record Pos(int x, int y, int z) {
    public double distXZ(double px, double pz) {
        return Math.hypot(x - px, z - pz);
    }

    @Override
    public String toString() {
        return x + "," + y + "," + z;
    }
}
