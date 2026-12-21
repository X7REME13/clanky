package com.localai.baritoneai;

import com.localai.baritoneai.game.skills.SkillLogic;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.SleepingChatScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.FlintAndSteelItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.MerchantScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.UseAction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WorldInteractor {
    /** Tag de FAILED cuando se llego al lugar de la tumba y ya no existe (saqueada, recogida o desaparecida). */
    public static final String TAG_GRAVE_GONE = "TUMBA_PERDIDA";
    private static final Set<String> FORBIDDEN_USE_ITEMS = Set.of(
            "flint_and_steel", "fire_charge", "lava_bucket", "tnt", "end_crystal", "tnt_minecart"
    );
    private static final Pattern BRACKET_ID_PATTERN = Pattern.compile("\\[([a-z0-9_.-]+:[a-z0-9_./-]+)]");
    private static final Pattern TRAILING_DIST_OR_COUNT = Pattern.compile("\\s*(?:\\(\\d+m\\)|x\\d+)\\s*$");
    private static final Pattern LEADING_SPANISH_PREP = Pattern.compile(
            "^(?:(?:con|a|hacia|al|del|en|de)\\s+)?(?:(?:el|la|los|las|un|una|unos|unas|ese|esa|este|esta)\\s+)*");

    public enum EventType {
        NONE,
        COMPLETED,
        FAILED
    }

    public record InteractionEvent(EventType type, String tag, String summary) {
        public static InteractionEvent none() {
            return new InteractionEvent(EventType.NONE, "", "");
        }
    }

    private enum State {
        IDLE,
        WALKING_TO_BLOCK,
        WALKING_TO_ENTITY,
        HUNTING_ANIMAL,
        COLLECTING_HUNT_LOOT,
        HOLDING_ITEM_USE,
        OBSERVING_SCREEN,
        SLEEPING,
        RECOVERING_GRAVE,
        USING_CHEST,
        PLACING_BED,
        BREAKING_OWN_BED
    }

    /** Lugar para poner la cama: se apoya sobre ground y la cabecera queda hacia dir. */
    record BedSpot(BlockPos ground, Direction dir) {
        BlockPos foot() { return ground.up(); }
        BlockPos head() { return ground.up().offset(dir); }
    }

    public static final String TAG_OWN_BED = "CAMA_PROPIA";
    private BlockPos ownBedPos = null;
    private BedSpot placingSpot = null;
    private int placeTicks = 0;

    private State state = State.IDLE;
    private State lastLoggedState = State.IDLE;
    private BlockPos targetPos = null;
    private int targetEntityId = -1;
    private String targetLabel = "";
    private String activeActionTag = "INTERACT";
    private long deadlineMs = 0L;
    private long lastRepathMs = 0L;
    private int repathCount = 0;
    private int observeTicks = 0;
    private int holdUseTicks = 0;
    private int lootWaitTicks = 0;
    private int sleepWaitTicks = 0;
    private int dismountPulseTicks = 0;
    private boolean sawSleeping = false;
    private boolean followingEntity = false;
    private int restoreSlot = -1;
    private String observedScreenSummary = "";
    private boolean sawScreen = false;

    public boolean isBusy() {
        return state != State.IDLE;
    }

    public boolean isObservingScreen() {
        return state == State.OBSERVING_SCREEN;
    }

    public boolean isControllingLook() {
        return state == State.HUNTING_ANIMAL
                || state == State.HOLDING_ITEM_USE
                || state == State.OBSERVING_SCREEN
                || state == State.SLEEPING
                || state == State.RECOVERING_GRAVE
                || state == State.USING_CHEST
                || state == State.PLACING_BED
                || state == State.BREAKING_OWN_BED;
    }

    public boolean isRecoveringGrave() {
        return state != State.IDLE && activeActionTag.equals("TUMBA");
    }

    /** El animal ya murio y solo falta juntar los drops. */
    public boolean isCollectingHuntLoot() {
        return state == State.COLLECTING_HUNT_LOOT;
    }

    /** Ya hizo click en la tumba y esta esperando que se vacie. */
    public boolean isClaimingGrave() {
        return state == State.RECOVERING_GRAVE;
    }

    public BlockPos getActiveTargetPos() {
        return targetPos;
    }

    public String getActiveDescription() {
        if (state == State.IDLE) return "ninguna";
        return switch (state) {
            case WALKING_TO_BLOCK -> "yendo a interactuar con " + targetLabel;
            case WALKING_TO_ENTITY -> "acercandome a " + targetLabel;
            case HUNTING_ANIMAL -> "cazando " + targetLabel;
            case COLLECTING_HUNT_LOOT -> "recogiendo carne de " + targetLabel;
            case HOLDING_ITEM_USE -> "usando " + targetLabel;
            case OBSERVING_SCREEN -> "inspeccionando " + targetLabel;
            case SLEEPING -> "durmiendo en " + targetLabel;
            case RECOVERING_GRAVE -> "reclamando tumba en " + targetLabel;
            case USING_CHEST -> "guardando items en cofre " + targetLabel;
            case PLACING_BED -> "poniendo mi propia cama";
            case BREAKING_OWN_BED -> "juntando mi cama";
            default -> "ninguna";
        };
    }

    public void onStartClientTick(MinecraftClient client) {
        if (client == null || client.player == null || client.options == null) return;
        if (state == State.HOLDING_ITEM_USE && !client.player.isUsingItem()) {
            client.options.useKey.setPressed(false);
        }
        if (dismountPulseTicks > 0) {
            dismountPulseTicks--;
            client.options.sneakKey.setPressed(dismountPulseTicks > 0);
            if (dismountPulseTicks == 0) {
                client.player.setSneaking(false);
            }
        }
    }

    public void reset(MinecraftClient client) {
        if (state == State.HOLDING_ITEM_USE && client != null && client.options != null) {
            client.options.useKey.setPressed(false);
        }
        if ((state == State.OBSERVING_SCREEN && sawScreen) && client != null && client.player != null) {
            closeCurrentScreenSafe(client);
        }
        if (state == State.SLEEPING && client != null && client.player != null && client.currentScreen instanceof SleepingChatScreen) {
            closeCurrentScreenSafe(client);
        }
        if (client != null && client.player != null && client.player.hasVehicle()) {
            triggerDismount(client, client.player);
        } else if (dismountPulseTicks > 0 && client != null && client.options != null) {
            client.options.sneakKey.setPressed(false);
            dismountPulseTicks = 0;
        }
        if (restoreSlot >= 0 && restoreSlot < 9 && client != null && client.player != null) {
            client.player.getInventory().selectedSlot = restoreSlot;
        }
        state = State.IDLE;
        targetPos = null;
        targetEntityId = -1;
        targetLabel = "";
        activeActionTag = "INTERACT";
        deadlineMs = 0L;
        lastRepathMs = 0L;
        repathCount = 0;
        observeTicks = 0;
        holdUseTicks = 0;
        lootWaitTicks = 0;
        sleepWaitTicks = 0;
        sawSleeping = false;
        placingSpot = null;
        placeTicks = 0;
        followingEntity = false;
        restoreSlot = -1;
        observedScreenSummary = "";
        sawScreen = false;
    }

    public boolean startBlockInteract(MinecraftClient client, BaritoneBridge baritone, String rawArg,
                                      BiPredicate<Integer, Integer> isDangerXZ) {
        if (client == null || client.player == null || client.world == null) return false;
        String arg = (rawArg == null) ? "" : rawArg.trim();
        if (arg.isEmpty()) return false;

        ClientWorld world = client.world;
        ClientPlayerEntity player = client.player;
        BlockPos found = parseBlockCoords(arg);
        if (found != null) {
            double dist = Math.hypot(found.getX() - player.getBlockX(), found.getZ() - player.getBlockZ());
            if (dist > 32.0) return false;
            Identifier bid = Registries.BLOCK.getId(world.getBlockState(found).getBlock());
            if (world.getBlockState(found).isAir()
                    || !ModKnowledge.isSafeToInteractBlock(bid)
                    || ModKnowledge.isSitTrapBlock(bid)) {
                return false;
            }
            if (isDangerXZ != null && isDangerXZ.test(found.getX(), found.getZ())) return false;
            return beginWalkToBlock(baritone, found, ModKnowledge.formatBlockId(bid), "INTERACT");
        }

        BlockPos best = findNearestMatchingBlock(world, player, arg, 26, isDangerXZ);
        if (best == null) return false;
        Identifier bid = Registries.BLOCK.getId(world.getBlockState(best).getBlock());
        return beginWalkToBlock(baritone, best, ModKnowledge.formatBlockId(bid), "INTERACT");
    }

    /** Cama segura mas cercana (48 bloques). null si no hay, o si en esta dimension las camas explotan. */
    public BlockPos findNearestBed(MinecraftClient client, BiPredicate<Integer, Integer> isDangerXZ) {
        if (client == null || client.player == null || client.world == null) return null;
        if (!client.world.getDimension().bedWorks()) return null;
        return findNearestMatchingBlock(client.world, client.player, "_bed", 48, isDangerXZ);
    }

    public boolean startSleep(MinecraftClient client, BaritoneBridge baritone,
                              BiPredicate<Integer, Integer> isDangerXZ) {
        BlockPos bed = findNearestBed(client, isDangerXZ);
        if (bed == null) return false;
        Identifier bid = Registries.BLOCK.getId(client.world.getBlockState(bed).getBlock());
        return beginWalkToBlock(baritone, bed, ModKnowledge.formatBlockId(bid), "DORMIR");
    }

    /** Cama que puso el bot (null si no puso o ya la junto/olvido). */
    public BlockPos getOwnBedPos() {
        return ownBedPos;
    }

    /** Olvida la cama propia (por ejemplo si quedo lejos): queda en el mundo como punto de respawn. */
    public void forgetOwnBed() {
        ownBedPos = null;
    }

    public static boolean hasBedItem(ClientPlayerEntity p) {
        return findBedSlot(p) >= 0;
    }

    private static int findBedSlot(ClientPlayerEntity p) {
        if (p == null) return -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty() && Registries.ITEM.getId(st.getItem()).getPath().endsWith("_bed")
                    && st.getItem() instanceof BlockItem) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Pone la cama del inventario al lado del jugador y despues va a dormir en ella (flujo DORMIR normal).
     * Solo donde las camas funcionan (nunca en Nether/End).
     */
    public boolean startPlaceOwnBed(MinecraftClient client, BaritoneBridge baritone,
                                    BiPredicate<Integer, Integer> isDangerXZ) {
        if (client == null || client.player == null || client.world == null || client.interactionManager == null) return false;
        if (!client.world.getDimension().bedWorks()) return false;
        ClientPlayerEntity player = client.player;
        int slot = findBedSlot(player);
        if (slot < 0) return false;
        BlockPos me = player.getBlockPos();
        if (isDangerXZ != null && isDangerXZ.test(me.getX(), me.getZ())) return false;
        BedSpot spot = findOwnBedSpot(client.world, player);
        if (spot == null) {
            DecisionLogger.log(TAG_OWN_BED, "No encontre lugar plano y libre para poner mi cama");
            return false;
        }
        if (baritone.isPathing()) baritone.cancel();
        if (slot >= 9) {
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, slot, 7, SlotActionType.SWAP, player);
            slot = 7;
        }
        restoreSlot = player.getInventory().selectedSlot;
        player.getInventory().selectedSlot = slot;
        state = State.PLACING_BED;
        placingSpot = spot;
        placeTicks = 0;
        activeActionTag = TAG_OWN_BED;
        targetLabel = "cama propia (" + spot.foot().toShortString() + ")";
        deadlineMs = System.currentTimeMillis() + 5000L;
        DecisionLogger.log(TAG_OWN_BED, "No hay camas cerca: pongo mi cama en " + spot.foot().toShortString()
                + " mirando al " + spot.dir().asString());
        return true;
    }

    /** Al amanecer: rompe la cama propia (si esta al alcance) y camina encima para juntarla. */
    public boolean startPickUpOwnBed(MinecraftClient client, BaritoneBridge baritone) {
        if (ownBedPos == null || client == null || client.player == null || client.world == null) return false;
        if (!(client.world.getBlockState(ownBedPos).getBlock() instanceof BedBlock)) {
            ownBedPos = null; // ya no esta (la rompio alguien o se junto)
            return false;
        }
        if (client.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(ownBedPos)) > 16.0) {
            baritone.gotoNear(ownBedPos, 2);
            return false;
        }
        if (baritone.isPathing()) baritone.cancel();
        state = State.BREAKING_OWN_BED;
        targetPos = ownBedPos;
        activeActionTag = TAG_OWN_BED;
        targetLabel = "mi cama (" + ownBedPos.toShortString() + ")";
        placeTicks = 0;
        deadlineMs = System.currentTimeMillis() + 6000L;
        DecisionLogger.log(TAG_OWN_BED, "Amanecio: junto mi cama de " + ownBedPos.toShortString());
        return true;
    }

    /**
     * Busca un lugar a 1-2 bloques en linea recta (N/S/E/O): piso solido bajo los pies y la cabecera,
     * los dos bloques de la cama libres y aire encima. Mirando en esa direccion la cama queda bien orientada.
     */
    private BedSpot findOwnBedSpot(ClientWorld w, ClientPlayerEntity p) {
        BlockPos me = p.getBlockPos();
        Vec3d eye = p.getEyePos();
        BedSpot best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            for (int dist = 1; dist <= 2; dist++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BedSpot spot = new BedSpot(me.offset(dir, dist).add(0, dy, 0), dir);
                    BlockPos foot = spot.foot();
                    BlockPos head = spot.head();
                    if (foot.equals(me) || foot.equals(me.up()) || head.equals(me) || head.equals(me.up())) continue;
                    if (!w.getBlockState(spot.ground()).isSolidBlock(w, spot.ground())) continue;
                    if (!w.getBlockState(head.down()).isSolidBlock(w, head.down())) continue;
                    if (!isFreeForBed(w, foot) || !isFreeForBed(w, head)) continue;
                    if (!w.getBlockState(foot.up()).isAir() || !w.getBlockState(head.up()).isAir()) continue;
                    double d = eye.squaredDistanceTo(Vec3d.ofCenter(spot.ground()).add(0.0, 0.5, 0.0));
                    if (d > 18.0) continue;
                    if (d < bestDist) {
                        bestDist = d;
                        best = spot;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isFreeForBed(ClientWorld w, BlockPos pos) {
        BlockState st = w.getBlockState(pos);
        return (st.isAir() || st.isReplaceable()) && w.getFluidState(pos).isEmpty();
    }

    public boolean startRecoverGrave(MinecraftClient client, BaritoneBridge baritone, BlockPos gravePos) {
        if (client == null || client.player == null || client.world == null || gravePos == null) return false;
        boolean started = beginWalkToBlock(baritone, gravePos, "yigd:grave", "TUMBA");
        if (started) {
            deadlineMs = System.currentTimeMillis() + 45000L;
        }
        return started;
    }

    public boolean startUseOwnChest(MinecraftClient client, BaritoneBridge baritone, BlockPos centerPos) {
        if (client == null || client.player == null || client.world == null) return false;
        BlockPos origin = (centerPos != null) ? centerPos : client.player.getBlockPos();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -16; dx <= 16; dx++) {
            for (int dz = -16; dz <= 16; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    pos.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    Identifier bid = Registries.BLOCK.getId(client.world.getBlockState(pos).getBlock());
                    String p = bid.getPath();
                    if (p.equals("chest") || p.equals("barrel") || p.equals("trapped_chest")) {
                        double d = pos.getSquaredDistance(client.player.getBlockPos());
                        if (d < bestDist) {
                            bestDist = d;
                            best = pos.toImmutable();
                        }
                    }
                }
            }
        }
        if (best == null) return false;
        return beginWalkToBlock(baritone, best, "cofre", "COFRE");
    }

    private static int depositSurplusIntoOpenChest(MinecraftClient client, ClientPlayerEntity player) {
        var sh = player.currentScreenHandler;
        if (sh == player.playerScreenHandler || !(sh instanceof net.minecraft.screen.GenericContainerScreenHandler)) {
            return 0;
        }
        int containerSlots = sh.slots.size() - 36;
        if (containerSlots <= 0) return 0;
        int moved = 0;
        for (int i = containerSlots; i < sh.slots.size(); i++) {
            var st = sh.slots.get(i).getStack();
            if (st.isEmpty()) continue;
            if (st.isFood()) continue;
            var it = st.getItem();
            if (it instanceof net.minecraft.item.ToolItem || it instanceof net.minecraft.item.ArmorItem
                    || it instanceof net.minecraft.item.ShieldItem) continue;
            String p = Registries.ITEM.getId(it).getPath();
            if (p.equals("crafting_table") || p.equals("furnace") || p.equals("torch")
                    || p.equals("stick") || p.endsWith("_bed")) continue;
            if (p.endsWith("_planks") && st.getCount() <= 16) continue;
            if ((p.equals("cobblestone") || p.equals("cobbled_deepslate")) && st.getCount() <= 16) continue;
            if (client.interactionManager != null) {
                client.interactionManager.clickSlot(sh.syncId, i, 0,
                        net.minecraft.screen.slot.SlotActionType.QUICK_MOVE, player);
                moved++;
            }
        }
        return moved;
    }

    private static boolean isYigdGraveState(BlockState st) {
        if (st == null || st.isAir()) return false;
        Identifier bid = Registries.BLOCK.getId(st.getBlock());
        return bid.getNamespace().equals("yigd") && bid.getPath().contains("grave");
    }

    private BlockPos findNearbyYigdGrave(ClientWorld w, BlockPos center, int radius) {
        if (w == null || center == null) return null;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (isYigdGraveState(w.getBlockState(pos))) {
                        double d = pos.getSquaredDistance(center);
                        if (d < bestDist) {
                            bestDist = d;
                            best = pos.toImmutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private boolean beginWalkToBlock(BaritoneBridge baritone, BlockPos pos, String label, String tag) {
        state = State.WALKING_TO_BLOCK;
        targetPos = pos.toImmutable();
        targetEntityId = -1;
        targetLabel = label + " (" + pos.toShortString() + ")";
        activeActionTag = tag;
        long now = System.currentTimeMillis();
        deadlineMs = now + 22000L;
        lastRepathMs = 0L;
        repathCount = 0;
        sawScreen = false;
        observedScreenSummary = "";
        followingEntity = false;
        if (baritone.isPathing()) {
            baritone.cancel();
        }
        DecisionLogger.log(tag, "Iniciando acercamiento a bloque " + targetLabel);
        return true;
    }

    public boolean startEntityInteract(MinecraftClient client, BaritoneBridge baritone, String rawArg,
                                       BiPredicate<Integer, Integer> isDangerXZ) {
        if (client == null || client.player == null || client.world == null) return false;
        String query = (rawArg == null) ? "" : rawArg.trim();
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;

        Entity best = null;
        double bestDist = 26.0;
        for (Entity e : world.getEntities()) {
            if (!ModKnowledge.isInspectableNpcOrEntity(e)) continue;
            if (isDangerXZ != null && isDangerXZ.test(e.getBlockX(), e.getBlockZ())) continue;
            double d = e.distanceTo(player);
            if (d > bestDist) continue;
            if (query.isEmpty() || matchesEntityQuery(e, query)) {
                bestDist = d;
                best = e;
            }
        }
        if (best == null) return false;

        state = State.WALKING_TO_ENTITY;
        targetEntityId = best.getId();
        targetPos = null;
        targetLabel = ModKnowledge.formatEntityLabel(best);
        activeActionTag = "INSPECT";
        deadlineMs = System.currentTimeMillis() + 18000L;
        lastRepathMs = 0L;
        repathCount = 0;
        sawScreen = false;
        observedScreenSummary = "";
        followingEntity = false;
        if (baritone.isPathing()) {
            baritone.cancel();
        }
        DecisionLogger.log("INSPECT", "Acercandome a entidad " + targetLabel);
        return true;
    }

    public boolean startHunt(MinecraftClient client, BaritoneBridge baritone, String rawArg,
                             BiPredicate<Integer, Integer> isDangerXZ) {
        if (client == null || client.player == null || client.world == null) return false;
        String query = (rawArg == null) ? "" : rawArg.trim();
        String cleaned = cleanTargetQuery(query);
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;

        Entity best = null;
        double bestDist = 48.0;
        for (Entity e : world.getEntities()) {
            if (!ModKnowledge.isHuntableEdibleAnimal(e)) continue;
            if (isDangerXZ != null && isDangerXZ.test(e.getBlockX(), e.getBlockZ())) continue;
            double d = e.distanceTo(player);
            if (d > bestDist) continue;
            if (cleaned.isEmpty() || cleaned.equals("any") || cleaned.equals("animal")
                    || cleaned.equals("comida") || matchesEntityQuery(e, query)) {
                bestDist = d;
                best = e;
            }
        }
        if (best == null) return false;

        state = State.HUNTING_ANIMAL;
        targetEntityId = best.getId();
        targetPos = null;
        targetLabel = ModKnowledge.formatEntityLabel(best);
        activeActionTag = "CAZA";
        deadlineMs = System.currentTimeMillis() + SkillLogic.huntDeadlineMs(bestDist);
        lastRepathMs = 0L;
        repathCount = 0;
        followingEntity = false;
        if (baritone.isPathing()) {
            baritone.cancel();
        }
        DecisionLogger.log("CAZA", "Iniciando caza de " + targetLabel + " a " + Math.round(bestDist) + "m");
        return true;
    }

    public boolean startUseItem(MinecraftClient client, BaritoneBridge baritone, String rawArg) {
        if (client == null || client.player == null || client.interactionManager == null) return false;
        if (client.currentScreen != null) return false;
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) return false;
        String query = (rawArg == null) ? "" : rawArg.trim();
        if (query.isEmpty()) return false;

        ClientPlayerEntity player = client.player;
        int matchSlot = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().main.get(i);
            if (st.isEmpty()) continue;
            Identifier iid = Registries.ITEM.getId(st.getItem());
            String path = iid.getPath().toLowerCase(Locale.ROOT);
            if (FORBIDDEN_USE_ITEMS.contains(path)) continue;
            if (st.getItem() instanceof BlockItem && !st.isFood()) continue;

            if (matchesIdentifierQuery(iid, st.getName().getString(), query)) {
                matchSlot = i;
                break;
            }
        }
        if (matchSlot < 0) return false;

        if (baritone.isPathing()) {
            baritone.cancel();
        }
        releaseSneak(client, player);
        restoreSlot = player.getInventory().selectedSlot;
        int hotbarSlot = matchSlot;
        if (matchSlot >= 9) {
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, matchSlot, 6, SlotActionType.SWAP, player);
            hotbarSlot = 6;
        }
        player.getInventory().selectedSlot = hotbarSlot;
        ItemStack stack = player.getMainHandStack();
        if (stack.isEmpty()) {
            reset(client);
            return false;
        }

        Identifier iid = Registries.ITEM.getId(stack.getItem());
        targetLabel = ModKnowledge.formatBlockId(iid) + " (" + stack.getName().getString() + ")";
        activeActionTag = "USO_ITEM";
        sawScreen = false;
        observedScreenSummary = "";

        UseAction useAct = stack.getUseAction();
        if (useAct == UseAction.EAT || useAct == UseAction.DRINK) {
            state = State.HOLDING_ITEM_USE;
            holdUseTicks = 38;
            client.interactionManager.interactItem(player, Hand.MAIN_HAND);
            if (client.options != null) {
                client.options.useKey.setPressed(player.isUsingItem());
            }
            DecisionLogger.log("USO_ITEM", "Consumiendo " + targetLabel);
            return true;
        }

        ActionResult res = client.interactionManager.interactItem(player, Hand.MAIN_HAND);
        player.swingHand(Hand.MAIN_HAND);
        DecisionLogger.log("USO_ITEM", "Usado " + targetLabel + " (res=" + res + ")");
        state = State.OBSERVING_SCREEN;
        observeTicks = 32;
        return true;
    }

    public InteractionEvent tick(MinecraftClient client, BaritoneBridge baritone) {
        if (state != lastLoggedState) {
            ClankyLog.info("INTERACCION", lastLoggedState + " -> " + state
                    + (targetLabel.isEmpty() ? "" : " (" + activeActionTag + ": " + targetLabel + ")"));
            lastLoggedState = state;
        }
        if (state == State.IDLE) return InteractionEvent.none();
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null || client.interactionManager == null || !player.isAlive()
                || player.isInLava() || player.isSubmergedInWater()) {
            reset(client);
            return InteractionEvent.none();
        }

        long now = System.currentTimeMillis();

        switch (state) {
            case PLACING_BED -> {
                BedSpot spot = placingSpot;
                if (spot == null || now > deadlineMs) {
                    reset(client);
                    DecisionLogger.log(TAG_OWN_BED, "No pude poner mi cama (se acabo el tiempo)");
                    return new InteractionEvent(EventType.FAILED, TAG_OWN_BED, "No pude poner mi cama.");
                }
                placeTicks++;
                Vec3d hit = Vec3d.ofCenter(spot.ground()).add(0.0, 0.5, 0.0);
                aimAt(player, hit); // mirando hacia dir: la cabecera queda del lado de 'dir'
                if (placeTicks == 3) {
                    if (!(player.getMainHandStack().getItem() instanceof BlockItem bi) || !(bi.getBlock() instanceof BedBlock)) {
                        reset(client);
                        return new InteractionEvent(EventType.FAILED, TAG_OWN_BED, "No tenia la cama en la mano.");
                    }
                    ActionResult res = client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                            new BlockHitResult(hit, Direction.UP, spot.ground(), false));
                    player.swingHand(Hand.MAIN_HAND);
                    DecisionLogger.log(TAG_OWN_BED, "Colocando cama en " + spot.foot().toShortString() + " (res=" + res + ")");
                }
                if (placeTicks >= 6) {
                    BlockPos foot = spot.foot();
                    if (world.getBlockState(foot).getBlock() instanceof BedBlock) {
                        ownBedPos = foot;
                        String label = ModKnowledge.formatBlockId(Registries.BLOCK.getId(world.getBlockState(foot).getBlock()));
                        reset(client);
                        DecisionLogger.log(TAG_OWN_BED, "Cama propia puesta en " + foot.toShortString() + "; voy a dormir");
                        beginWalkToBlock(baritone, foot, label, "DORMIR");
                        return InteractionEvent.none();
                    }
                }
                return InteractionEvent.none();
            }
            case BREAKING_OWN_BED -> {
                BlockPos bed = targetPos;
                if (bed == null || !(world.getBlockState(bed).getBlock() instanceof BedBlock)) {
                    ownBedPos = null;
                    reset(client);
                    if (bed != null) baritone.executeSafe("goto " + bed.getX() + " " + bed.getY() + " " + bed.getZ());
                    DecisionLogger.log(TAG_OWN_BED, "Cama rota; camino encima para juntarla");
                    return new InteractionEvent(EventType.COMPLETED, TAG_OWN_BED, "Junte mi cama para la proxima noche.");
                }
                if (now > deadlineMs) {
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, TAG_OWN_BED, "No pude romper mi cama.");
                }
                aimAt(player, Vec3d.ofCenter(bed));
                client.interactionManager.updateBlockBreakingProgress(bed, Direction.UP);
                player.swingHand(Hand.MAIN_HAND);
                return InteractionEvent.none();
            }
            case WALKING_TO_BLOCK -> {
                if (targetPos == null) {
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, activeActionTag, "Objetivo nulo.");
                }
                Vec3d center = Vec3d.ofCenter(targetPos);
                double dist = player.getEyePos().distanceTo(center);
                if (activeActionTag.equals("TUMBA")) {
                    if (dist <= 16.0 && world.isChunkLoaded(targetPos) && !isYigdGraveState(world.getBlockState(targetPos))) {
                        BlockPos snapped = findNearbyYigdGrave(world, targetPos, 6);
                        if (snapped != null) {
                            targetPos = snapped;
                            targetLabel = "yigd:grave (" + snapped.toShortString() + ")";
                            center = Vec3d.ofCenter(targetPos);
                            dist = player.getEyePos().distanceTo(center);
                        } else if (dist <= 8.0) {
                            String lbl = targetLabel;
                            reset(client);
                            return new InteractionEvent(EventType.FAILED, TAG_GRAVE_GONE, "La tumba " + lbl + " ya no estaba ahi.");
                        }
                    }
                } else if (world.getBlockState(targetPos).isAir()) {
                    String lbl = targetLabel;
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, activeActionTag, "Bloque " + lbl + " ya no existe.");
                }
                if (now > deadlineMs) {
                    String lbl = targetLabel;
                    if (baritone.isPathing()) baritone.cancel();
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, activeActionTag, "No pude llegar a " + lbl + " a tiempo.");
                }
                boolean bedTooFar = activeActionTag.equals("DORMIR")
                        && !NightRest.bedWithinRange(player.getX(), player.getY(), player.getZ(),
                        targetPos.getX(), targetPos.getY(), targetPos.getZ());
                if (dist <= 4.1 && bedTooFar) {
                    // Al alcance de la mano pero fuera del rango para dormir: acercarse mas antes del click
                    if (!baritone.isPathing() && (now - lastRepathMs) >= 1500L) {
                        lastRepathMs = now;
                        baritone.gotoNear(targetPos, 1);
                    }
                    return InteractionEvent.none();
                }
                if (dist <= 4.1) {
                    if (baritone.isPathing()) baritone.cancel();
                    releaseSneak(client, player);
                    restoreSlot = player.getInventory().selectedSlot;
                    selectSafeInteractSlot(client, player);
                    Direction face = bestInteractFace(player, targetPos);
                    Vec3d hitPos = center.add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
                    aimAt(player, hitPos);
                    ActionResult res = client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                            new BlockHitResult(hitPos, face, targetPos, false));
                    player.swingHand(Hand.MAIN_HAND);
                    DecisionLogger.log(activeActionTag, "Click derecho en " + targetLabel + " (res=" + res + ")");
                    if (activeActionTag.equals("TUMBA")) {
                        state = State.RECOVERING_GRAVE;
                        observeTicks = 14;
                    } else if (activeActionTag.equals("COFRE")) {
                        state = State.USING_CHEST;
                        observeTicks = 25;
                    } else if (activeActionTag.equals("DORMIR")) {
                        state = State.SLEEPING;
                        sleepWaitTicks = 20;
                        sawSleeping = player.isSleeping();
                        deadlineMs = now + 20000L;
                    } else {
                        state = State.OBSERVING_SCREEN;
                        observeTicks = 32;
                        sawScreen = false;
                        observedScreenSummary = "";
                    }
                    return InteractionEvent.none();
                }
                if (!baritone.isPathing() && (now - lastRepathMs) >= 3000L) {
                    if (repathCount >= 2) {
                        String lbl = targetLabel;
                        reset(client);
                        return new InteractionEvent(EventType.FAILED, activeActionTag, "No encontre camino hasta " + lbl);
                    }
                    repathCount++;
                    lastRepathMs = now;
                    baritone.gotoNear(targetPos, 2);
                }
            }
            case WALKING_TO_ENTITY -> {
                Entity entity = world.getEntityById(targetEntityId);
                if (entity == null || !entity.isAlive()) {
                    String lbl = targetLabel;
                    if (baritone.isPathing()) baritone.cancel();
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, activeActionTag, "Entidad " + lbl + " desaparecio.");
                }
                if (now > deadlineMs) {
                    String lbl = targetLabel;
                    if (baritone.isPathing()) baritone.cancel();
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, activeActionTag, "No alcance a " + lbl + " a tiempo.");
                }
                double dist = player.distanceTo(entity);
                if (dist <= 3.6) {
                    if (baritone.isPathing()) baritone.cancel();
                    followingEntity = false;
                    releaseSneak(client, player);
                    restoreSlot = player.getInventory().selectedSlot;
                    selectSafeInteractSlot(client, player);
                    aimAtEntity(player, entity);
                    ActionResult res = client.interactionManager.interactEntity(player, entity, Hand.MAIN_HAND);
                    player.swingHand(Hand.MAIN_HAND);
                    DecisionLogger.log(activeActionTag, "Interactue con entidad " + targetLabel + " (res=" + res + ")");
                    state = State.OBSERVING_SCREEN;
                    observeTicks = 32;
                    sawScreen = false;
                    observedScreenSummary = "";
                    return InteractionEvent.none();
                }
                if (!followingEntity && (now - lastRepathMs) >= 1200L) {
                    lastRepathMs = now;
                    if (baritone.followEntityId(targetEntityId)) {
                        followingEntity = true;
                    } else {
                        baritone.gotoNear(entity.getBlockPos(), 2);
                    }
                } else if (followingEntity && !baritone.isPathing() && (now - lastRepathMs) >= 2000L) {
                    lastRepathMs = now;
                    baritone.gotoNear(entity.getBlockPos(), 2);
                }
            }
            case HUNTING_ANIMAL -> {
                Entity entity = world.getEntityById(targetEntityId);
                if (entity == null || !entity.isAlive()) {
                    if (baritone.isPathing()) baritone.cancel();
                    followingEntity = false;
                    state = State.COLLECTING_HUNT_LOOT;
                    lootWaitTicks = 24; // Esperar ~1.2s a que termine animacion de muerte y suelte drops
                    return InteractionEvent.none();
                }
                if (now > deadlineMs) {
                    String lbl = targetLabel;
                    if (baritone.isPathing()) baritone.cancel();
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, "CAZA", "Se me escapo " + lbl + ".");
                }
                double dist = player.distanceTo(entity);
                if (dist <= 3.5) {
                    if (baritone.isPathing()) {
                        baritone.cancel();
                    }
                    followingEntity = false;
                    int weaponSlot = findBestHotbarWeapon(player);
                    if (weaponSlot >= 0) {
                        player.getInventory().selectedSlot = weaponSlot;
                    }
                    aimAtEntity(player, entity);
                    if (player.getAttackCooldownProgress(0.5f) >= 0.9f) {
                        client.interactionManager.attackEntity(player, entity);
                        player.swingHand(Hand.MAIN_HAND);
                    }
                } else if (!followingEntity && (now - lastRepathMs) >= 900L) {
                    lastRepathMs = now;
                    if (baritone.followEntityId(targetEntityId)) {
                        followingEntity = true;
                    } else {
                        baritone.gotoNear(entity.getBlockPos(), 2);
                    }
                } else if (followingEntity && !baritone.isPathing() && (now - lastRepathMs) >= 1200L) {
                    lastRepathMs = now;
                    baritone.gotoNear(entity.getBlockPos(), 2);
                }
            }
            case COLLECTING_HUNT_LOOT -> {
                lootWaitTicks--;
                if (lootWaitTicks <= 0) {
                    String lbl = targetLabel;
                    baritone.executeSafe("pickup");
                    reset(client);
                    DecisionLogger.log("CAZA", "Caza completada de " + lbl + " -> recogiendo drops");
                    return new InteractionEvent(EventType.COMPLETED, "CAZA", "Cace " + lbl + " y recogi los drops.");
                }
            }
            case HOLDING_ITEM_USE -> {
                holdUseTicks--;
                boolean finished = client.currentScreen != null || holdUseTicks <= 0 || (holdUseTicks < 32 && !player.isUsingItem());
                if (finished) {
                    if (client.options != null) {
                        client.options.useKey.setPressed(false);
                    }
                    String lbl = targetLabel;
                    reset(client);
                    return new InteractionEvent(EventType.COMPLETED, "USO_ITEM", "Use " + lbl + ".");
                }
                if (!player.isUsingItem() && holdUseTicks >= 34) {
                    client.interactionManager.interactItem(player, Hand.MAIN_HAND);
                }
                if (client.options != null) {
                    client.options.useKey.setPressed(player.isUsingItem());
                }
            }
            case SLEEPING -> {
                if (player.isSleeping() || client.currentScreen instanceof SleepingChatScreen) {
                    sawSleeping = true;
                    if (now > deadlineMs) {
                        // Por si otros jugadores en multiplayer no duermen, liberar tras 20s
                        String lbl = targetLabel;
                        reset(client);
                        return new InteractionEvent(EventType.COMPLETED, "DORMIR", "Descanse en " + lbl + " (punto de respawn fijado).");
                    }
                    return InteractionEvent.none();
                }
                if (sawSleeping) {
                    String lbl = targetLabel;
                    reset(client);
                    DecisionLogger.log("DORMIR", "Desperto tras dormir en " + lbl);
                    return new InteractionEvent(EventType.COMPLETED, "DORMIR", "Dormi en " + lbl + ".");
                }
                sleepWaitTicks--;
                if (sleepWaitTicks <= 0) {
                    String lbl = targetLabel;
                    reset(client);
                    return new InteractionEvent(EventType.COMPLETED, "DORMIR", "Toque la cama " + lbl + " (punto de respawn/dia).");
                }
            }
            case USING_CHEST -> {
                observeTicks--;
                if (player.currentScreenHandler instanceof net.minecraft.screen.GenericContainerScreenHandler) {
                    int moved = depositSurplusIntoOpenChest(client, player);
                    closeCurrentScreenSafe(client);
                    String lbl = targetLabel;
                    reset(client);
                    DecisionLogger.log("COFRE", "Guardados " + moved + " stacks en " + lbl);
                    return new InteractionEvent(EventType.COMPLETED, "COFRE", "Guarde " + moved + " stacks sobrantes en mi cofre " + lbl + ".");
                }
                if (observeTicks <= 0) {
                    String lbl = targetLabel;
                    reset(client);
                    return new InteractionEvent(EventType.FAILED, "COFRE", "No se abrio el cofre " + lbl + ".");
                }
            }
            case RECOVERING_GRAVE -> {
                if (targetPos == null || !isYigdGraveState(world.getBlockState(targetPos))) {
                    String lbl = targetLabel;
                    reset(client);
                    DecisionLogger.log("TUMBA", "Tumba recuperada exitosamente: " + lbl);
                    return new InteractionEvent(EventType.COMPLETED, "TUMBA", "Recupere mis cosas de la tumba en " + lbl + ".");
                }
                observeTicks--;
                if (observeTicks == 7) {
                    Vec3d center = Vec3d.ofCenter(targetPos);
                    Direction face = bestInteractFace(player, targetPos);
                    Vec3d hitPos = center.add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
                    aimAt(player, hitPos);
                    client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                            new BlockHitResult(hitPos, face, targetPos, false));
                    player.swingHand(Hand.MAIN_HAND);
                }
                if (observeTicks <= 0) {
                    String lbl = targetLabel;
                    reset(client);
                    DecisionLogger.log("TUMBA", "No se pudo reclamar la tumba en " + lbl);
                    return new InteractionEvent(EventType.FAILED, "TUMBA", "No pude reclamar la tumba en " + lbl + ".");
                }
            }
            case OBSERVING_SCREEN -> {
                observeTicks--;
                if (player.hasVehicle()) {
                    triggerDismount(client, player);
                }
                Screen scr = client.currentScreen;
                if (scr != null && !sawScreen) {
                    sawScreen = true;
                    String title = scr.getTitle().getString().replaceAll("§.", "").trim();
                    String extra = "";
                    if (player.currentScreenHandler instanceof MerchantScreenHandler msh) {
                        extra = " (" + msh.getRecipes().size() + " ofertas)";
                    }
                    observedScreenSummary = "abrio pantalla '" + (title.isEmpty() ? scr.getClass().getSimpleName() : title) + "'" + extra;
                    DecisionLogger.log(activeActionTag, "Pantalla observada en " + targetLabel + ": " + observedScreenSummary);
                }
                if ((!sawScreen && observeTicks <= 20) || observeTicks <= 0) {
                    if (sawScreen) {
                        closeCurrentScreenSafe(client);
                    }
                    if (player.hasVehicle()) {
                        triggerDismount(client, player);
                    }
                    String lbl = targetLabel;
                    String tag = activeActionTag;
                    String summary = observedScreenSummary.isEmpty()
                            ? ("Interactue con " + lbl + ".")
                            : ("Interactue con " + lbl + " -> " + observedScreenSummary + ".");
                    reset(client);
                    return new InteractionEvent(EventType.COMPLETED, tag, summary);
                }
            }
            default -> {
            }
        }
        return InteractionEvent.none();
    }

    private void triggerDismount(MinecraftClient client, ClientPlayerEntity player) {
        if (player.hasVehicle()) {
            player.dismountVehicle();
        }
        if (client.options != null) {
            client.options.sneakKey.setPressed(true);
            dismountPulseTicks = 3;
        }
    }

    private void closeCurrentScreenSafe(MinecraftClient client) {
        if (client.player != null && client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        if (client.currentScreen != null) {
            client.setScreen(null);
        }
    }

    private boolean isSafeInteractHandItem(ItemStack st) {
        if (st == null || st.isEmpty()) return true;
        return !(st.getItem() instanceof BlockItem)
                && !(st.getItem() instanceof BucketItem)
                && !(st.getItem() instanceof AxeItem)
                && !(st.getItem() instanceof FlintAndSteelItem);
    }

    private void selectSafeInteractSlot(MinecraftClient client, ClientPlayerEntity player) {
        if (player.getMainHandStack().isEmpty()) {
            return;
        }
        // 1. Preferir slot vacio en hotbar
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().main.get(i).isEmpty()) {
                player.getInventory().selectedSlot = i;
                return;
            }
        }
        // 2. Si la mano actual ya es segura (no bloque/cubo/hacha/mechero), dejarla
        if (isSafeInteractHandItem(player.getMainHandStack())) {
            return;
        }
        // 3. Buscar otro item seguro en hotbar
        for (int i = 0; i < 9; i++) {
            if (isSafeInteractHandItem(player.getInventory().main.get(i))) {
                player.getInventory().selectedSlot = i;
                return;
            }
        }
        // 4. Si toda la hotbar esta llena de bloques/cubos, intercambiar un slot vacio o seguro del inventario al slot 8
        if (client.interactionManager != null && client.currentScreen == null
                && player.currentScreenHandler == player.playerScreenHandler) {
            for (int i = 9; i < 36; i++) {
                ItemStack st = player.getInventory().main.get(i);
                if (st.isEmpty() || isSafeInteractHandItem(st)) {
                    client.interactionManager.clickSlot(player.playerScreenHandler.syncId, i, 8, SlotActionType.SWAP, player);
                    player.getInventory().selectedSlot = 8;
                    return;
                }
            }
        }
    }

    private int findBestHotbarWeapon(ClientPlayerEntity player) {
        int bestSlot = -1;
        float bestScore = 0.0f;
        for (int i = 0; i < 9; i++) {
            float sc = ModKnowledge.getMeleeWeaponScore(player.getInventory().main.get(i));
            if (sc > bestScore) {
                bestScore = sc;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    public static BlockPos parseBlockCoords(String arg) {
        if (arg == null || arg.isBlank()) return null;
        String[] parts = arg.replaceAll("[,()@]", " ").trim().split("\\s+");
        if (parts.length == 3) {
            try {
                return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            } catch (NumberFormatException ignored) {
            }
        }
        if (parts.length == 4) {
            try {
                return new BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    public static String cleanTargetQuery(String rawQuery) {
        if (rawQuery == null) return "";
        String q = rawQuery.trim().toLowerCase(Locale.ROOT);
        Matcher bracket = BRACKET_ID_PATTERN.matcher(q);
        if (bracket.find()) {
            return bracket.group(1);
        }
        q = TRAILING_DIST_OR_COUNT.matcher(q).replaceAll("").trim();
        q = q.replaceAll("[\"'`]", "").trim();
        q = LEADING_SPANISH_PREP.matcher(q).replaceFirst("").trim();
        return q;
    }

    public static boolean matchesIdentifierQuery(Identifier id, String displayName, String rawQuery) {
        if (id == null || rawQuery == null || rawQuery.isBlank()) return false;
        String full = id.toString().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        String name = (displayName == null ? "" : displayName).toLowerCase(Locale.ROOT);

        String rawLower = rawQuery.trim().toLowerCase(Locale.ROOT);
        String cleaned = cleanTargetQuery(rawQuery);
        String underscored = cleaned.replace(' ', '_');

        if (!cleaned.isEmpty()) {
            if (full.equals(cleaned) || path.equals(cleaned) || full.equals(underscored) || path.equals(underscored)) {
                return true;
            }
            if (full.contains(cleaned) || path.contains(cleaned) || full.contains(underscored) || path.contains(underscored)) {
                return true;
            }
            if (!name.isEmpty() && (name.equals(cleaned) || name.contains(cleaned))) {
                return true;
            }
        }
        if (rawLower.contains(full) || (path.length() >= 4 && rawLower.contains(path))) {
            return true;
        }
        // Alias comunes en español
        if ((cleaned.contains("aldeano") || cleaned.contains("comerciante")) && (path.contains("villager") || path.contains("trader"))) return true;
        if (cleaned.contains("cerdo") && path.contains("pig")) return true;
        if (cleaned.contains("vaca") && path.contains("cow")) return true;
        if (cleaned.contains("oveja") && path.contains("sheep")) return true;
        if ((cleaned.contains("pollo") || cleaned.contains("gallina")) && path.contains("chicken")) return true;
        if (cleaned.contains("conejo") && path.contains("rabbit")) return true;
        if (cleaned.contains("pato") && path.contains("duck")) return true;
        if (cleaned.contains("ciervo") && path.contains("deer")) return true;
        if (cleaned.contains("jabali") && path.contains("boar")) return true;
        if ((cleaned.contains("baya") || cleaned.contains("arbusto")) && path.contains("sweet_berry_bush")) return true;
        if (cleaned.contains("campana") && path.contains("bell")) return true;
        if (cleaned.contains("cama") && path.endsWith("_bed")) return true;
        if (cleaned.contains("olla") && path.contains("cooking_pot")) return true;
        if ((cleaned.contains("tablon") || cleaned.contains("mision")) && path.contains("bounty")) return true;
        if ((cleaned.contains("tragamonedas") || cleaned.contains("ruleta") || cleaned.contains("casino"))
                && id.getNamespace().equals("roulettecasino")) return true;
        if (cleaned.contains("brujula") && path.contains("compass")) return true;
        return false;
    }

    private BlockPos findNearestMatchingBlock(ClientWorld world, ClientPlayerEntity player, String rawQuery,
                                              int radius, BiPredicate<Integer, Integer> isDangerXZ) {
        BlockPos center = player.getBlockPos();
        BlockPos.Mutable pos = new BlockPos.Mutable();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                if (isDangerXZ != null && isDangerXZ.test(x, z)) continue;
                for (int dy = -6; dy <= 10; dy++) {
                    int y = center.getY() + dy;
                    pos.set(x, y, z);
                    BlockState st = world.getBlockState(pos);
                    if (st.isAir()) continue;
                    Identifier bid = Registries.BLOCK.getId(st.getBlock());
                    if (!ModKnowledge.isSafeToInteractBlock(bid) || ModKnowledge.isSitTrapBlock(bid)) continue;
                    if (matchesIdentifierQuery(bid, st.getBlock().getName().getString(), rawQuery)) {
                        double dSq = dx * dx + dy * dy + dz * dz;
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            best = pos.toImmutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private boolean matchesEntityQuery(Entity e, String query) {
        Identifier tid = Registries.ENTITY_TYPE.getId(e.getType());
        String name = e.getType().getName().getString();
        return matchesIdentifierQuery(tid, name, query);
    }

    private void releaseSneak(MinecraftClient client, ClientPlayerEntity player) {
        if (client.options != null) {
            client.options.sneakKey.setPressed(false);
        }
        player.setSneaking(false);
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

    private void aimAtEntity(ClientPlayerEntity player, Entity target) {
        aimAt(player, new Vec3d(target.getX(), target.getY() + target.getHeight() * 0.5, target.getZ()));
    }
}
