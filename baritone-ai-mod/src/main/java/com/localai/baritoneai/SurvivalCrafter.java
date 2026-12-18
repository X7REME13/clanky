package com.localai.baritoneai;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.AxeItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PickaxeItem;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.Registries;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.function.Predicate;

public class SurvivalCrafter {
    private enum State {
        IDLE,
        WAIT_2X2_OUT,
        OPEN_TABLE,
        WAIT_3X3_OUT
    }

    private static final int MIN_OUT_WAIT_TICKS = 3;
    private static final int MAX_OUT_WAIT_TICKS = 30;

    private State state = State.IDLE;
    private int waitTicks = 0;
    private int elapsedWaitTicks = 0;
    private long nextAllowedCraftMs = 0L;
    private long lastHotbarOrganizeMs = 0L;
    private String pendingCraftName = "";
    private BlockPos tablePos = null;

    public boolean isBusy() {
        return state != State.IDLE;
    }

    public void reset() {
        state = State.IDLE;
        waitTicks = 0;
        elapsedWaitTicks = 0;
        pendingCraftName = "";
        tablePos = null;
    }

    public static int getBestPickaxeTier(ClientPlayerEntity p) {
        if (p == null) return -1;
        int best = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && st.getItem() instanceof PickaxeItem pick) {
                int lvl = pick.getMaterial().getMiningLevel();
                if (lvl > best) best = lvl;
            }
        }
        return best;
    }

    public static int getBestSwordTier(ClientPlayerEntity p) {
        if (p == null) return -1;
        int best = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (st.isEmpty()) continue;
            if (st.getItem() instanceof SwordItem sword) {
                int lvl = sword.getMaterial().getMiningLevel();
                if (lvl > best) best = lvl;
            } else if (!(st.getItem() instanceof PickaxeItem) && !(st.getItem() instanceof AxeItem)) {
                float score = ModKnowledge.getMeleeWeaponScore(st);
                if (score >= 28.0f) {
                    int equiv = (score >= 35.0f) ? 3 : (score >= 33.5f ? 2 : (score >= 32.0f ? 1 : 0));
                    if (equiv > best) best = equiv;
                }
            }
        }
        return best;
    }

    public static int getBestAxeTier(ClientPlayerEntity p) {
        if (p == null) return -1;
        int best = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && st.getItem() instanceof AxeItem axe) {
                int lvl = axe.getMaterial().getMiningLevel();
                if (lvl > best) best = lvl;
            }
        }
        return best;
    }

    public static boolean hasSword(ClientPlayerEntity p) {
        return getBestSwordTier(p) >= 0;
    }

    public static boolean hasAxe(ClientPlayerEntity p) {
        return getBestAxeTier(p) >= 0;
    }

    public static String tierLabel(int tier) {
        return switch (tier) {
            case 0 -> "madera/oro (nivel 0)";
            case 1 -> "piedra (nivel 1)";
            case 2 -> "hierro (nivel 2)";
            case 3 -> "diamante (nivel 3)";
            case 4 -> "netherite (nivel 4)";
            default -> "NINGUNO (mano vacia)";
        };
    }

    public static boolean isLogStack(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        String path = Registries.ITEM.getId(st.getItem()).getPath();
        return path.endsWith("_log") || path.endsWith("_stem") || path.endsWith("_wood");
    }

    public static boolean isPlanksStack(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        String path = Registries.ITEM.getId(st.getItem()).getPath();
        return path.endsWith("_planks");
    }

    public static boolean isStickStack(ItemStack st) {
        return st != null && !st.isEmpty() && st.getItem() == Items.STICK;
    }

    public static boolean isStoneMaterialStack(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        Item it = st.getItem();
        return it == Items.COBBLESTONE || it == Items.COBBLED_DEEPSLATE || it == Items.BLACKSTONE;
    }

    public static int countStoneToolMaterial(ClientPlayerEntity p) {
        if (p == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isStoneMaterialStack(st)) total += st.getCount();
        }
        return total;
    }

    public static int countLogs(ClientPlayerEntity p) {
        if (p == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isLogStack(st)) total += st.getCount();
        }
        return total;
    }

    public static boolean isIronIngotStack(ItemStack st) {
        return st != null && !st.isEmpty() && st.getItem() == Items.IRON_INGOT;
    }

    public static int countIronIngots(ClientPlayerEntity p) {
        if (p == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isIronIngotStack(st)) total += st.getCount();
        }
        return total;
    }

    public static int countPlanks(ClientPlayerEntity p) {
        if (p == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isPlanksStack(st)) total += st.getCount();
        }
        return total;
    }

    public void tick(MinecraftClient client, BaritoneBridge baritone, AiConfig config, boolean houseBuilding) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null || client.interactionManager == null || !player.isAlive()) {
            reset();
            return;
        }
        if (player.isInLava() || player.isSubmergedInWater()) {
            if (state != State.IDLE) {
                if (player.currentScreenHandler instanceof CraftingScreenHandler) {
                    player.closeHandledScreen();
                }
                reset();
            }
            return;
        }

        long now = System.currentTimeMillis();

        switch (state) {
            case WAIT_2X2_OUT -> {
                elapsedWaitTicks++;
                if (elapsedWaitTicks < MIN_OUT_WAIT_TICKS) {
                    return;
                }
                ScreenHandler sh = player.playerScreenHandler;
                if (!sh.getSlot(0).getStack().isEmpty()) {
                    boolean ok = collectOutputAndClearGrid(client, player, sh, 1, 4);
                    nextAllowedCraftMs = now + (ok ? 500L : 8000L);
                    if (ok) {
                        organizeHotbar(client, !houseBuilding, !houseBuilding);
                    }
                    reset();
                    return;
                }
                if (elapsedWaitTicks >= MAX_OUT_WAIT_TICKS) {
                    System.out.println("[BaritoneAI] Timeout esperando salida 2x2 para " + pendingCraftName);
                    DecisionLogger.log("CRAFTEO_ERR", "Timeout 2x2 esperando salida para " + pendingCraftName);
                    clearGridSlots(client, player, sh, 1, 4);
                    nextAllowedCraftMs = now + 8000L;
                    reset();
                }
            }
            case OPEN_TABLE -> {
                if (!(player.currentScreenHandler instanceof CraftingScreenHandler csh)) {
                    if (waitTicks-- > 0) return;
                    String tStr = (tablePos != null) ? tablePos.toShortString() : "?";
                    System.out.println("[BaritoneAI] No se abrio la mesa de crafteo a tiempo en " + tStr);
                    DecisionLogger.log("CRAFTEO_ERR", "No se abrio mesa en " + tStr + " para " + pendingCraftName);
                    nextAllowedCraftMs = now + 8000L;
                    reset();
                    return;
                }
                if (!fill3x3Recipe(client, player, csh, pendingCraftName)) {
                    clearGridSlots(client, player, csh, 1, 9);
                    player.closeHandledScreen();
                    DecisionLogger.log("CRAFTEO_ERR", "No se pudo llenar grilla 3x3 para " + pendingCraftName);
                    nextAllowedCraftMs = now + 8000L;
                    reset();
                    return;
                }
                state = State.WAIT_3X3_OUT;
                elapsedWaitTicks = 0;
            }
            case WAIT_3X3_OUT -> {
                ScreenHandler sh = player.currentScreenHandler;
                if (!(sh instanceof CraftingScreenHandler)) {
                    DecisionLogger.log("CRAFTEO_ERR", "Pantalla de crafteo cerrada antes de completar " + pendingCraftName);
                    nextAllowedCraftMs = now + 6000L;
                    reset();
                    return;
                }
                elapsedWaitTicks++;
                if (elapsedWaitTicks < MIN_OUT_WAIT_TICKS) {
                    return;
                }
                if (!sh.getSlot(0).getStack().isEmpty()) {
                    boolean ok = collectOutputAndClearGrid(client, player, sh, 1, 9);
                    player.closeHandledScreen();
                    nextAllowedCraftMs = now + (ok ? 500L : 8000L);
                    if (ok) {
                        organizeHotbar(client, !houseBuilding, !houseBuilding);
                    }
                    reset();
                    return;
                }
                if (elapsedWaitTicks >= MAX_OUT_WAIT_TICKS) {
                    System.out.println("[BaritoneAI] Timeout esperando salida 3x3 para " + pendingCraftName);
                    DecisionLogger.log("CRAFTEO_ERR", "Timeout 3x3 esperando salida para " + pendingCraftName);
                    clearGridSlots(client, player, sh, 1, 9);
                    player.closeHandledScreen();
                    nextAllowedCraftMs = now + 8000L;
                    reset();
                }
            }
            case IDLE -> {
                if (client.currentScreen == null && (now - lastHotbarOrganizeMs) >= 5000L) {
                    lastHotbarOrganizeMs = now;
                    organizeHotbar(client, false, !houseBuilding);
                }
                if (houseBuilding) return;
                if (now < nextAllowedCraftMs) return;
                if (client.currentScreen != null) return;
                tryStartNextCraft(client, player, world, baritone, config, now);
            }
        }
    }

    private boolean collectOutputAndClearGrid(MinecraftClient client, ClientPlayerEntity player,
                                              ScreenHandler sh, int gridStart, int gridEnd) {
        boolean crafted = false;
        if (!sh.getSlot(0).getStack().isEmpty()) {
            String itemName = sh.getSlot(0).getStack().getName().getString();
            client.interactionManager.clickSlot(sh.syncId, 0, 0, SlotActionType.QUICK_MOVE, player);
            crafted = true;
            System.out.println("[BaritoneAI] Crafteo -> " + pendingCraftName + " (" + itemName + ")");
            DecisionLogger.log("CRAFTEO", pendingCraftName + " (" + itemName + ")");
            if (client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(Text.literal("§a[Clanky] §7Crafteo: §f" + itemName));
            }
        }
        clearGridSlots(client, player, sh, gridStart, gridEnd);
        return crafted;
    }

    private void clearGridSlots(MinecraftClient client, ClientPlayerEntity player,
                                ScreenHandler sh, int gridStart, int gridEnd) {
        int invStart = (sh instanceof CraftingScreenHandler) ? 10 : 9;
        int invEnd = (sh instanceof CraftingScreenHandler) ? 45 : 44;
        if (!sh.getCursorStack().isEmpty()) {
            returnCursorToInventory(client, player, sh, invStart, invEnd, -1);
        }
        for (int s = gridStart; s <= gridEnd; s++) {
            if (!sh.getSlot(s).getStack().isEmpty()) {
                client.interactionManager.clickSlot(sh.syncId, s, 0, SlotActionType.QUICK_MOVE, player);
            }
        }
    }

    private void tryStartNextCraft(MinecraftClient client, ClientPlayerEntity player, ClientWorld world,
                                   BaritoneBridge baritone, AiConfig config, long now) {
        int bestPick = getBestPickaxeTier(player);
        int bestSword = getBestSwordTier(player);
        int bestAxe = getBestAxeTier(player);

        int logs = countLogs(player);
        int planks = countPlanks(player);
        int sticks = countMatching(player, SurvivalCrafter::isStickStack);
        int stoneMats = countStoneToolMaterial(player);
        int ironIngots = countIronIngots(player);
        int readyHouseBlocks = HouseBuilder.countReadyBuildingBlocks(player);

        boolean needIronPick = bestPick < 2 && ironIngots >= 3;
        boolean needStonePick = bestPick < 1 && !needIronPick && stoneMats >= 3;
        boolean needWoodPick = bestPick < 0 && !needStonePick && !needIronPick;
        boolean needIronSword = bestSword < 2 && ironIngots >= 2 && bestPick >= 2;
        boolean needStoneSword = bestSword < 1 && !needIronSword && stoneMats >= 2 && bestPick >= 1;
        boolean needWoodSword = bestSword < 0 && !needStoneSword && !needIronSword && bestPick >= 0;
        boolean needIronAxe = bestAxe < 2 && ironIngots >= 3 && bestPick >= 2;
        boolean needStoneAxe = bestAxe < 1 && !needIronAxe && stoneMats >= 3 && bestPick >= 1;
        boolean needWoodAxe = bestAxe < 0 && !needStoneAxe && !needIronAxe && bestPick >= 0;

        boolean needAnyTool = needIronPick || needStonePick || needWoodPick
                || needIronSword || needStoneSword || needWoodSword
                || needIronAxe || needStoneAxe || needWoodAxe;

        boolean needHousePlanks = (config != null && !config.hasHome && config.wantsHouseGoal())
                && logs > 0
                && readyHouseBlocks < (HouseBuilder.TOTAL_SOLID_BLOCKS + 8);

        boolean needFurnace = bestPick >= 1 && stoneMats >= 11 && countItem(player, Items.FURNACE) == 0;
        boolean needShield = ironIngots >= 1 && planks >= 6 && countItem(player, Items.SHIELD) == 0;
        boolean needIronHelm = ironIngots >= 5 && !hasAnyArmorInSlot(player, 3);
        boolean needIronChest = ironIngots >= 8 && !hasAnyArmorInSlot(player, 2);
        boolean needIronLegs = ironIngots >= 7 && !hasAnyArmorInSlot(player, 1);
        boolean needIronBoots = ironIngots >= 4 && !hasAnyArmorInSlot(player, 0);
        boolean needBed = planks >= 3 && countWool(player) >= 3 && !hasBed(player);
        boolean needExtraCraft = needFurnace || needShield || needIronChest || needIronLegs || needIronHelm || needIronBoots || needBed;
        if (!needAnyTool && !needHousePlanks && !needExtraCraft) return;

        // 1. Logs -> Planks (2x2 directo, en lote controlado)
        if (logs > 0 && ((needAnyTool && planks < 12) || (!needAnyTool && needHousePlanks))) {
            int emptySlots = countEmptyMainSlots(player);
            if (emptySlots > 0 || hasPartialPlanksStack(player)) {
                int desiredLogs;
                if (needAnyTool && planks < 12) {
                    desiredLogs = Math.max(1, Math.min(4, (12 - planks + 3) / 4));
                } else {
                    int missingBlocks = Math.max(4, (HouseBuilder.TOTAL_SOLID_BLOCKS + 8) - readyHouseBlocks);
                    desiredLogs = Math.max(1, Math.min(8, (missingBlocks + 3) / 4));
                }
                if (emptySlots == 0) {
                    desiredLogs = 1;
                }
                if (start2x2BatchSingleSlot(client, player, "planks", 9, 44,
                        SurvivalCrafter::isLogStack, 1, desiredLogs, now)) {
                    return;
                }
            }
        }

        if (!needAnyTool && !needExtraCraft) return;

        // 2. Planks -> Sticks (2x2 directo)
        if (sticks < 4 && planks >= 2) {
            if (start2x2Direct(client, player, "stick", 9, 44,
                    SurvivalCrafter::isPlanksStack, new int[]{1, 3}, null, null, now)) {
                return;
            }
        }

        // Verificar si tenemos materiales suficientes para algun craft 3x3
        String target3x3 = null;
        if (needIronPick && ironIngots >= 3 && sticks >= 2) target3x3 = "iron_pickaxe";
        else if (needStonePick && stoneMats >= 3 && sticks >= 2) target3x3 = "stone_pickaxe";
        else if (needWoodPick && planks >= 3 && sticks >= 2) target3x3 = "wooden_pickaxe";
        else if (needIronSword && ironIngots >= 2 && sticks >= 1) target3x3 = "iron_sword";
        else if (needStoneSword && stoneMats >= 2 && sticks >= 1) target3x3 = "stone_sword";
        else if (needWoodSword && planks >= 2 && sticks >= 1) target3x3 = "wooden_sword";
        else if (needIronAxe && ironIngots >= 3 && sticks >= 2) target3x3 = "iron_axe";
        else if (needStoneAxe && stoneMats >= 3 && sticks >= 2) target3x3 = "stone_axe";
        else if (needWoodAxe && planks >= 3 && sticks >= 2) target3x3 = "wooden_axe";

        if (target3x3 == null && needShield) target3x3 = "shield";
        if (target3x3 == null && needIronChest) target3x3 = "iron_chestplate";
        if (target3x3 == null && needIronLegs) target3x3 = "iron_leggings";
        if (target3x3 == null && needIronHelm) target3x3 = "iron_helmet";
        if (target3x3 == null && needIronBoots) target3x3 = "iron_boots";
        if (target3x3 == null && needBed) target3x3 = "bed";
        if (target3x3 == null && needFurnace) target3x3 = "furnace";
        if (target3x3 == null) return;

        BlockPos nearbyTable = findReachableCraftingTable(world, player);

        // 3. Craftear mesa 3x3 en 2x2 si no hay una alcanzable ni en inventario
        if (nearbyTable == null && countItem(player, Items.CRAFTING_TABLE) == 0) {
            if (planks >= 4) {
                start2x2Direct(client, player, "crafting_table", 9, 44,
                        SurvivalCrafter::isPlanksStack, new int[]{1, 2, 3, 4}, null, null, now);
            } else {
                BlockPos slightlyFarTable = findNearbyCraftingTableInRange(world, player, 9.0);
                if (slightlyFarTable != null) {
                    baritone.gotoNear(slightlyFarTable, 2);
                    nextAllowedCraftMs = now + 3500L;
                }
            }
            return;
        }

        // 4. Apoyar mesa de crafteo en piso seco (incluyendo sobre pasto/flores reemplazables)
        if (nearbyTable == null) {
            int tableInvSlot = findItemSlot(player, Items.CRAFTING_TABLE);
            BlockPos placeGround = findDryGroundToPlaceTable(world, player);
            if (tableInvSlot >= 0 && placeGround != null) {
                baritone.cancel();
                releaseSneak(client, player);
                if (tableInvSlot >= 9) {
                    client.interactionManager.clickSlot(player.playerScreenHandler.syncId, tableInvSlot, 7, SlotActionType.SWAP, player);
                    tableInvSlot = 7;
                }
                player.getInventory().selectedSlot = tableInvSlot;
                if (player.getMainHandStack().isOf(Items.CRAFTING_TABLE)) {
                    Vec3d hitPos = Vec3d.ofCenter(placeGround).add(0.0, 0.5, 0.0);
                    aimAt(player, hitPos);
                    ActionResult res = client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                            new BlockHitResult(hitPos, Direction.UP, placeGround, false));
                    player.swingHand(Hand.MAIN_HAND);
                    if (res.isAccepted()) {
                        nextAllowedCraftMs = now + 800L;
                        System.out.println("[BaritoneAI] Mesa de crafteo colocada en " + placeGround.up().toShortString());
                        DecisionLogger.log("CRAFTEO", "Mesa colocada en " + placeGround.up().toShortString());
                    } else {
                        nextAllowedCraftMs = now + 3000L;
                        DecisionLogger.log("CRAFTEO_ERR", "interactBlock rechazo colocar mesa en " + placeGround.up().toShortString());
                    }
                } else {
                    nextAllowedCraftMs = now + 2000L;
                }
            } else {
                nextAllowedCraftMs = now + 5000L;
                DecisionLogger.log("CRAFTEO_ERR", "Sin terreno seco cercano para colocar mesa de crafteo");
            }
            return;
        }

        // 5. Abrir mesa y craftear herramienta 3x3 por slots directos
        baritone.cancel();
        releaseSneak(client, player);
        Direction hitFace = bestInteractFace(player, nearbyTable);
        Vec3d hitPos = Vec3d.ofCenter(nearbyTable).add(
                hitFace.getOffsetX() * 0.5, hitFace.getOffsetY() * 0.5, hitFace.getOffsetZ() * 0.5);
        aimAt(player, hitPos);
        pendingCraftName = target3x3;
        tablePos = nearbyTable;
        state = State.OPEN_TABLE;
        waitTicks = 30;
        client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                new BlockHitResult(hitPos, hitFace, nearbyTable, false));
        player.swingHand(Hand.MAIN_HAND);
    }

    private boolean start2x2BatchSingleSlot(MinecraftClient client, ClientPlayerEntity player, String name,
                                            int invStart, int invEnd, Predicate<ItemStack> matcher,
                                            int targetSlot, int maxCount, long now) {
        ScreenHandler sh = player.playerScreenHandler;
        clearGridSlots(client, player, sh, 1, 4);
        if (!sh.getCursorStack().isEmpty()) return false;

        int src = -1;
        for (int i = invStart; i <= invEnd && i < sh.slots.size(); i++) {
            ItemStack cand = sh.slots.get(i).getStack();
            if (matcher.test(cand)) {
                if (src < 0) src = i;
                if (Registries.ITEM.getId(cand.getItem()).getNamespace().equals("minecraft")) {
                    src = i;
                    break;
                }
            }
        }
        if (src < 0) return false;

        client.interactionManager.clickSlot(sh.syncId, src, 0, SlotActionType.PICKUP, player);
        if (sh.getCursorStack().isEmpty()) return false;

        int cursorCount = sh.getCursorStack().getCount();
        int toPlace = Math.max(1, Math.min(maxCount, cursorCount));
        if (cursorCount <= toPlace) {
            client.interactionManager.clickSlot(sh.syncId, targetSlot, 0, SlotActionType.PICKUP, player);
        } else {
            for (int k = 0; k < toPlace; k++) {
                if (sh.getCursorStack().isEmpty()) break;
                client.interactionManager.clickSlot(sh.syncId, targetSlot, 1, SlotActionType.PICKUP, player);
            }
        }
        if (!sh.getCursorStack().isEmpty()) {
            returnCursorToInventory(client, player, sh, invStart, invEnd, src);
        }
        if (sh.getSlot(targetSlot).getStack().isEmpty()) {
            clearGridSlots(client, player, sh, 1, 4);
            return false;
        }
        pendingCraftName = name + " x" + toPlace;
        state = State.WAIT_2X2_OUT;
        elapsedWaitTicks = 0;
        nextAllowedCraftMs = now + 500L;
        return true;
    }

    private boolean start2x2Direct(MinecraftClient client, ClientPlayerEntity player, String name,
                                   int invStart, int invEnd,
                                   Predicate<ItemStack> m1, int[] slots1,
                                   Predicate<ItemStack> m2, int[] slots2, long now) {
        ScreenHandler sh = player.playerScreenHandler;
        clearGridSlots(client, player, sh, 1, 4);
        if (!sh.getCursorStack().isEmpty()) return false;
        if (!placeItemsIntoGrid(client, player, sh, invStart, invEnd, m1, slots1)) {
            clearGridSlots(client, player, sh, 1, 4);
            return false;
        }
        if (m2 != null && slots2 != null && !placeItemsIntoGrid(client, player, sh, invStart, invEnd, m2, slots2)) {
            clearGridSlots(client, player, sh, 1, 4);
            return false;
        }
        pendingCraftName = name;
        state = State.WAIT_2X2_OUT;
        elapsedWaitTicks = 0;
        nextAllowedCraftMs = now + 500L;
        return true;
    }

    private boolean fill3x3Recipe(MinecraftClient client, ClientPlayerEntity player,
                                  CraftingScreenHandler sh, String recipeName) {
        clearGridSlots(client, player, sh, 1, 9);
        if (!sh.getCursorStack().isEmpty()) return false;
        return switch (recipeName) {
            case "iron_pickaxe" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{1, 2, 3})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{5, 8});
            case "stone_pickaxe" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStoneMaterialStack, new int[]{1, 2, 3})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{5, 8});
            case "wooden_pickaxe" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isPlanksStack, new int[]{1, 2, 3})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{5, 8});
            case "iron_sword" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{2, 5})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{8});
            case "stone_sword" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStoneMaterialStack, new int[]{2, 5})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{8});
            case "wooden_sword" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isPlanksStack, new int[]{2, 5})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{8});
            case "iron_axe" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{1, 2, 4})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{5, 8});
            case "stone_axe" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStoneMaterialStack, new int[]{1, 2, 4})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{5, 8});
            case "wooden_axe" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isPlanksStack, new int[]{1, 2, 4})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStickStack, new int[]{5, 8});
            case "furnace" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isStoneMaterialStack, new int[]{1, 2, 3, 4, 6, 7, 8, 9});
            case "shield" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{2})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isPlanksStack, new int[]{1, 3, 4, 5, 6, 8});
            case "iron_helmet" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{1, 2, 3, 4, 6});
            case "iron_chestplate" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{1, 3, 4, 5, 6, 7, 8, 9});
            case "iron_leggings" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{1, 2, 3, 4, 6, 7, 9});
            case "iron_boots" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isIronIngotStack, new int[]{4, 6, 7, 9});
            case "bed" ->
                    placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isWoolStack, new int[]{1, 2, 3})
                            && placeItemsIntoGrid(client, player, sh, 10, 45, SurvivalCrafter::isPlanksStack, new int[]{4, 5, 6});
            default -> false;
        };
    }

    private static boolean isWoolStack(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        return Registries.ITEM.getId(st.getItem()).getPath().endsWith("_wool");
    }

    private int countWool(ClientPlayerEntity p) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isWoolStack(st)) total += st.getCount();
        }
        return total;
    }

    private boolean hasBed(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && Registries.ITEM.getId(st.getItem()).getPath().endsWith("_bed")) return true;
        }
        return false;
    }

    private boolean hasAnyArmorInSlot(ClientPlayerEntity p, int armorSlot) {
        if (!p.getInventory().armor.get(armorSlot).isEmpty()) return true;
        return false;
    }

    private boolean placeItemsIntoGrid(MinecraftClient client, ClientPlayerEntity player, ScreenHandler sh,
                                       int invStart, int invEnd, Predicate<ItemStack> matcher, int[] targets) {
        int available = 0;
        for (int i = invStart; i <= invEnd && i < sh.slots.size(); i++) {
            ItemStack st = sh.slots.get(i).getStack();
            if (matcher.test(st)) available += st.getCount();
        }
        if (available < targets.length) return false;

        int placed = 0;
        int originSlot = -1;
        while (placed < targets.length) {
            if (sh.getCursorStack().isEmpty()) {
                int src = -1;
                for (int i = invStart; i <= invEnd && i < sh.slots.size(); i++) {
                    if (matcher.test(sh.slots.get(i).getStack())) {
                        src = i;
                        break;
                    }
                }
                if (src < 0) break;
                originSlot = src;
                client.interactionManager.clickSlot(sh.syncId, src, 0, SlotActionType.PICKUP, player);
            }
            if (sh.getCursorStack().isEmpty()) break;
            client.interactionManager.clickSlot(sh.syncId, targets[placed], 1, SlotActionType.PICKUP, player);
            placed++;
        }

        if (!sh.getCursorStack().isEmpty()) {
            returnCursorToInventory(client, player, sh, invStart, invEnd, originSlot);
        }
        return placed == targets.length;
    }

    private void returnCursorToInventory(MinecraftClient client, ClientPlayerEntity player, ScreenHandler sh,
                                         int invStart, int invEnd, int preferredSlot) {
        if (preferredSlot >= invStart && preferredSlot <= invEnd && preferredSlot < sh.slots.size()) {
            ItemStack dest = sh.slots.get(preferredSlot).getStack();
            if (dest.isEmpty() || ItemStack.canCombine(dest, sh.getCursorStack())) {
                client.interactionManager.clickSlot(sh.syncId, preferredSlot, 0, SlotActionType.PICKUP, player);
            }
        }
        for (int i = invStart; !sh.getCursorStack().isEmpty() && i <= invEnd && i < sh.slots.size(); i++) {
            ItemStack dest = sh.slots.get(i).getStack();
            if (ItemStack.canCombine(dest, sh.getCursorStack()) && dest.getCount() < dest.getMaxCount()) {
                client.interactionManager.clickSlot(sh.syncId, i, 0, SlotActionType.PICKUP, player);
            }
        }
        for (int i = invStart; !sh.getCursorStack().isEmpty() && i <= invEnd && i < sh.slots.size(); i++) {
            if (sh.slots.get(i).getStack().isEmpty()) {
                client.interactionManager.clickSlot(sh.syncId, i, 0, SlotActionType.PICKUP, player);
            }
        }
    }

    public void organizeHotbar(MinecraftClient client, boolean forceSelectTool, boolean allowAutoSelect) {
        ClientPlayerEntity p = client.player;
        if (p == null || client.interactionManager == null || client.currentScreen != null) return;
        if (p.isUsingItem() || client.interactionManager.isBreakingBlock()) return;

        moveBestToolToHotbarSlot(client, p, 0, st -> st.getItem() instanceof PickaxeItem,
                st -> ((PickaxeItem) st.getItem()).getMaterial().getMiningLevel());
        moveBestToolToHotbarSlot(client, p, 1,
                st -> st.getItem() instanceof SwordItem
                        || (!(st.getItem() instanceof PickaxeItem) && !(st.getItem() instanceof AxeItem)
                        && ModKnowledge.getMeleeWeaponScore(st) >= 28.0f),
                st -> Math.round(ModKnowledge.getMeleeWeaponScore(st) * 10.0f));
        moveBestToolToHotbarSlot(client, p, 2, st -> st.getItem() instanceof AxeItem,
                st -> ((AxeItem) st.getItem()).getMaterial().getMiningLevel());

        if (allowAutoSelect && (forceSelectTool || (p.getMainHandStack().isEmpty() && !p.handSwinging))) {
            if (p.getInventory().main.get(0).getItem() instanceof PickaxeItem) {
                p.getInventory().selectedSlot = 0;
            } else if (ModKnowledge.getMeleeWeaponScore(p.getInventory().main.get(1)) >= 28.0f) {
                p.getInventory().selectedSlot = 1;
            } else if (p.getInventory().main.get(2).getItem() instanceof AxeItem) {
                p.getInventory().selectedSlot = 2;
            }
        }
    }

    private void moveBestToolToHotbarSlot(MinecraftClient client, ClientPlayerEntity p, int targetHotbar,
                                          Predicate<ItemStack> matcher,
                                          java.util.function.ToIntFunction<ItemStack> scorer) {
        int bestSlot = -1;
        int bestScore = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (matcher.test(st)) {
                int sc = scorer.applyAsInt(st);
                if (sc > bestScore || (sc == bestScore && i == targetHotbar)) {
                    bestScore = sc;
                    bestSlot = i;
                }
            }
        }
        if (bestSlot >= 0 && bestSlot != targetHotbar) {
            int containerSlot = (bestSlot < 9) ? (36 + bestSlot) : bestSlot;
            client.interactionManager.clickSlot(p.playerScreenHandler.syncId, containerSlot, targetHotbar,
                    SlotActionType.SWAP, p);
        }
    }

    private int countMatching(ClientPlayerEntity p, Predicate<ItemStack> matcher) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (matcher.test(st)) total += st.getCount();
        }
        return total;
    }

    private int countItem(ClientPlayerEntity p, Item item) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && st.getItem() == item) total += st.getCount();
        }
        return total;
    }

    private int findItemSlot(ClientPlayerEntity p, Item item) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && st.getItem() == item) return i;
        }
        return -1;
    }

    private int countEmptyMainSlots(ClientPlayerEntity p) {
        int empty = 0;
        for (int i = 0; i < 36; i++) {
            if (p.getInventory().main.get(i).isEmpty()) empty++;
        }
        return empty;
    }

    private boolean hasPartialPlanksStack(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (isPlanksStack(st) && st.getCount() <= st.getMaxCount() - 4) {
                return true;
            }
        }
        return false;
    }

    private void releaseSneak(MinecraftClient client, ClientPlayerEntity player) {
        if (client.options != null) {
            client.options.sneakKey.setPressed(false);
        }
        player.setSneaking(false);
    }

    private BlockPos findReachableCraftingTable(ClientWorld w, ClientPlayerEntity player) {
        return findNearbyCraftingTableInRange(w, player, 4.2);
    }

    private BlockPos findNearbyCraftingTableInRange(ClientWorld w, ClientPlayerEntity player, double maxReach) {
        BlockPos center = player.getBlockPos();
        Vec3d eye = player.getEyePos();
        int r = (int) Math.ceil(maxReach);
        double maxSq = maxReach * maxReach;
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (w.getBlockState(pos).isOf(Blocks.CRAFTING_TABLE)) {
                        double dSq = eye.squaredDistanceTo(Vec3d.ofCenter(pos));
                        if (dSq <= maxSq && dSq < bestDistSq) {
                            bestDistSq = dSq;
                            best = pos.toImmutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private BlockPos findDryGroundToPlaceTable(ClientWorld w, ClientPlayerEntity p) {
        BlockPos me = p.getBlockPos();
        Vec3d eye = p.getEyePos();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos ground = me.add(dx, dy, dz);
                    BlockPos above = ground.up();
                    if (above.equals(me) || above.equals(me.up())) continue;
                    Vec3d placeHit = Vec3d.ofCenter(ground).add(0.0, 0.5, 0.0);
                    double distSq = eye.squaredDistanceTo(placeHit);
                    if (distSq > 18.0) continue;
                    BlockState gs = w.getBlockState(ground);
                    BlockState as = w.getBlockState(above);
                    if (!gs.isSolidBlock(w, ground) || !w.getFluidState(above).isEmpty()) continue;
                    boolean isAir = as.isAir();
                    if (!isAir && !as.isReplaceable()) continue;
                    double score = (isAir ? 0.0 : 5.0) + distSq;
                    if (score < bestScore) {
                        bestScore = score;
                        best = ground;
                    }
                }
            }
        }
        return best;
    }

    private Direction bestInteractFace(ClientPlayerEntity player, BlockPos pos) {
        Vec3d eye = player.getEyePos();
        Vec3d center = Vec3d.ofCenter(pos);
        double dx = eye.x - center.x;
        double dy = eye.y - center.y;
        double dz = eye.z - center.z;
        if (dy > 0.35) return Direction.UP;
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private void aimAt(ClientPlayerEntity player, Vec3d target) {
        double dx = target.x - player.getX();
        double dy = target.y - player.getEyeY();
        double dz = target.z - player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float pitch = (float) (-(Math.atan2(dy, horiz) * (180.0 / Math.PI)));
        player.setYaw(yaw);
        player.setHeadYaw(yaw);
        player.setPitch(MathHelper.clamp(pitch, -89.0f, 89.0f));
    }
}
