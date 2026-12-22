package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.ModKnowledge;
import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.PickaxeItem;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Cavar 3 bloques, taparse y esperar. Baritone solo camina hasta el lugar y despues sube. */
public class ShelterSkill extends GameSkill {
    private enum Phase { SEARCH, GO, CENTER, DIG, SEAL, WAIT, TUNNEL, CRAFT, EXIT }

    private static final int RADIUS = 8;
    private static final long DAY_CALM_MS = 45_000L;
    private static final long EXIT_MAX_MS = 40_000L;
    private static final List<String> PREFERRED_SEAL = List.of("dirt", "cobblestone", "cobbled_deepslate", "netherrack");

    private Phase phase = Phase.SEARCH;
    /** Donde estaban los pies antes de cavar. */
    private BlockPos column;
    private final Set<BlockPos> rejected = new HashSet<>();
    /** Se pidio de dia: no se espera al amanecer sino a que no haya enemigos. */
    private Boolean dayRequest;
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();
    private final SkillLogic.ActiveTimer phaseTime = new SkillLogic.ActiveTimer();
    private long calmSinceMs = -1;

    private BlockPos breakPos;
    private int breakTicks;
    private int breakNeeded;
    private int breakFails;
    private int sealTicks;
    private int sealAttempts;
    private boolean exitIssued;

    // Tunel nocturno: avanza hacia el destino bajo tierra, siempre encerrado
    private static final int MAX_CELLS = 96;
    /** Mobs no aparecen a menos de 24 bloques: con el tramo abierto mas corto que eso, no puede salir ninguno adentro. */
    private static final int PLUG_EVERY = 12;
    private static final int CELL_MAX_TICKS = 400;
    private static final int MIN_PICK_USES = 15;
    private static final int CRAFT_MAX_TICKS = 600;
    private final List<BlockPos> tunnel = new ArrayList<>();
    private BlockPos nextCell;
    private BlockPos plugCell;
    private int openCells;
    private int cellTicks;
    private int plugTicks;
    private int dirX;
    private int dirZ;
    private int ores;
    private BlockPos lastOre;
    private boolean tunnelDone;
    private boolean crafted;
    private int craftTicks;

