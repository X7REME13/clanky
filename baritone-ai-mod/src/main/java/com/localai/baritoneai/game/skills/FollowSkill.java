package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;
import net.minecraft.entity.player.PlayerEntity;

/** ACOMPANAR: va atras de un jugador hasta que le digan otra cosa, lo pierda de vista o pasen 15 minutos. */
public class FollowSkill extends GameSkill {
    private static final long MAX_MS = 15L * 60_000L;
    private static final long LOST_MS = 20_000L;

    private final SkillLogic.ActiveTimer time = new SkillLogic.ActiveTimer();
    private final SkillLogic.Quiet lost = new SkillLogic.Quiet();
    private final SkillLogic.Quiet still = new SkillLogic.Quiet();
    private int followingId = -1;

    public FollowSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    private PlayerEntity target() {
        for (PlayerEntity p : ctx.client.world.getPlayers()) {
            if (p != ctx.client.player && p.getGameProfile().getName().equalsIgnoreCase(order.arg())) return p;
        }
        return null;
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        return target() == null ? "no te veo" : null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, true);
        followingId = -1;
        lost.reset();
        still.reset();
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (time.tick(s.nowMs) >= MAX_MS) return SkillResult.ok("ya te segui un buen rato, vuelvo a lo mio");
        PlayerEntity p = target();
        if (lost.update(s.nowMs, p != null) >= LOST_MS) return SkillResult.failed("te perdi de vista");
        if (p == null) return SkillResult.RUNNING;
        // Baritone deja de seguir si el jugador se aleja y vuelve, o si reaparece con otro id
        boolean stuck = still.update(s.nowMs, ctx.baritone.isPathing() || ctx.client.player.distanceTo(p) < 6) >= 3000L;
        if (followingId != p.getId() || stuck) {
            followingId = p.getId();
            still.reset();
            ctx.baritone.followEntityId(followingId);
        }
        return SkillResult.RUNNING;
    }

    @Override
    public long timeoutMs() {
        return MAX_MS + 60_000L;
    }
}
