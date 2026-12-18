package com.localai.baritoneai;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;

import java.util.function.BiPredicate;

public class HouseBuilder {
    public static final int WIDTH = 5;
    public static final int HEIGHT = 4;
    public static final int LENGTH = 5;
    // y=0: 15 bloques (perimetro 16 - 1 puerta), y=1: 15, y=2: 16, y=3 (techo): 25 => 71
    public static final int TOTAL_SOLID_BLOCKS = 71;
    public static final int REQUIRED_READY_BLOCKS = 71;

    public enum EventType {
        NONE,
        STARTED,
        COMPLETED,
        PAUSED_NEED_BLOCKS,
        STALLED
    }

    public record HouseEvent(EventType type, BlockPos pos, int count) {
        public static HouseEvent none() {
            return new HouseEvent(EventType.NONE, null, 0);
        }
    }

    private enum State {
        IDLE,
        BUILDING
    }

    private State state = State.IDLE;
    private BlockPos plannedOrigin = null;
    private int lastPlacedCount = 0;
    private long lastProgressMs = 0L;
    private long lastCheckMs = 0L;
    private long nextAttemptMs = 0L;
    private boolean needsFlatterSite = false;
    private int stallRetries = 0;
    private boolean forceBuildRequested = false;

    public void reset() {
        state = State.IDLE;
        plannedOrigin = null;
        lastPlacedCount = 0;
        lastProgressMs = 0L;
        lastCheckMs = 0L;
        nextAttemptMs = 0L;
        needsFlatterSite = false;
        stallRetries = 0;
        forceBuildRequested = false;
    }

    public boolean isBuilding(BaritoneBridge baritone) {
        return state == State.BUILDING && baritone.isBuilding();
    }

    public boolean isStateBuilding() {
        return state == State.BUILDING;
    }

    public boolean needsFlatterGround() {
        return needsFlatterSite;
    }

    public BlockPos getPlannedOrigin() {
        return plannedOrigin;
    }

    public void requestBuildNow() {
        forceBuildRequested = true;
        nextAttemptMs = 0L;
    }

    public String getStatusSummary(ClientPlayerEntity player) {
        int ready = countReadyBuildingBlocks(player);
        int potential = countPotentialBuildingBlocks(player);
        if (state == State.BUILDING && plannedOrigin != null) {
            return "CONSTRUYENDO en " + plannedOrigin.toShortString() + " (" + lastPlacedCount + "/" + TOTAL_SOLID_BLOCKS + " bloques puestos)";
        }
        if (needsFlatterSite && ready >= 48) {
            return "BUSCANDO_TERRENO_PLANO (listos=" + ready + ", potenciales=" + potential + "/" + TOTAL_SOLID_BLOCKS + ")";
        }
        if (plannedOrigin != null) {
            return "PAUSADA en " + plannedOrigin.toShortString() + " (puestos=" + lastPlacedCount + "/" + TOTAL_SOLID_BLOCKS
                    + ", inv listos=" + ready + ", pot=" + potential + ")";
        }
        return "JUNTANDO_MATERIAL (listos=" + ready + ", potenciales=" + potential + "/" + TOTAL_SOLID_BLOCKS + ")";
    }

    public static boolean isBuildingBlockStack(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        return SurvivalCrafter.isPlanksStack(st)
                || st.getItem() == Items.COBBLESTONE
                || st.getItem() == Items.COBBLED_DEEPSLATE;
    }

    public static boolean isValidHouseBlock(BlockState state) {
        if (state == null || state.isAir()) return false;
        String p = Registries.BLOCK.getId(state.getBlock()).getPath();
        return p.endsWith("_planks")
                || p.equals("cobblestone")
                || p.equals("cobbled_deepslate")
                || p.equals("stone_bricks");
    }

