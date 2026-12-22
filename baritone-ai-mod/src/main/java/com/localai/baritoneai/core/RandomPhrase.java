package com.localai.baritoneai.core;

import java.util.function.DoubleSupplier;

/** Cada 20 ticks (1 s) hay una chance en 7200 de soltar la frase: en promedio, una vez cada 2 horas. */
public class RandomPhrase {
    public static final String TEXT = "SKIBIDI TOILET SIX SEVEN";
    public static final int EVERY_TICKS = 20;
    public static final double CHANCE = 1.0 / (2 * 60 * 60);

    private final DoubleSupplier random;
    private int ticks;

    public RandomPhrase(DoubleSupplier random) {
        this.random = random;
    }

    /** Llamar una vez por tick. true = decir TEXT ahora. */
    public boolean tick() {
        if (++ticks < EVERY_TICKS) return false;
        ticks = 0;
        return random.getAsDouble() < CHANCE;
    }
}
