package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.WorldInteractor.InteractionEvent;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.game.GameContext;

/** Habilidades que manejan el WorldInteractor: solo la activa lo tickea. */
abstract class InteractorSkill extends GameSkill {
    InteractorSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    protected InteractionEvent tickInteractor() {
        return ctx.interactor.tick(ctx.client, ctx.baritone);
    }

    @Override
    public void cancel() {
        ctx.interactor.reset(ctx.client);
        super.cancel();
    }
}
