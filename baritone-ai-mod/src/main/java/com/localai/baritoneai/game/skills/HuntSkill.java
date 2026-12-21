package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;

public class HuntSkill extends InteractorSkill {
    private static final long LOOT_MAX_MS = 6000L;

    /** El animal ya murio: al retomar solo se juntan los drops, no se caza otro. */
    private boolean looting;
    private final SkillLogic.ActiveTimer lootTime = new SkillLogic.ActiveTimer();
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();

    public HuntSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        return s.animals.isEmpty() ? "no hay animales cazables cerca" : null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, true);
        startError = null;
        quiet.reset();
        if (looting) {
            lootTime.reset();
            ctx.baritone.executeSafe("pickup");
            return;
        }
        if (!ctx.interactor.startHunt(ctx.client, ctx.baritone, order.arg(), ctx::isDanger)) {
            startError = "no veo " + (order.arg().isEmpty() ? "animales cazables" : order.arg())
                    + " a menos de 48m fuera de zonas peligrosas";
        }
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (startError != null) return SkillResult.failed(startError);
        if (looting) {
            long elapsed = lootTime.tick(s.nowMs);
            long still = quiet.update(s.nowMs, ctx.baritone.isPathing());
            // El margen inicial es porque Baritone tarda en arrancar el pickup
            if (elapsed >= LOOT_MAX_MS || (elapsed >= 1500L && still >= 1000L)) {
                return SkillResult.ok("cace y junte los drops");
            }
            return SkillResult.RUNNING;
        }
        WorldInteractor.InteractionEvent ev = tickInteractor();
        switch (ev.type()) {
            case COMPLETED -> {
                looting = true;
                lootTime.reset();
                quiet.reset();
            }
            case FAILED -> {
                return SkillResult.failed(ev.summary());
            }
            case NONE -> {
                if (!ctx.interactor.isBusy()) return SkillResult.failed("se corto la caza (agua o lava)");
            }
        }
        return SkillResult.RUNNING;
    }

    @Override
    public void cancel() {
        if (ctx.interactor.isCollectingHuntLoot()) looting = true;
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 90_000L;
    }
}
