package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.NightRest;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.game.GameContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.util.math.BlockPos;

/** Lo comun a dormir y marcar la cama: punto de reaparicion, rechazos y levantarse. */
abstract class BedSkill extends InteractorSkill {
    /** La ultima cama a la que fue. */
    protected BlockPos bed;
    /** Cuando empezo a ir a tocarla (reloj del sistema, igual que bedRefusalMs). */
    protected long touchMs;

    BedSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    /** El interactor borra el objetivo al terminar: hay que guardarlo antes de cada tick. */
    protected void rememberTarget() {
        BlockPos target = ctx.interactor.getActiveTargetPos();
        if (target != null) bed = target;
    }

    protected void saveCheckpoint() {
        if (bed == null) return;
        ctx.memory.saved.checkpointX = bed.getX();
        ctx.memory.saved.checkpointZ = bed.getZ();
    }

    /** Clave del rechazo del server desde que se fue a tocar la cama; null si no hubo. */
    protected String refusalKey() {
        return ctx.bedRefusalMs >= touchMs ? ctx.bedRefusalKey : null;
    }

    protected static String refusalReason(String key) {
        String reason = NightRest.bedRefusalReason(key);
        return reason != null ? reason : "no se pudo dormir en la cama";
    }

    @Override
    public void cancel() {
        ClientPlayerEntity player = ctx.client.player;
        if (player != null && player.isSleeping()) {
            player.networkHandler.sendPacket(
                    new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.STOP_SLEEPING));
        }
        super.cancel();
    }
}