    public static int countReadyBuildingBlocks(ClientPlayerEntity p) {
        if (p == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isBuildingBlockStack(st)) {
                total += st.getCount();
            }
        }
        return total;
    }

    public static int countPotentialBuildingBlocks(ClientPlayerEntity p) {
        if (p == null) return 0;
        return countReadyBuildingBlocks(p) + SurvivalCrafter.countLogs(p) * 4;
    }

    public static boolean isHouseShellCell(int x, int y, int z) {
        if (x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT || z < 0 || z >= LENGTH) return false;
        if (x == 2 && z == 0 && (y == 0 || y == 1)) return false;
        if (x >= 1 && x <= 3 && z >= 1 && z <= 3 && y >= 0 && y <= 2) return false;
        return true;
    }

    public static int countBuiltBlocks(ClientWorld w, BlockPos origin) {
        if (w == null || origin == null) return 0;
        int count = 0;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < LENGTH; z++) {
                    if (!isHouseShellCell(x, y, z)) continue;
                    pos.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
                    if (isValidHouseBlock(w.getBlockState(pos))) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    public HouseEvent tick(MinecraftClient client, BaritoneBridge baritone, AiConfig config,
                           BiPredicate<Integer, Integer> isDangerXZ) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null || !player.isAlive() || config.hasHome) {
            if (state == State.BUILDING) {
                reset();
            }
            return HouseEvent.none();
        }

        long now = System.currentTimeMillis();

        if (state == State.BUILDING) {
            if (plannedOrigin == null) {
                reset();
                return HouseEvent.none();
            }
            if ((now - lastCheckMs) < 2500L) {
                return HouseEvent.none();
            }
            lastCheckMs = now;

            int placed = countBuiltBlocks(world, plannedOrigin);
            if (placed > lastPlacedCount) {
                lastPlacedCount = placed;
                lastProgressMs = now;
            }

            BlockPos interior = plannedOrigin.add(2, 0, 2);
            boolean roofed = !world.isSkyVisible(interior) && !world.isSkyVisible(interior.up());
            boolean baritoneBuilding = baritone.isBuilding();

            if (placed >= 64 && roofed && (!baritoneBuilding || placed >= TOTAL_SOLID_BLOCKS)) {
                baritone.cancel();
                state = State.IDLE;
                plannedOrigin = null;
                needsFlatterSite = false;
                stallRetries = 0;
                forceBuildRequested = false;
                return new HouseEvent(EventType.COMPLETED, interior, placed);
            }

            if (!baritoneBuilding) {
                int remaining = Math.max(4, TOTAL_SOLID_BLOCKS - placed);
                if (countReadyBuildingBlocks(player) < remaining) {
                    state = State.IDLE;
                    nextAttemptMs = now + 20000L;
                    return new HouseEvent(EventType.PAUSED_NEED_BLOCKS, plannedOrigin, placed);
                }
                if (stallRetries < 2) {
                    stallRetries++;
                    if (startBuildAt(plannedOrigin, player, baritone)) {
                        lastProgressMs = now;
                        return HouseEvent.none();
                    }
                }
                state = State.IDLE;
                plannedOrigin = null;
                nextAttemptMs = now + 45000L;
                stallRetries = 0;
                return new HouseEvent(EventType.STALLED, null, placed);
            }

            if ((now - lastProgressMs) > 65000L) {
                baritone.cancel();
                state = State.IDLE;
                nextAttemptMs = now + 35000L;
                if (placed < 10) {
                    plannedOrigin = null;
                }
                return new HouseEvent(EventType.STALLED, plannedOrigin, placed);
            }
            return HouseEvent.none();
        }

        // State.IDLE
        if (now < nextAttemptMs) {
            return HouseEvent.none();
        }
        if (!forceBuildRequested && !config.wantsHouseGoal()) {
            return HouseEvent.none();
        }
        if (player.isInLava() || player.isSubmergedInWater() || !player.isOnGround()) {
            return HouseEvent.none();
        }

        int ready = countReadyBuildingBlocks(player);
        int needed = (plannedOrigin != null)
                ? Math.max(12, TOTAL_SOLID_BLOCKS - countBuiltBlocks(world, plannedOrigin))
                : REQUIRED_READY_BLOCKS;

        boolean allowForced = forceBuildRequested && ready >= 48;
        if (ready < needed && !allowForced) {
            forceBuildRequested = false;
            return HouseEvent.none();
        }
        if (!forceBuildRequested && SurvivalCrafter.getBestPickaxeTier(player) < 0) {
            return HouseEvent.none();
        }

        BlockPos site = null;
        if (plannedOrigin != null) {
            double dist = Math.hypot((plannedOrigin.getX() + 2) - player.getBlockX(),
                    (plannedOrigin.getZ() + 2) - player.getBlockZ());
            if (dist <= 40.0 && (isDangerXZ == null || !isDangerXZ.test(plannedOrigin.getX() + 2, plannedOrigin.getZ() + 2))) {
                site = plannedOrigin;
            } else {
                plannedOrigin = null;
            }
        }

        if (site == null) {
            site = findBuildSite(world, player, isDangerXZ);
        }

        if (site == null) {
            needsFlatterSite = true;
            nextAttemptMs = now + 15000L;
            forceBuildRequested = false;
            return HouseEvent.none();
        }

        needsFlatterSite = false;
        forceBuildRequested = false;
        baritone.cancel();

        if (startBuildAt(site, player, baritone)) {
            plannedOrigin = site;
            state = State.BUILDING;
            lastPlacedCount = countBuiltBlocks(world, site);
            lastProgressMs = now;
            lastCheckMs = now;
            stallRetries = 0;
            return new HouseEvent(EventType.STARTED, site, ready);
        } else {
            nextAttemptMs = now + 20000L;
            return HouseEvent.none();
        }
    }

    private boolean startBuildAt(BlockPos site, ClientPlayerEntity player, BaritoneBridge baritone) {
        BlockState fallbackWall = findPreferredPlanks(player);
        BlockState fallbackCobble = findPreferredCobble(player);
        if (fallbackWall == null) {
            fallbackWall = (fallbackCobble != null) ? fallbackCobble : Blocks.OAK_PLANKS.getDefaultState();
        }
        BlockState fallbackBase = (countCobble(player) >= 10 && fallbackCobble != null) ? fallbackCobble : fallbackWall;
        return baritone.startHouseBuild(site, fallbackWall, fallbackBase);
    }

    private BlockState findPreferredPlanks(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (SurvivalCrafter.isPlanksStack(st) && st.getItem() instanceof BlockItem bi) {
                return bi.getBlock().getDefaultState();
            }
        }
        return null;
    }

    private BlockState findPreferredCobble(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            Item it = st.getItem();
            if ((it == Items.COBBLESTONE || it == Items.COBBLED_DEEPSLATE) && it instanceof BlockItem bi) {
                return bi.getBlock().getDefaultState();
            }
        }
        return null;
    }

    private int countCobble(ClientPlayerEntity p) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            Item it = st.getItem();
            if (it == Items.COBBLESTONE || it == Items.COBBLED_DEEPSLATE) {
                total += st.getCount();
            }
        }
        return total;
    }

    private BlockPos findBuildSite(ClientWorld w, ClientPlayerEntity p, BiPredicate<Integer, Integer> isDangerXZ) {
        BlockPos me = p.getBlockPos();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dx = -12; dx <= 12; dx += 2) {
            for (int dz = -12; dz <= 12; dz += 2) {
                for (int dy = -2; dy <= 2; dy++) {
                    int ox = me.getX() + dx;
                    int oy = me.getY() + dy;
                    int oz = me.getZ() + dz;
                    if (oy <= w.getBottomY() + 2 || oy >= w.getTopY() - 6) continue;
                    if (isDangerXZ != null && isDangerXZ.test(ox + 2, oz + 2)) continue;
                    if (hasNearbyPlayerStructures(w, ox, oy, oz)) continue;

                    int clearCost = evaluateSiteCost(w, ox, oy, oz);
                    if (clearCost < 0) continue;

                    double dist = Math.hypot((ox + 2.0) - p.getX(), (oz + 2.0) - p.getZ());
                    double score = clearCost * 3.0 + dist;
                    if (score < bestScore) {
                        bestScore = score;
                        best = new BlockPos(ox, oy, oz);
                    }
                }
            }
        }
        return best;
    }

    private boolean hasNearbyPlayerStructures(ClientWorld w, int ox, int oy, int oz) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int x = ox - 6; x <= ox + 10; x += 2) {
            for (int z = oz - 6; z <= oz + 10; z += 2) {
                for (int y = oy - 2; y <= oy + 4; y += 2) {
                    pos.set(x, y, z);
                    Block b = w.getBlockState(pos).getBlock();
                    if (b == Blocks.AIR || b == Blocks.VOID_AIR || b == Blocks.CAVE_AIR) continue;
                    if (ModKnowledge.isProtectedStructureBlock(Registries.BLOCK.getId(b))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private int evaluateSiteCost(ClientWorld w, int ox, int oy, int oz) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        // Verificar fluidos en 5x5x5 (base oy-1 hasta techo oy+3)
        for (int y = oy - 1; y <= oy + 3; y++) {
            for (int x = ox; x < ox + WIDTH; x++) {
                for (int z = oz; z < oz + LENGTH; z++) {
                    pos.set(x, y, z);
                    if (!w.getFluidState(pos).isEmpty()) {
                        return -1;
                    }
                }
            }
        }

        // Piso (oy - 1, 5x5): al menos 23 bloques solidos no-hojas/no-troncos
        int solidFloor = 0;
        for (int x = ox; x < ox + WIDTH; x++) {
            for (int z = oz; z < oz + LENGTH; z++) {
                pos.set(x, oy - 1, z);
                BlockState fs = w.getBlockState(pos);
                String fp = Registries.BLOCK.getId(fs.getBlock()).getPath();
                if (!fp.endsWith("_leaves") && !fp.endsWith("_log") && !fp.endsWith("_stem")
                        && fs.isSolidBlock(w, pos)) {
                    solidFloor++;
                }
            }
        }
        if (solidFloor < 23) return -1;

        // Entrada frente a la puerta (ox+2, oy, oz-1)
        pos.set(ox + 2, oy - 1, oz - 1);
        if (!w.getBlockState(pos).isSolidBlock(w, pos)) return -1;
        for (int ey = oy; ey <= oy + 1; ey++) {
            pos.set(ox + 2, ey, oz - 1);
            if (!w.getFluidState(pos).isEmpty()) return -1;
            BlockState es = w.getBlockState(pos);
            if (!es.isAir() && es.isSolidBlock(w, pos)) return -1;
        }

        // Costo de despeje en volumen (oy..oy+3, 5x5)
        int solidToClear = 0;
        for (int y = oy; y <= oy + 3; y++) {
            for (int x = ox; x < ox + WIDTH; x++) {
                for (int z = oz; z < oz + LENGTH; z++) {
                    pos.set(x, y, z);
                    BlockState bs = w.getBlockState(pos);
                    if (!bs.isAir() && !bs.isReplaceable()) {
                        solidToClear++;
                        if (solidToClear > 12) return -1;
                    }
                }
            }
        }
        return solidToClear;
    }
}
