package com.localai.baritoneai.game;

import com.localai.baritoneai.BaritoneBridge;
import com.localai.baritoneai.core.Body;
import com.localai.baritoneai.core.Reaction;
import com.localai.baritoneai.core.Threat;
import com.localai.baritoneai.core.WorldState;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;

/** El cuerpo: viaje por Baritone y reacciones de seguridad (teclas, mirada y golpes). */
public class BaritoneBody implements Body {
    private static final double REACH = 3.0;
    private static final long REPATH_MS = 1500L;
    private static final int COVER_RADIUS = 9;

    private final MinecraftClient client;
    private final BaritoneBridge baritone;
    private boolean breakBlocks;
    private boolean placeBlocks;
    private boolean sprint;

    private Reaction.Kind active = Reaction.Kind.NONE;
    private long lastPathMs;
    private int restoreSlot = -1;
    private int chasing = -1;

    public BaritoneBody(MinecraftClient client, BaritoneBridge baritone) {
        this.client = client;
        this.baritone = baritone;
    }

    @Override
    public void travelTo(int x, int z, boolean breakBlocks, boolean placeBlocks) {
        this.breakBlocks = breakBlocks;
        this.placeBlocks = placeBlocks;
        baritone.setModes(breakBlocks, placeBlocks, sprint);
        baritone.gotoXZ(x, z);
    }

    @Override
    public void setSprint(boolean allowed) {
        if (sprint == allowed) return;
        sprint = allowed;
        baritone.setModes(breakBlocks, placeBlocks, sprint);
    }

    @Override
    public void stop() {
        if (baritone.isPathing()) baritone.cancel();
    }

    @Override
    public boolean isPathing() {
        return baritone.isPathing();
    }

    @Override
    public void react(Reaction r, WorldState s) {
        ClientPlayerEntity p = client.player;
        ClientWorld w = client.world;
        if (p == null || w == null || client.interactionManager == null || client.options == null) return;
        boolean first = active != r.kind();
        active = r.kind();
        if (first) {
            lastPathMs = 0L;
            chasing = -1;
        }
        // Una pantalla abierta (mesa, cofre) no deja moverse ni pelear
        if (client.currentScreen != null && r.kind() != Reaction.Kind.EAT) p.closeHandledScreen();
        switch (r.kind()) {
            case SWIM_UP -> swimUp(p, w, s);
            case FLEE -> run(s, r.x(), r.z());
            case COVER -> takeCover(p, w, r, s);
            case FIGHT -> fight(p, w, r.threat(), s);
            case EAT -> eat(p, first);
            default -> { }
        }
    }

    @Override
    public void endReaction() {
        if (client.options != null) {
            client.options.jumpKey.setPressed(false);
            client.options.useKey.setPressed(false);
        }
        if (restoreSlot >= 0 && client.player != null) client.player.getInventory().selectedSlot = restoreSlot;
        restoreSlot = -1;
        chasing = -1;
        active = Reaction.Kind.NONE;
        stop();
    }

    private boolean duePath(WorldState s) {
        if (s.nowMs - lastPathMs < REPATH_MS) return false;
        lastPathMs = s.nowMs;
        return true;
    }

    private void run(WorldState s, int x, int z) {
        client.options.useKey.setPressed(false);
        if (!duePath(s)) return;
        baritone.setModes(false, false, true);
        baritone.gotoXZ(x, z);
    }

    private void swimUp(ClientPlayerEntity p, ClientWorld w, WorldState s) {
        client.options.jumpKey.setPressed(true);
        if (!duePath(s)) return;
        BlockPos dry = nearestDry(p, w);
        if (dry != null) {
            baritone.setModes(true, true, true);
            baritone.gotoExact(dry);
        }
    }

