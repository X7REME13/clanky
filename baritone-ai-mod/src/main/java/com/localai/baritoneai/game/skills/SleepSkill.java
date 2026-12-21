package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.NightRest;
import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;
import net.minecraft.util.math.Vec3d;

public class SleepSkill extends BedSkill {
    private static final long MAX_WAIT_MS = 60_000L;
    /** Buscar camas recorre muchos bloques: no en cada tick. */
    private static final long SEARCH_EVERY_MS = 2000L;

    private boolean touching;
    private long lastSearchMs;
    private long lastPathMs;
    private final SkillLogic.ActiveTimer waiting = new SkillLogic.ActiveTimer();
    private boolean bedNearby;

    public SleepSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        if (!s.overworld) return "fuera del mundo normal las camas explotan";
        return s.bed == null && !s.bedItem ? "no hay cama cerca ni en el inventario" : null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
        touching = false;
        startError = null;
        lastSearchMs = 0L;
        lastPathMs = 0L;
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (startError != null) return SkillResult.failed(startError);
        if (!touching) return approach(s);

        rememberTarget();
        WorldInteractor.InteractionEvent ev = tickInteractor();
        return switch (ev.type()) {
            case FAILED -> SkillResult.failed(ev.summary());
            case COMPLETED -> finished(ev.summary());
            case NONE -> ctx.interactor.isBusy()
                    ? SkillResult.RUNNING : SkillResult.failed("se corto antes de poder dormir");
        };
    }

    /** Hasta que se pueda dormir se espera al lado de la cama, sin tocarla. */
    private SkillResult approach(WorldState s) {
        if (lastSearchMs == 0L || s.nowMs - lastSearchMs >= SEARCH_EVERY_MS) {
            lastSearchMs = s.nowMs;
            var found = ctx.interactor.findNearestBed(ctx.client, ctx::isDanger);
            bedNearby = found != null;
            if (found != null) bed = found;
        }
        if (!s.canSleep) {
            if (waiting.tick(s.nowMs) >= MAX_WAIT_MS) return SkillResult.failed("todavia no se puede dormir");
            if (bedNearby) {
                double dist = ctx.client.player.getPos().distanceTo(Vec3d.ofBottomCenter(bed));
                if (dist <= 2.5) {
                    if (ctx.baritone.isPathing()) ctx.baritone.cancel();
                } else if (!ctx.baritone.isPathing() && s.nowMs - lastPathMs >= 3000L) {
                    lastPathMs = s.nowMs;
                    ctx.baritone.gotoNear(bed, 2);
                }
            }
            return SkillResult.RUNNING;
        }
        touchMs = System.currentTimeMillis();
        boolean started = ctx.interactor.startSleep(ctx.client, ctx.baritone, ctx::isDanger)
                || ctx.interactor.startPlaceOwnBed(ctx.client, ctx.baritone, ctx::isDanger);
        if (!started) {
            return SkillResult.failed(WorldInteractor.hasBedItem(ctx.client.player)
                    ? "no encontre un lugar plano y seguro para poner mi cama"
                    : "no hay cama cerca ni en el inventario");
        }
        touching = true;
        return SkillResult.RUNNING;
    }

    private SkillResult finished(String summary) {
        switch (SkillLogic.bedOutcome(summary)) {
            case SLEPT -> {
                saveCheckpoint();
                return SkillResult.ok("dormi");
            }
            case OTHERS_AWAKE -> {
                saveCheckpoint();
                return SkillResult.failed("los demas jugadores no duermen");
            }
            default -> {
                String key = refusalKey();
                if (NightRest.refusalStillSetsSpawn(key)) saveCheckpoint();
                return SkillResult.failed(refusalReason(key));
            }
        }
    }

    @Override
    public long timeoutMs() {
        return 180_000L;
    }
}
