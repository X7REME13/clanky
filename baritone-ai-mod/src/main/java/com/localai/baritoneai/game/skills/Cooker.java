package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.BlockBreaker;
import com.localai.baritoneai.game.GameContext;
import com.localai.baritoneai.game.PlayerTools;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.RecipeType;
import net.minecraft.registry.Registries;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Cocina la comida cruda: consigue un horno, lo apoya, lo carga, espera, junta todo y se lo lleva. */
public final class Cooker {
    private static final int INPUT = 0;
    private static final int FUEL = 1;
    private static final int OUTPUT = 2;
    private static final int PLAYER_FIRST = 3;
    private static final int PLAYER_LAST = 38;
    private static final double REACH = 4.0;

    private final GameContext ctx;
    private final long maxMs;
    private final BlockBreaker breaker;
    private final SkillLogic.ActiveTimer time = new SkillLogic.ActiveTimer();
    private BlockPos furnace;
    private boolean placedByMe;
    private int ticks;
    private int openTries;
    private int placeTries;
    private int cooked;
    private boolean finishing;
    private int pickupTicks;

    public Cooker(GameContext ctx, long maxMs) {
        this.ctx = ctx;
        this.maxMs = maxMs;
        this.breaker = new BlockBreaker(ctx.client);
    }

    // ---- Consultas (las usa tambien WorldReader) ----

    /** Comida que en un horno se convierte en otra comida (incluye la de mods). */
    public static boolean isRaw(ClientWorld w, ItemStack st) {
        if (st.isEmpty() || !st.isFood()) return false;
        return w.getRecipeManager().getFirstMatch(RecipeType.SMELTING, new SimpleInventory(st.copyWithCount(1)), w)
                .map(r -> r.getOutput(w.getRegistryManager()).isFood()).orElse(false);
    }

    public static int countRaw(ClientPlayerEntity p, ClientWorld w) {
        int n = 0;
        for (ItemStack st : p.getInventory().main) if (isRaw(w, st)) n += st.getCount();
        return n;
    }

    public static boolean hasFuel(ClientPlayerEntity p) {
        for (ItemStack st : p.getInventory().main) if (unitsPerItem(st) > 0) return true;
        return false;
    }

    public static boolean canGetFurnace(ClientPlayerEntity p, ClientWorld w) {
        return SurvivalCrafter.countOf(p, Items.FURNACE) > 0 || findFurnace(p, w) != null
                || SurvivalCrafter.canCraft(p, "furnace");
    }

    /** Cuantas comidas cocina cada unidad; 0 = no lo quema. */
    private static double unitsPerItem(ItemStack st) {
        if (st.isEmpty()) return 0;
        if (st.isOf(Items.COAL) || st.isOf(Items.CHARCOAL)) return 8;
        String id = Registries.ITEM.getId(st.getItem()).getPath();
        if (id.startsWith("crimson") || id.startsWith("warped")) return 0;
        if (SurvivalCrafter.isPlanksStack(st) || id.endsWith("_log")) return 1.5;
        return st.isOf(Items.STICK) ? 0.5 : 0;
    }

    /** Carbon, tablones, troncos y palos, en ese orden. */
    private static int fuelRank(ItemStack st) {
        if (unitsPerItem(st) == 8) return 0;
        if (SurvivalCrafter.isPlanksStack(st)) return 1;
        return st.isOf(Items.STICK) ? 3 : 2;
    }

    private static BlockPos findFurnace(ClientPlayerEntity p, ClientWorld w) {
        for (BlockPos pos : BlockPos.iterateOutwards(p.getBlockPos().up(), 3, 2, 3)) {
            BlockState st = w.getBlockState(pos);
            if ((st.isOf(Blocks.FURNACE) || st.isOf(Blocks.SMOKER)) && sees(p, w, pos, Vec3d.ofCenter(pos))) return pos.toImmutable();
        }
        return null;
    }

    private static boolean sees(ClientPlayerEntity p, ClientWorld w, BlockPos block, Vec3d point) {
        if (p.getEyePos().distanceTo(point) > REACH) return false;
        var hit = w.raycast(new RaycastContext(p.getEyePos(), point, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, p));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(block);
    }

