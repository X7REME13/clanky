package com.localai.baritoneai.game;

import com.localai.baritoneai.BaritoneBridge;
import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Journal;
import com.localai.baritoneai.core.Memory;
import net.minecraft.client.MinecraftClient;

/** Lo que comparten las habilidades del juego. Solo la habilidad activa puede usar baritone e interactor. */
public final class GameContext {
    public final MinecraftClient client;
    public final BaritoneBridge baritone;
    public final WorldInteractor interactor;
    public final SurvivalCrafter crafter;
    public final Memory memory;
    public final Journal journal;

    /** Ultimo rechazo de cama del server (clave "block.minecraft.bed.*") y cuando llego. */
    public volatile String bedRefusalKey = null;
    public volatile long bedRefusalMs = 0L;

    public GameContext(MinecraftClient client, BaritoneBridge baritone, WorldInteractor interactor,
                       SurvivalCrafter crafter, Memory memory, Journal journal) {
        this.client = client;
        this.baritone = baritone;
        this.interactor = interactor;
        this.crafter = crafter;
        this.memory = memory;
        this.journal = journal;
    }

    public boolean isDanger(int x, int z) {
        return memory.dangerAt(x, z) != null;
    }
}
