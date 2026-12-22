package com.localai.baritoneai.game;

import com.localai.baritoneai.core.ChestPolicy;
import com.localai.baritoneai.core.Pos;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.chunk.WorldChunk;

import java.util.HashSet;
import java.util.Set;

/** Busca cofres que el bot tiene a la vista (no los enterrados) y descarta los trampa. */
public final class ChestLook {
    private static final int RANGE = 24;
    private static final int HEIGHT = 6;

    private final GameContext ctx;
    private final Set<BlockPos> reportedTraps = new HashSet<>();

    public ChestLook(GameContext ctx) {
        this.ctx = ctx;
    }

    public Pos find(ClientPlayerEntity p, ClientWorld w) {
        BlockPos me = p.getBlockPos();
        BlockPos best = null;
        double bestD = RANGE * RANGE;
        int cr = (RANGE >> 4) + 1;
        for (int cx = -cr; cx <= cr; cx++) {
            for (int cz = -cr; cz <= cr; cz++) {
                WorldChunk chunk = w.getChunk((me.getX() >> 4) + cx, (me.getZ() >> 4) + cz);
                for (BlockPos pos : chunk.getBlockEntities().keySet()) {
                    double d = pos.getSquaredDistance(me);
                    if (d > bestD || Math.abs(pos.getY() - me.getY()) > HEIGHT) continue;
                    if (!isChestLike(w.getBlockState(pos)) || ctx.memory.saved.chests.contains(toPos(pos))
                            || ctx.isDanger(pos.getX(), pos.getZ()) || !canSee(p, w, pos)) continue;
                    ChestPolicy.Kind kind = classify(w, pos);
                    if (kind == ChestPolicy.Kind.SAFE && !isBlocked(w, pos)) {
                        best = pos.toImmutable();
                        bestD = d;
                    } else if (kind == ChestPolicy.Kind.TRAPPED || kind == ChestPolicy.Kind.RIGGED) {
                        reportTrap(pos.toImmutable(), kind);
                    }
                }
            }
        }
        return best == null ? null : toPos(best);
    }

    private void reportTrap(BlockPos pos, ChestPolicy.Kind kind) {
        if (!reportedTraps.add(pos)) return;
        ctx.journal.log("COFRE_TRAMPA", "No lo toco: " + pos.toShortString()
                + (kind == ChestPolicy.Kind.TRAPPED ? " es un cofre trampa" : " tiene mecanismos al lado"));
        ctx.say("cofre_trampa", kind == ChestPolicy.Kind.TRAPPED
                ? "ese cofre es trampa, ni loco lo abro" : "ese cofre tiene algo raro al lado, lo dejo");
    }

    static Pos toPos(BlockPos p) {
        return new Pos(p.getX(), p.getY(), p.getZ());
    }

    static boolean isChestLike(BlockState st) {
        return st.getBlock() instanceof ChestBlock || st.getBlock() instanceof BarrelBlock;
    }

    /** La otra mitad de un cofre doble, o null. */
    public static BlockPos otherHalf(ClientWorld w, BlockPos pos) {
        BlockState st = w.getBlockState(pos);
        if (!(st.getBlock() instanceof ChestBlock) || !st.contains(ChestBlock.CHEST_TYPE)
                || st.get(ChestBlock.CHEST_TYPE) == ChestType.SINGLE) return null;
        return pos.offset(ChestBlock.getFacing(st));
    }

    public static ChestPolicy.Kind classify(ClientWorld w, BlockPos pos) {
        BlockState st = w.getBlockState(pos);
        Set<String> around = new HashSet<>();
        for (BlockPos q : BlockPos.iterate(pos.add(-2, -3, -2), pos.add(2, 2, 2))) {
            BlockState n = w.getBlockState(q);
            if (!n.isAir()) around.add(Registries.BLOCK.getId(n.getBlock()).getPath());
        }
        return ChestPolicy.classify(isChestLike(st), Registries.BLOCK.getId(st.getBlock()).getPath(), around);
    }

    private static boolean isBlocked(ClientWorld w, BlockPos pos) {
        if (!(w.getBlockState(pos).getBlock() instanceof ChestBlock)) return false;
        BlockPos other = otherHalf(w, pos);
        return ChestBlock.isChestBlocked(w, pos) || (other != null && ChestBlock.isChestBlocked(w, other));
    }

    /** El primer bloque en la linea de los ojos al cofre es el cofre (o su otra mitad). */
    public static boolean canSee(ClientPlayerEntity p, ClientWorld w, BlockPos pos) {
        var hit = w.raycast(new RaycastContext(p.getEyePos(), Vec3d.ofCenter(pos), RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, p));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)
                || hit.getBlockPos().equals(otherHalf(w, pos));
    }
}
