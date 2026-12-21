package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

public class WaitSkill extends GameSkill {
    private long sinceMs = -1;

    public WaitSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        return null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.cancel();
        if (sinceMs < 0) sinceMs = s.nowMs;
    }

    @Override
    public SkillResult tick(WorldState s) {
        return s.nowMs - sinceMs >= order.x() * 1000L ? SkillResult.ok("") : SkillResult.RUNNING;
    }

    @Override
    public long timeoutMs() {
        return order.x() * 1000L + 30_000L;
    }
}
