package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.NightRest;
import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

/** Tocar una cama fija el punto de reaparicion, tambien de dia. */
public class MarkBedSkill extends BedSkill {
    public MarkBedSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        if (!s.overworld) return "fuera del mundo normal las camas explotan";
        return s.bed == null ? "no hay cama cerca" : null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
        startError = null;
        touchMs = System.currentTimeMillis();
        if (!ctx.interactor.startSleep(ctx.client, ctx.baritone, ctx::isDanger)) {
            startError = "no encuentro una cama segura cerca";
        }
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (startError != null) return SkillResult.failed(startError);
        rememberTarget();
        WorldInteractor.InteractionEvent ev = tickInteractor();
        switch (ev.type()) {
            case FAILED -> {
                return SkillResult.failed(ev.summary());
            }
            case COMPLETED -> {
                String key = SkillLogic.bedOutcome(ev.summary()) == SkillLogic.BedOutcome.TOUCHED ? refusalKey() : null;
                if (key != null && !NightRest.refusalStillSetsSpawn(key)) return SkillResult.failed(refusalReason(key));
                saveCheckpoint();
                return SkillResult.ok("reaparezco en esta cama");
            }
            default -> {
                return ctx.interactor.isBusy()
                        ? SkillResult.RUNNING : SkillResult.failed("se corto antes de tocar la cama");
            }
        }
    }

    @Override
    public long timeoutMs() {
        return 40_000L;
    }
}
