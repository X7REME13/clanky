package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

public class CraftSkill extends GameSkill {
    public CraftSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        return SurvivalCrafter.hasPendingCraft(ctx.client.player)
                ? null : "no tengo materiales para fabricar nada que me falte";
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (!ctx.crafter.isBusy() && !SurvivalCrafter.hasPendingCraft(ctx.client.player)) {
            return SkillResult.ok("fabrique lo que podia");
        }
        ctx.crafter.tick(ctx.client, ctx.baritone, null, false);
        return SkillResult.RUNNING;
    }

    @Override
    public void cancel() {
        ctx.crafter.abort(ctx.client);
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 30_000L;
    }
}
