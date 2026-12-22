package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

/** COCINAR al aire libre, de dia: hasta 2 minutos. */
public class CookSkill extends GameSkill {
    private final Cooker cooker;

    public CookSkill(GameContext ctx, Order order) {
        super(ctx, order);
        cooker = new Cooker(ctx, 120_000L);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        if (s.rawFood == 0) return "no tengo comida cruda";
        if (!s.fuel) return "no tengo nada para quemar";
        return s.canFurnace ? null : "no tengo horno ni con que hacerlo";
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
    }

    @Override
    public SkillResult tick(WorldState s) {
        return cooker.tick(s);
    }

    @Override
    public void cancel() {
        cooker.cancel();
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 170_000L;
    }
}