    private static BlockPos nearestDry(ClientPlayerEntity p, ClientWorld w) {
        BlockPos me = p.getBlockPos();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(me.add(-7, -2, -7), me.add(7, 6, 7))) {
            double d = pos.getSquaredDistance(me);
            if (d >= bestD || !standable(w, pos)) continue;
            bestD = d;
            best = pos.toImmutable();
        }
        return best;
    }

    private static boolean standable(ClientWorld w, BlockPos pos) {
        BlockPos below = pos.down();
        BlockState floor = w.getBlockState(below);
        return w.getBlockState(pos).getCollisionShape(w, pos).isEmpty()
                && w.getBlockState(pos.up()).getCollisionShape(w, pos.up()).isEmpty()
                && w.getFluidState(pos).isEmpty() && w.getFluidState(pos.up()).isEmpty()
                && floor.isSolidBlock(w, below) && !w.getFluidState(below).isIn(FluidTags.LAVA);
    }

    /** Lugar cercano donde ningun arquero lo ve. Si no hay, se aleja en linea recta. */
    private void takeCover(ClientPlayerEntity p, ClientWorld w, Reaction r, WorldState s) {
        client.options.useKey.setPressed(s.shield);
        if (!duePath(s)) return;
        List<Vec3d> eyes = new ArrayList<>();
        for (Threat t : s.threats) {
            if (t.kind() != Threat.Kind.ARCHER || t.dist() > 24) continue;
            Entity e = w.getEntityById(t.id());
            if (e != null) eyes.add(e.getEyePos());
        }
        BlockPos me = p.getBlockPos();
        if (hidden(p, w, me, eyes)) {
            stop(); // ya esta a cubierto: no moverse
            return;
        }
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(me.add(-COVER_RADIUS, -3, -COVER_RADIUS), me.add(COVER_RADIUS, 3, COVER_RADIUS))) {
            double d = Math.sqrt(pos.getSquaredDistance(me));
            if (d >= bestScore || d < 1 || !standable(w, pos)) continue;
            double tx = pos.getX() + 0.5 - r.threat().x();
            double tz = pos.getZ() + 0.5 - r.threat().z();
            double score = d + Math.max(0, 8 - Math.hypot(tx, tz)); // evitar ponerse al lado del arquero
            if (score >= bestScore || !hidden(p, w, pos, eyes)) continue;
            bestScore = score;
            best = pos.toImmutable();
        }
        if (best == null) {
            baritone.setModes(false, false, true);
            baritone.gotoXZ(r.x(), r.z());
            return;
        }
        baritone.setModes(false, false, true);
        baritone.gotoExact(best);
    }

    private static boolean hidden(ClientPlayerEntity p, ClientWorld w, BlockPos feet, List<Vec3d> eyes) {
        for (Vec3d eye : eyes) {
            for (double h : new double[]{0.4, 1.6}) {
                Vec3d body = new Vec3d(feet.getX() + 0.5, feet.getY() + h, feet.getZ() + 0.5);
                HitResult hit = w.raycast(new RaycastContext(eye, body, RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, p));
                if (hit.getType() == HitResult.Type.MISS) return false;
            }
        }
        return true;
    }

    private void fight(ClientPlayerEntity p, ClientWorld w, Threat t, WorldState s) {
        Entity e = w.getEntityById(t.id());
        if (e == null || !e.isAlive()) return;
        int weapon = PlayerTools.bestWeaponSlot(p);
        if (weapon >= 0) {
            if (restoreSlot < 0) restoreSlot = p.getInventory().selectedSlot;
            p.getInventory().selectedSlot = weapon;
        }
        if (p.squaredDistanceTo(e) > (REACH + 0.5) * (REACH + 0.5)) {
            client.options.useKey.setPressed(s.shield && t.kind() == Threat.Kind.ARCHER);
            if (chasing != t.id() || (!baritone.isPathing() && duePath(s))) {
                chasing = t.id();
                lastPathMs = s.nowMs;
                baritone.setModes(false, false, true);
                baritone.followEntityId(t.id());
            }
            return;
        }
        if (baritone.isPathing()) baritone.cancel();
        chasing = -1;
        client.options.useKey.setPressed(false);
        PlayerTools.lookAt(p, e);
        if (p.getAttackCooldownProgress(0.5f) >= 0.9f) {
            client.interactionManager.attackEntity(p, e);
            p.swingHand(Hand.MAIN_HAND);
        }
    }

    private void eat(ClientPlayerEntity p, boolean first) {
        if (first) stop();
        if (client.currentScreen != null) p.closeHandledScreen();
        if (p.isUsingItem()) {
            client.options.useKey.setPressed(true);
            return;
        }
        client.options.useKey.setPressed(false);
        int slot = PlayerTools.bestFoodSlot(p);
        if (slot < 0) return;
        if (slot >= 9) {
            client.interactionManager.clickSlot(p.playerScreenHandler.syncId, slot, 8, SlotActionType.SWAP, p);
            slot = 8;
        }
        if (restoreSlot < 0) restoreSlot = p.getInventory().selectedSlot;
        p.getInventory().selectedSlot = slot;
        client.interactionManager.interactItem(p, Hand.MAIN_HAND);
        client.options.useKey.setPressed(p.isUsingItem());
    }
}
