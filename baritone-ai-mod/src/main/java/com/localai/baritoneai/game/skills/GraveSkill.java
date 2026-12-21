package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;
import net.minecraft.util.math.BlockPos;

public class GraveSkill extends InteractorSkill {
    private static final double NEAR = 20.0;
    /** Un poco antes del timeout del agente, para poder olvidar la tumba al rendirse. */
    private static final long GIVE_UP_MS = 140_000L;

    private Pos grave;
    private boolean recovering;
    /** Lo interrumpieron despues de hacer click: si ya no esta, es que la recupero. */
    private boolean clicked;
    private final SkillLogic.ActiveTimer time = new SkillLogic.ActiveTimer();
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();

    public GraveSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        if (!s.overworld) return "la tumba quedo en el mundo normal";
        return ctx.memory.saved.grave == null ? "no hay ninguna tumba registrada" : null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, true);
        startError = null;
        recovering = false;
        quiet.reset();
        if (grave == null) grave = ctx.memory.saved.grave;
        if (grave.distXZ(s.x, s.z) > NEAR) ctx.baritone.gotoXZ(grave.x(), grave.z());
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (time.tick(s.nowMs) >= GIVE_UP_MS) return done(SkillResult.failed("no llegue a la tumba a tiempo"));
        if (!recovering) {
            if (grave.distXZ(s.x, s.z) > NEAR) {
                if (quiet.update(s.nowMs, ctx.baritone.isPathing()) >= 8000L) {
                    return done(SkillResult.failed("no encontre camino hasta la tumba"));
                }
                return SkillResult.RUNNING;
            }
            ctx.baritone.cancel();
            if (!ctx.interactor.startRecoverGrave(ctx.client, ctx.baritone,
                    new BlockPos(grave.x(), grave.y(), grave.z()))) {
                return done(SkillResult.failed("no pude ir a la tumba"));
            }
            recovering = true;
        }
        WorldInteractor.InteractionEvent ev = tickInteractor();
        return switch (ev.type()) {
            case COMPLETED -> done(SkillResult.ok("recupere mis cosas"));
            case FAILED -> done(clicked && WorldInteractor.TAG_GRAVE_GONE.equals(ev.tag())
                    ? SkillResult.ok("recupere mis cosas") : SkillResult.failed(ev.summary()));
            case NONE -> ctx.interactor.isBusy() ? SkillResult.RUNNING
                    : done(SkillResult.failed("se corto la recuperacion de la tumba (agua o lava)"));
        };
    }

    private SkillResult done(SkillResult r) {
        ctx.memory.saved.grave = null;
        return r;
    }

    @Override
    public void cancel() {
        if (ctx.interactor.isClaimingGrave()) clicked = true;
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 150_000L;
    }
}
