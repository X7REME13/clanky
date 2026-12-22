package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Skill;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

/** Base de las habilidades del juego. */
abstract class GameSkill implements Skill {
    protected final GameContext ctx;
    protected final Order order;
    /** Si start no pudo arrancar, el primer tick falla con este motivo. */
    protected String startError;

    GameSkill(GameContext ctx, Order order) {
        this.ctx = ctx;
        this.order = order;
    }

    @Override
    public String cannotStart(WorldState s) {
        return ctx.client.player == null || ctx.client.world == null ? "no estoy en el mundo" : null;
    }

    @Override
    public void cancel() {
        ctx.baritone.cancel();
    }
}