    public ShelterSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        return s.overworld ? null : "solo se hacer refugios en el mundo normal";
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
        if (dayRequest == null) dayRequest = SkillLogic.isSafeDaytime(s.timeOfDay);
        quiet.reset();
        phaseTime.reset();
        calmSinceMs = -1;
        sealTicks = 0;
        sealAttempts = 0;
        if (phase == Phase.EXIT) {
            exitIssued = false;
            return;
        }
        // Lo ya cavado se aprovecha solo si sigue dentro de la misma columna
        if (inTunnel()) {
            phase = Phase.WAIT;
        } else if (column != null && insideColumn()) {
            phase = isSealed() ? Phase.WAIT : Phase.CENTER;
        } else {
            column = null;
            resetTunnel();
            phase = Phase.SEARCH;
        }
    }

    @Override
    public SkillResult tick(WorldState s) {
        ClientPlayerEntity player = ctx.client.player;
        if (player == null || ctx.client.world == null) return SkillResult.failed("no estoy en el mundo");
        return switch (phase) {
            case SEARCH -> search();
            case GO -> go(s, player);
            case CENTER -> center(s, player);
            case DIG -> dig(player);
            case SEAL -> seal(player);
            case WAIT -> waitInside(s);
            case TUNNEL -> tunnel(s, player);
            case CRAFT -> craft(s, player);
            case EXIT -> tunnel.isEmpty() ? exit(s, player) : exitTunnel(s, player);
        };
    }

    private void enter(Phase next) {
        releaseKeys();
        abortBreak();
        phase = next;
        phaseTime.reset();
        quiet.reset();
        sealTicks = 0;
        sealAttempts = 0;
        calmSinceMs = -1;
    }

    private SkillResult search() {
        column = findColumn();
        if (column == null) return SkillResult.failed("no hay suelo firme para cavar cerca");
        enter(Phase.GO);
        if (!ctx.client.player.getBlockPos().equals(column)) ctx.baritone.gotoExact(column);
        return SkillResult.RUNNING;
    }

    private SkillResult reject(String why) {
        rejected.add(column);
        column = null;
        enter(Phase.SEARCH);
        return rejected.size() >= 3 ? SkillResult.failed(why) : SkillResult.RUNNING;
    }

    private SkillResult go(WorldState s, ClientPlayerEntity player) {
        if (player.getBlockPos().equals(column) && player.isOnGround()) {
            ctx.baritone.cancel();
            enter(Phase.CENTER);
        } else if (quiet.update(s.nowMs, ctx.baritone.isPathing()) >= 6000L) {
            return reject("no pude llegar a un lugar donde cavar");
        }
        return SkillResult.RUNNING;
    }

    /** Hay que estar bien en el medio o el cuerpo queda apoyado en el bloque de al lado. */
    private SkillResult center(WorldState s, ClientPlayerEntity player) {
        if (!insideColumn()) {
            column = null;
            enter(Phase.SEARCH);
            return SkillResult.RUNNING;
        }
        if (offCenter(player) <= 0.15) {
            enter(Phase.DIG);
            return SkillResult.RUNNING;
        }
        if (phaseTime.tick(s.nowMs) >= 5000L) return reject("no pude acomodarme para cavar");
        aim(player, new Vec3d(column.getX() + 0.5, player.getEyeY(), column.getZ() + 0.5));
        ctx.client.options.sneakKey.setPressed(true);
        ctx.client.options.forwardKey.setPressed(true);
        return SkillResult.RUNNING;
    }

    private double offCenter(ClientPlayerEntity player) {
        return Math.max(Math.abs(player.getX() - column.getX() - 0.5), Math.abs(player.getZ() - column.getZ() - 0.5));
    }

    private boolean insideColumn() {
        BlockPos me = ctx.client.player.getBlockPos();
        return me.getX() == column.getX() && me.getZ() == column.getZ()
                && me.getY() <= column.getY() && me.getY() >= column.getY() - 3;
    }

    private SkillResult dig(ClientPlayerEntity player) {
        if (!player.isOnGround()) return SkillResult.RUNNING; // cayendo al hueco
        if (!insideColumn()) {
            column = null;
            enter(Phase.SEARCH);
            return SkillResult.RUNNING;
        }
        if (offCenter(player) > 0.2) {
            enter(Phase.CENTER);
            return SkillResult.RUNNING;
        }
        ClientWorld world = ctx.client.world;
        for (int depth = 1; depth <= 3; depth++) {
            BlockPos pos = column.down(depth);
            if (world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) continue;
            return breakTick(player, pos) ? SkillResult.RUNNING
                    : SkillResult.failed("no pude romper el bloque en " + pos.toShortString() + " (zona protegida?)");
        }
        if (player.getBlockY() == column.getY() - 3) enter(Phase.SEAL);
        return SkillResult.RUNNING;
    }

    /**
     * Rompe con los paquetes directamente: updateBlockBreakingProgress no avanza sin el click apretado y el
     * mouse capturado, porque el cliente cancela la rotura en cada tick.
     */
    private boolean breakTick(ClientPlayerEntity player, BlockPos pos) {
        ClientWorld world = ctx.client.world;
        BlockState state = world.getBlockState(pos);
        if (!pos.equals(breakPos)) {
            abortBreak();
            selectTool(player, state);
            breakPos = pos.toImmutable();
            breakTicks = -3; // que el server se entere del cambio de herramienta
            return true;
        }
        aim(player, Vec3d.ofCenter(pos));
        breakTicks++;
        if (breakTicks < 0) return true;
        if (breakTicks == 0) {
            float delta = state.calcBlockBreakingDelta(player, world, pos);
            if (delta <= 0) return false;
            breakNeeded = delta >= 1 ? 0 : (int) Math.ceil(1.0 / delta);
            sendBreak(player, PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos);
        } else if (breakNeeded > 0 && breakTicks == breakNeeded + 1) {
            sendBreak(player, PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos);
        } else if (breakTicks > breakNeeded + 30) {
            breakPos = null;
            return ++breakFails <= 3;
        }
        player.swingHand(Hand.MAIN_HAND);
        return true;
    }

    private static void sendBreak(ClientPlayerEntity player, PlayerActionC2SPacket.Action action, BlockPos pos) {
        player.networkHandler.sendPacket(new PlayerActionC2SPacket(action, pos, Direction.UP));
    }

    private void abortBreak() {
        ClientPlayerEntity player = ctx.client.player;
        if (breakPos != null && player != null && ctx.client.world != null
                && breakTicks >= 0 && !ctx.client.world.getBlockState(breakPos).isAir()) {
            sendBreak(player, PlayerActionC2SPacket.Action.ABORT_DESTROY_BLOCK, breakPos);
        }
        breakPos = null;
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
        select(player, best);
    }

    private static float score(ItemStack st, BlockState state) {
        float speed = st.getMiningSpeedMultiplier(state);
        return state.isToolRequired() && st.isSuitableFor(state) ? speed + 1000f : speed;
    }

    /** Deja ese slot del inventario en la mano. */
    private void select(ClientPlayerEntity player, int slot) {
        if (slot >= 9) {
            ctx.client.interactionManager.clickSlot(player.playerScreenHandler.syncId, slot, 7, SlotActionType.SWAP, player);
            slot = 7;
        }
        player.getInventory().selectedSlot = slot;
    }

    private boolean isSealed() {
        ClientWorld world = ctx.client.world;
        BlockPos cap = column.down();
        return ctx.client.player.getBlockY() == column.getY() - 3 && world.getBlockState(cap).isSolidBlock(world, cap);
    }

    private SkillResult seal(ClientPlayerEntity player) {
        if (!insideColumn() || player.getBlockY() != column.getY() - 3) {
            enter(Phase.CENTER);
            return SkillResult.RUNNING;
        }
        sealTicks++;
        // Esperar a que el server confirme: un bloque rechazado desaparece enseguida
        if (sealTicks % 12 != 0) return SkillResult.RUNNING;
        if (isSealed()) {
            enter(Phase.WAIT);
            return SkillResult.RUNNING;
        }
        BlockPos cap = column.down();
        int slot = findSealSlot(player, cap);
        if (slot < 0) {
            // Los drops de lo que cavo pueden tardar un momento en entrar al inventario
            return sealTicks < 60 ? SkillResult.RUNNING : SkillResult.failed("no tengo ningun bloque solido para taparme");
        }
        if (sealAttempts >= 8) return SkillResult.failed("no pude poner la tapa del refugio");
        Direction dir = Direction.fromHorizontal(sealAttempts++ % 4);
        select(player, slot);
        BlockPos wall = cap.offset(dir);
        Direction face = dir.getOpposite();
        Vec3d hit = Vec3d.ofCenter(wall).add(face.getOffsetX() * 0.5, 0.0, face.getOffsetZ() * 0.5);
        aim(player, hit);
        ctx.client.interactionManager.interactBlock(player, Hand.MAIN_HAND, new BlockHitResult(hit, face, wall, false));
        player.swingHand(Hand.MAIN_HAND);
        return SkillResult.RUNNING;
    }

    private int findSealSlot(ClientPlayerEntity player, BlockPos at) {
        int any = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().main.get(i);
            if (st.isEmpty() || !(st.getItem() instanceof BlockItem item)) continue;
            BlockState state = item.getBlock().getDefaultState();
            if (item.getBlock() instanceof FallingBlock || state.hasBlockEntity() || item.getBlock() == Blocks.CRAFTING_TABLE
                    || !state.isSolidBlock(ctx.client.world, at)) continue;
            if (PREFERRED_SEAL.contains(Registries.ITEM.getId(item).getPath())) return i;
            if (any < 0) any = i;
        }
        return any;
    }

    private SkillResult waitInside(WorldState s) {
        if (!insideColumn() && !inTunnel()) {
            column = null;
            resetTunnel();
            enter(Phase.SEARCH);
            return SkillResult.RUNNING;
        }
        if (tunnel.isEmpty() && !isSealed()) {
            enter(Phase.SEAL);
            return SkillResult.RUNNING;
        }
        boolean leave;
        if (dayRequest) {
            if (calmSinceMs < 0 || s.threatWithin(12)) calmSinceMs = s.nowMs;
            leave = s.nowMs - calmSinceMs >= DAY_CALM_MS;
        } else {
            leave = SkillLogic.isSafeDaytime(s.timeOfDay);
        }
        if (leave) {
            enter(Phase.EXIT);
            exitIssued = false;
        } else if (!dayRequest && !tunnelDone && ctx.tunnelAtNight) {
            if (tunnel.isEmpty()) ctx.say("tunel", "ya que es de noche, avanzo cavando un tunel hacia el campamento");
            enter(Phase.TUNNEL);
        } else if (!dayRequest && !crafted && tunnel.size() >= 2 && SurvivalCrafter.hasPendingCraft(ctx.client.player)) {
            ctx.say("taller", "aprovecho la noche y fabrico algo aca abajo");
            craftTicks = 0;
            enter(Phase.CRAFT);
        }
        return SkillResult.RUNNING;
    }

    /** En una celda ya hecha, o pasando a la proxima (una interrupcion puede caer justo ahi). */
    private boolean inTunnel() {
        if (column == null || ctx.client.player == null) return false;
        BlockPos me = ctx.client.player.getBlockPos();
        return tunnel.contains(me) || me.equals(nextCell);
    }

    private void resetTunnel() {
        tunnel.clear();
        nextCell = null;
        plugCell = null;
        openCells = 0;
        dirX = 0;
        dirZ = 0;
    }

    private BlockPos currentCell() {
        return tunnel.isEmpty() ? column.down(3) : tunnel.get(tunnel.size() - 1);
    }

    private SkillResult stopTunnel(String why) {
        tunnelDone = true;
        ctx.journal.log("TUNEL", "Paro a los " + tunnel.size() + "m: " + why);
        enter(Phase.WAIT);
        return SkillResult.RUNNING;
    }

    private String tunnelLimit(WorldState s) {
        if (SkillLogic.isSafeDaytime(s.timeOfDay)) return "ya es de dia";
        if (tunnel.size() >= MAX_CELLS) return "ya avance bastante";
        if (s.freeSlots < 4) return "inventario casi lleno";
        if (s.food <= 8) return "tengo que cuidar el hambre";
        if (s.distTo(ctx.memory.targetX(), ctx.memory.targetZ()) < 80) return "ya estoy cerca del campamento";
        if (s.pickTier >= 0 && !hasFreshPick()) return "se me esta por romper el pico";
        return null;
    }

    private boolean hasFreshPick() {
        for (ItemStack st : ctx.client.player.getInventory().main) {
            if (st.getItem() instanceof PickaxeItem && st.getMaxDamage() - st.getDamage() > MIN_PICK_USES) return true;
        }
        return false;
    }

    private SkillResult tunnel(WorldState s, ClientPlayerEntity player) {
        if (plugCell != null) return plug(player);
        ClientWorld world = ctx.client.world;
        BlockPos cell = currentCell();
        if (nextCell == null) {
            String limit = tunnelLimit(s);
            if (limit != null) return stopTunnel(limit);
            SkillLogic.Cells cells = cells(player);
            BlockPos ore = adjacentOre(cells, cell);
            if (ore != null) {
                if (!ore.equals(lastOre)) {
                    lastOre = ore;
                    ores++;
                }
                if (!breakTick(player, ore)) return stopTunnel("no pude romper la veta");
                return SkillResult.RUNNING;
            }
            int[] dir = TunnelPlan.next(cells, cell.getX(), cell.getY(), cell.getZ(),
                    ctx.memory.targetX() - cell.getX(), ctx.memory.targetZ() - cell.getZ(), dirX, dirZ);
            if (dir == null) return stopTunnel("mas adelante hay una cueva, agua o algo que no puedo picar");
            dirX = dir[0];
            dirZ = dir[1];
            nextCell = cell.add(dirX, 0, dirZ);
            cellTicks = 0;
        }
        if (++cellTicks > CELL_MAX_TICKS) return stopTunnel("me trabe cavando");
        for (BlockPos pos : List.of(nextCell.up(), nextCell)) {
            if (world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) continue;
            releaseKeys();
            return breakTick(player, pos) ? SkillResult.RUNNING : stopTunnel("no pude romper un bloque");
        }
        double off = Math.max(Math.abs(player.getX() - nextCell.getX() - 0.5), Math.abs(player.getZ() - nextCell.getZ() - 0.5));
        if (off > 0.18) {
            aim(player, new Vec3d(nextCell.getX() + 0.5, player.getEyeY(), nextCell.getZ() + 0.5));
            ctx.client.options.sneakKey.setPressed(off < 0.6); // frenar al llegar
            ctx.client.options.forwardKey.setPressed(true);
            return SkillResult.RUNNING;
        }
        releaseKeys();
        tunnel.add(nextCell);
        nextCell = null;
        if (++openCells >= PLUG_EVERY) {
            plugCell = cell;
            plugTicks = 0;
        }
        return SkillResult.RUNNING;
    }

    /** Tapa el tunel detras: dos bloques en la celda anterior. */
    private SkillResult plug(ClientPlayerEntity player) {
        ClientWorld world = ctx.client.world;
        abortBreak();
        // Un click cada 12 ticks, para ver si el server lo acepto
        if (plugTicks++ % 12 != 0) return SkillResult.RUNNING;
        BlockPos head = plugCell.up();
        boolean feetOk = world.getBlockState(plugCell).isSolidBlock(world, plugCell);
        if (feetOk && world.getBlockState(head).isSolidBlock(world, head)) {
            plugCell = null;
            openCells = 0;
            return SkillResult.RUNNING;
        }
        BlockPos target = feetOk ? head : plugCell;
        int slot = findSealSlot(player, target);
        if (slot < 0 || plugTicks > 120) {
            plugCell = null;
            return stopTunnel("no pude tapar el tunel atras");
        }
        select(player, slot);
        BlockPos floor = target.down();
        Vec3d hit = Vec3d.ofCenter(floor).add(0, 0.5, 0);
        aim(player, hit);
        ctx.client.interactionManager.interactBlock(player, Hand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, floor, false));
        player.swingHand(Hand.MAIN_HAND);
        return SkillResult.RUNNING;
    }

    private BlockPos adjacentOre(SkillLogic.Cells cells, BlockPos cell) {
        for (Direction d : Direction.Type.HORIZONTAL) {
            for (BlockPos pos : List.of(cell.offset(d), cell.up().offset(d))) {
                String id = Registries.BLOCK.getId(ctx.client.world.getBlockState(pos).getBlock()).getPath();
                if (id.endsWith("_ore") && TunnelPlan.oreSafe(cells, pos.getX(), pos.getY(), pos.getZ(),
                        d.getOffsetX(), d.getOffsetZ())) return pos;
            }
        }
        return null;
    }

    private SkillResult craft(WorldState s, ClientPlayerEntity player) {
        boolean pending = ctx.crafter.isBusy() || SurvivalCrafter.hasPendingCraft(player);
        if (!pending || ++craftTicks > CRAFT_MAX_TICKS) {
            crafted = true;
            ctx.crafter.abort(ctx.client);
            enter(Phase.WAIT);
            return SkillResult.RUNNING;
        }
        ctx.crafter.tick(ctx.client, ctx.baritone, null, false);
        return SkillResult.RUNNING;
    }

    private String tunnelSummary() {
        return "avance " + tunnel.size() + "m bajo tierra" + (ores > 0 ? " y pique " + ores + " vetas" : "");
    }

    /** Sube derecho desde donde termino el tunel. */
    private SkillResult exitTunnel(WorldState s, ClientPlayerEntity player) {
        if (s.sky && player.isOnGround() && player.getBlockY() > tunnel.get(0).getY()) return SkillResult.ok(tunnelSummary());
        if (phaseTime.tick(s.nowMs) >= EXIT_MAX_MS * 2) return SkillResult.ok(tunnelSummary() + ", pero me cuesta salir");
        if (!exitIssued || quiet.update(s.nowMs, ctx.baritone.isPathing()) >= 5000L) {
            exitIssued = true;
            quiet.reset();
            BlockPos cell = player.getBlockPos();
            int top = ctx.client.world.getTopY(Heightmap.Type.MOTION_BLOCKING, cell.getX(), cell.getZ());
            ctx.baritone.setModes(true, true, false);
            ctx.baritone.gotoExact(new BlockPos(cell.getX(), top, cell.getZ()));
        }
        return SkillResult.RUNNING;
    }

    private SkillResult exit(WorldState s, ClientPlayerEntity player) {
        if (player.getBlockY() >= column.getY() && player.isOnGround()) return SkillResult.ok("sali del refugio");
        if (phaseTime.tick(s.nowMs) >= EXIT_MAX_MS) return SkillResult.ok("paso el peligro, aunque me cuesta salir");
        BlockPos cap = column.down();
        ClientWorld world = ctx.client.world;
        if (!exitIssued && player.getBlockY() == column.getY() - 3 && world.getBlockState(cap).isSolidBlock(world, cap)) {
            breakTick(player, cap); // si no se puede, Baritone lo intenta al vencer el plazo
            if (breakFails <= 3) return SkillResult.RUNNING;
        }
        if (!exitIssued || quiet.update(s.nowMs, ctx.baritone.isPathing()) >= 5000L) {
            abortBreak();
            exitIssued = true;
            quiet.reset();
            ctx.baritone.setModes(true, true, false);
            ctx.baritone.gotoExact(column);
        }
        return SkillResult.RUNNING;
    }

    private BlockPos findColumn() {
        ClientPlayerEntity player = ctx.client.player;
        BlockPos me = player.getBlockPos();
        SkillLogic.Cells cells = cells(player);
        boolean haveSeal = findSealSlot(player, me) >= 0;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos pos = me.add(dx, dy, dz);
                    double d = pos.getSquaredDistance(me);
                    if (d >= bestDist || rejected.contains(pos)) continue;
                    if (!SkillLogic.shelterColumnOk(cells, pos.getX(), pos.getY(), pos.getZ())) continue;
                    if (!haveSeal && !givesSeal(pos)) continue;
                    best = pos;
                    bestDist = d;
                }
            }
        }
        return best;
    }

    /** Alguno de los tres bloques a cavar deja algo con que taparse. */
    private boolean givesSeal(BlockPos feet) {
        for (int depth = 1; depth <= 3; depth++) {
            BlockState st = ctx.client.world.getBlockState(feet.down(depth));
            if (st.isIn(BlockTags.DIRT) || st.isIn(BlockTags.BASE_STONE_OVERWORLD) || st.isOf(Blocks.COBBLESTONE)) {
                return true;
            }
        }
        return false;
    }

    private SkillLogic.Cells cells(ClientPlayerEntity player) {
        ClientWorld world = ctx.client.world;
        int pickTier = SurvivalCrafter.getBestPickaxeTier(player);
        BlockPos.Mutable p = new BlockPos.Mutable();
        return new SkillLogic.Cells() {
            @Override
            public boolean free(int x, int y, int z) {
                p.set(x, y, z);
                return world.getBlockState(p).getCollisionShape(world, p).isEmpty() && world.getFluidState(p).isEmpty();
            }

            @Override
            public boolean dry(int x, int y, int z) {
                return world.getFluidState(p.set(x, y, z)).isEmpty();
            }

            @Override
            public boolean falls(int x, int y, int z) {
                return world.getBlockState(p.set(x, y, z)).getBlock() instanceof FallingBlock;
            }

            @Override
            public boolean wall(int x, int y, int z) {
                p.set(x, y, z);
                BlockState st = world.getBlockState(p);
                return st.isSolidBlock(world, p) && st.getFluidState().isEmpty() && !(st.getBlock() instanceof FallingBlock)
                        && !st.hasBlockEntity() && st.createScreenHandlerFactory(world, p) == null;
            }

            @Override
            public boolean diggable(int x, int y, int z) {
                if (!wall(x, y, z)) return false;
                BlockState st = world.getBlockState(p.set(x, y, z));
                float hardness = st.getHardness(world, p);
                if (hardness < 0 || hardness > 5) return false;
                if (!st.isToolRequired()) return true;
                return pickTier >= 0 && st.isIn(BlockTags.PICKAXE_MINEABLE)
                        && ModKnowledge.requiredPickaxeTier(Registries.BLOCK.getId(st.getBlock()), true) <= pickTier;
            }
        };
    }

    private static void aim(ClientPlayerEntity player, Vec3d target) {
        double dx = target.x - player.getX();
        double dy = target.y - player.getEyeY();
        double dz = target.z - player.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        player.setYaw(yaw);
        player.setHeadYaw(yaw);
        player.setPitch(MathHelper.clamp(pitch, -90.0f, 90.0f));
    }

    private void releaseKeys() {
        if (ctx.client.options == null) return;
        ctx.client.options.forwardKey.setPressed(false);
        ctx.client.options.sneakKey.setPressed(false);
    }

    @Override
    public void cancel() {
        releaseKeys();
        abortBreak();
        if (phase == Phase.CRAFT) ctx.crafter.abort(ctx.client);
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 13L * 60_000L;
    }
}
