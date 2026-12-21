package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

public class SurfaceSkill extends GameSkill {
    private static final int MAX_RETRIES = 3;

    private int retries;
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();

    public SurfaceSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        return s.overworld ? null : "aca no hay superficie a la que subir";
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(true, true, false);
        quiet.reset();
        if (!s.sky) ctx.baritone.executeSafe("surface");
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (s.sky) return SkillResult.ok("estoy en la superficie");
        boolean busy = ctx.baritone.isPathing() || ctx.client.interactionManager.isBreakingBlock();
        if (quiet.update(s.nowMs, busy) < 5000L) return SkillResult.RUNNING;
        if (retries >= MAX_RETRIES) return SkillResult.failed("no encontre camino a la superficie");
        retries++;
        quiet.reset();
        ctx.baritone.executeSafe("surface");
        return SkillResult.RUNNING;
    }

    @Override
    public long timeoutMs() {
        return 90_000L;
    }
}
