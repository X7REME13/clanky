package com.localai.baritoneai.core;

/** Unica puerta al movimiento. La implementa game.BaritoneBody; en los tests, un mundo simulado. */
public interface Body {
    void travelTo(int x, int z, boolean breakBlocks, boolean placeBlocks);

    void setSprint(boolean allowed);

    void stop();

    boolean isPathing();

    /** Ejecuta un tick de la reaccion de seguridad. */
    void react(Reaction r, WorldState s);

    /** Termino la reaccion: soltar teclas. */
    void endReaction();
}