    /** Lugar libre con piso solido donde se puede apoyar el horno, o null. */
    private static BlockPos findSpot(ClientPlayerEntity p, ClientWorld w) {
        BlockPos feet = p.getBlockPos();
        for (BlockPos pos : BlockPos.iterateOutwards(feet, 2, 1, 2)) {
            BlockPos floor = pos.down();
            if (!w.getBlockState(pos).isAir() || !w.getBlockState(floor).isSolidBlock(w, floor)
                    || w.getBlockState(floor).hasBlockEntity() || w.getBlockState(floor).isOf(Blocks.CRAFTING_TABLE)
                    || p.getBoundingBox().intersects(Vec3d.of(pos), Vec3d.of(pos.add(1, 1, 1)))) continue;
            if (sees(p, w, floor, Vec3d.ofCenter(floor).add(0, 0.49, 0))) return pos.toImmutable();
        }
        return null;
    }

    /** Tiene el horno en la mano pero no hay donde apoyarlo. */
    public boolean needsSpot(ClientPlayerEntity p) {
        return furnace == null && SurvivalCrafter.countOf(p, Items.FURNACE) > 0
                && findFurnace(p, ctx.client.world) == null && findSpot(p, ctx.client.world) == null;
    }

    // ---- Trabajo ----

    public SkillResult tick(WorldState s) {
        ClientPlayerEntity p = ctx.client.player;
        ClientWorld w = ctx.client.world;
        ticks++;
        if (time.tick(s.nowMs) >= maxMs) finishing = true;
        if (p.currentScreenHandler instanceof AbstractFurnaceScreenHandler h) return work(p, w, h);
        if (finishing) return pickUp(p, w);

        if (furnace != null && !isFurnace(w, furnace)) furnace = null;
        if (furnace == null) furnace = findFurnace(p, w);
        if (furnace != null) {
            if (ticks % 30 != 1 && openTries > 0) return SkillResult.RUNNING;
            if (++openTries > 4) return SkillResult.failed("no pude abrir el horno");
            ticks = 1;
            Vec3d hit = Vec3d.ofCenter(furnace);
            PlayerTools.lookAt(p, hit);
            Direction face = Direction.getFacing(p.getX() - hit.x, p.getEyeY() - hit.y, p.getZ() - hit.z);
            ctx.client.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(hit, face, furnace, false));
            p.swingHand(Hand.MAIN_HAND);
            return SkillResult.RUNNING;
        }
        if (SurvivalCrafter.countOf(p, Items.FURNACE) == 0) {
            if (!ctx.crafter.isBusy() && !SurvivalCrafter.canCraft(p, "furnace")) return SkillResult.failed("no tengo horno ni con que hacerlo");
            ctx.crafter.setWanted("furnace");
            ctx.crafter.tick(ctx.client, ctx.baritone, null, false);
            return SkillResult.RUNNING;
        }
        if (ctx.crafter.isBusy()) {
            ctx.crafter.tick(ctx.client, ctx.baritone, null, false);
            return SkillResult.RUNNING;
        }
        ctx.crafter.setWanted(null);
        if (ticks % 15 != 0) return SkillResult.RUNNING;
        BlockPos spot = findSpot(p, w);
        if (spot == null || ++placeTries > 4) return SkillResult.failed("no encontre donde apoyar el horno");
        for (int i = 0; i < 36; i++) {
            if (!p.getInventory().main.get(i).isOf(Items.FURNACE)) continue;
            BlockBreaker.select(ctx.client, p, i);
            break;
        }
        BlockPos floor = spot.down();
        Vec3d hit = Vec3d.ofCenter(floor).add(0, 0.5, 0);
        PlayerTools.lookAt(p, hit);
        ctx.client.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, floor, false));
        p.swingHand(Hand.MAIN_HAND);
        placedByMe = true;
        openTries = 0;
        return SkillResult.RUNNING;
    }

    private static boolean isFurnace(ClientWorld w, BlockPos pos) {
        BlockState st = w.getBlockState(pos);
        return st.isOf(Blocks.FURNACE) || st.isOf(Blocks.SMOKER);
    }

    private SkillResult work(ClientPlayerEntity p, ClientWorld w, AbstractFurnaceScreenHandler h) {
        if (ticks % 5 != 0) return SkillResult.RUNNING; // a ritmo humano
        openTries = 0;
        ItemStack in = h.getSlot(INPUT).getStack();
        ItemStack out = h.getSlot(OUTPUT).getStack();
        if (!out.isEmpty() && (in.isEmpty() || out.getCount() >= 4 || finishing)) {
            int before = out.getCount();
            quickMove(h, OUTPUT, p);
            cooked += before - h.getSlot(OUTPUT).getStack().getCount();
            return SkillResult.RUNNING;
        }
        if (finishing) {
            emptyFurnace(h, p);
            p.closeHandledScreen();
            return SkillResult.RUNNING;
        }
        if (in.isEmpty()) {
            for (int i = PLAYER_FIRST; i <= PLAYER_LAST; i++) {
                if (isRaw(w, h.getSlot(i).getStack())) {
                    quickMove(h, i, p);
                    return SkillResult.RUNNING;
                }
            }
            finishing = true; // no queda nada crudo
            return SkillResult.RUNNING;
        }
        if (h.getSlot(FUEL).getStack().isEmpty() && !h.isBurning() && !addFuel(h, p, in.getCount())) finishing = true;
        return SkillResult.RUNNING;
    }

    /** Pone solo el combustible que hace falta, de a uno. */
    private boolean addFuel(AbstractFurnaceScreenHandler h, ClientPlayerEntity p, int meals) {
        int best = -1;
        for (int i = PLAYER_FIRST; i <= PLAYER_LAST; i++) {
            ItemStack st = h.getSlot(i).getStack();
            if (unitsPerItem(st) > 0 && (best < 0 || fuelRank(st) < fuelRank(h.getSlot(best).getStack()))) best = i;
        }
        if (best < 0) return false;
        ItemStack st = h.getSlot(best).getStack();
        int n = Math.min(st.getCount(), Math.min(12, (int) Math.ceil(meals / unitsPerItem(st))));
        click(h, best, 0, p);
        for (int k = 0; k < n; k++) click(h, FUEL, 1, p);
        if (!h.getCursorStack().isEmpty()) click(h, best, 0, p);
        return true;
    }

    private void emptyFurnace(AbstractFurnaceScreenHandler h, ClientPlayerEntity p) {
        for (int slot : new int[]{OUTPUT, INPUT, FUEL}) {
            if (!h.getSlot(slot).getStack().isEmpty()) quickMove(h, slot, p);
        }
    }

    private void quickMove(AbstractFurnaceScreenHandler h, int slot, ClientPlayerEntity p) {
        ctx.client.interactionManager.clickSlot(h.syncId, slot, 0, SlotActionType.QUICK_MOVE, p);
    }

    private void click(AbstractFurnaceScreenHandler h, int slot, int button, ClientPlayerEntity p) {
        ctx.client.interactionManager.clickSlot(h.syncId, slot, button, SlotActionType.PICKUP, p);
    }

    /** El horno propio se lleva para la proxima. */
    private SkillResult pickUp(ClientPlayerEntity p, ClientWorld w) {
        boolean take = placedByMe && furnace != null && SurvivalCrafter.getBestPickaxeTier(p) >= 0;
        if (take && isFurnace(w, furnace) && breaker.tick(p, furnace)) return SkillResult.RUNNING;
        if (take && SurvivalCrafter.countOf(p, Items.FURNACE) == 0 && ++pickupTicks < 60) {
            if (pickupTicks == 5) ctx.baritone.executeSafe("pickup");
            return SkillResult.RUNNING;
        }
        return cooked > 0 ? SkillResult.ok("cocine " + cooked + " de comida") : SkillResult.failed("no llegue a cocinar nada");
    }

    /** Suelta todo sin dejar comida adentro del horno. */
    public void cancel() {
        ClientPlayerEntity p = ctx.client.player;
        breaker.abort();
        ctx.crafter.abort(ctx.client);
        if (p != null && p.currentScreenHandler instanceof AbstractFurnaceScreenHandler h) {
            emptyFurnace(h, p);
            p.closeHandledScreen();
        }
        openTries = 0;
    }
}
