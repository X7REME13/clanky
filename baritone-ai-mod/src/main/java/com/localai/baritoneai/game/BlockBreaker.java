package com.localai.baritoneai.game;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Rompe un bloque con los paquetes directamente: updateBlockBreakingProgress no avanza sin el click apretado y el
 * mouse capturado, porque el cliente cancela la rotura en cada tick.
 */
public final class BlockBreaker {
    public static final int MAX_FAILS = 3;

    private final MinecraftClient client;
    private BlockPos pos;
    private int ticks;
    private int needed;
    private int fails;

    public BlockBreaker(MinecraftClient client) {
        this.client = client;
    }

    public int fails() {
        return fails;
    }

    /** Llamar en cada tick hasta que el bloque no este. false = no se puede romper. */
    public boolean tick(ClientPlayerEntity player, BlockPos target) {
        ClientWorld world = client.world;
        BlockState state = world.getBlockState(target);
        if (!target.equals(pos)) {
            abort();
            selectTool(player, state);
            pos = target.toImmutable();
            ticks = -3; // que el server se entere del cambio de herramienta
            return true;
        }
        PlayerTools.lookAt(player, Vec3d.ofCenter(target));
        ticks++;
        if (ticks < 0) return true;
        if (ticks == 0) {
            float delta = state.calcBlockBreakingDelta(player, world, target);
            if (delta <= 0) return false;
            needed = delta >= 1 ? 0 : (int) Math.ceil(1.0 / delta);
            send(player, PlayerActionC2SPacket.Action.START_DESTROY_BLOCK);
        } else if (needed > 0 && ticks == needed + 1) {
            send(player, PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK);
        } else if (ticks > needed + 30) {
            pos = null;
            return ++fails <= MAX_FAILS;
        }
        player.swingHand(Hand.MAIN_HAND);
        return true;
    }

    public void abort() {
        ClientPlayerEntity player = client.player;
        if (pos != null && player != null && client.world != null && ticks >= 0 && !client.world.getBlockState(pos).isAir()) {
            send(player, PlayerActionC2SPacket.Action.ABORT_DESTROY_BLOCK);
        }
        pos = null;
    }

    private void send(ClientPlayerEntity player, PlayerActionC2SPacket.Action action) {
        player.networkHandler.sendPacket(new PlayerActionC2SPacket(action, pos, Direction.UP));
    }

    private void selectTool(ClientPlayerEntity player, BlockState state) {
        int best = player.getInventory().selectedSlot;
        float bestScore = score(player.getInventory().main.get(best), state);
        for (int i = 0; i < 36; i++) {
            float sc = score(player.getInventory().main.get(i), state);
            if (sc > bestScore) {
                bestScore = sc;
                best = i;
            }
        }
        select(client, player, best);
    }

    private static float score(ItemStack st, BlockState state) {
        float speed = st.getMiningSpeedMultiplier(state);
        return state.isToolRequired() && st.isSuitableFor(state) ? speed + 1000f : speed;
    }

    /** Deja ese slot del inventario en la mano. */
    public static void select(MinecraftClient client, ClientPlayerEntity player, int slot) {
        if (slot >= 9) {
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, slot, 7, SlotActionType.SWAP, player);
            slot = 7;
        }
        player.getInventory().selectedSlot = slot;
    }
}
