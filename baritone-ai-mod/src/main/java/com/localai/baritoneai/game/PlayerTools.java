package com.localai.baritoneai.game;

import com.localai.baritoneai.ModKnowledge;
import com.localai.baritoneai.SurvivalCrafter;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Set;

/** Consultas de inventario y punteria que comparten el cuerpo y el lector del mundo. */
public final class PlayerTools {
    private static final Set<String> RISKY_FOOD = Set.of(
            "rotten_flesh", "spider_eye", "pufferfish", "poisonous_potato", "chorus_fruit", "suspicious_stew");

    private PlayerTools() {}

    private static boolean risky(ItemStack st) {
        return RISKY_FOOD.contains(Registries.ITEM.getId(st.getItem()).getPath());
    }

    public static boolean isSafeFood(ItemStack st) {
        return st.isFood() && !risky(st);
    }

    /** Mejor que la puesta y que la que ya lleva guardada para ese lugar. */
    public static boolean isBetterArmor(ClientPlayerEntity p, ArmorItem a, ItemStack st) {
        float best = armorScore(p.getEquippedStack(a.getSlotType()));
        for (ItemStack own : p.getInventory().main) {
            if (own.getItem() instanceof ArmorItem o && o.getSlotType() == a.getSlotType()) best = Math.max(best, armorScore(own));
        }
        return armorScore(st) > best;
    }

    /** Comida que de verdad se va a comer: la riesgosa solo cuenta con hambre critica. */
    public static int countFood(ClientPlayerEntity p) {
        boolean desperate = p.getHungerManager().getFoodLevel() <= 6;
        int n = 0;
        for (ItemStack st : p.getInventory().main) {
            if (!st.isEmpty() && st.isFood() && (desperate || !risky(st))) n += st.getCount();
        }
        return n;
    }

    /** Slot 0-35 de la mejor comida o -1. Coherente con countFood. */
    public static int bestFoodSlot(ClientPlayerEntity p) {
        boolean desperate = p.getHungerManager().getFoodLevel() <= 6;
        int best = -1;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (st.isEmpty() || !st.isFood()) continue;
            boolean r = risky(st);
            if (r && !desperate) continue;
            FoodComponent fc = st.getItem().getFoodComponent();
            int score = (fc == null ? 10 : fc.getHunger() * 10) - (r ? 100 : 0)
                    - (st.isOf(Items.CHICKEN) ? 15 : 0) + (i < 9 ? 2 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    public static int freeSlots(ClientPlayerEntity p) {
        int n = 0;
        for (ItemStack st : p.getInventory().main) if (st.isEmpty()) n++;
        return n;
    }

    public static int bestWeaponSlot(ClientPlayerEntity p) {
        int best = -1;
        float bestScore = 0f;
        for (int i = 0; i < 9; i++) {
            float sc = ModKnowledge.getMeleeWeaponScore(p.getInventory().main.get(i));
            if (sc > bestScore) {
                bestScore = sc;
                best = i;
            }
        }
        return best;
    }

    /** Bloques que sirven para tapar o apilar. */
    public static int countBlocks(ClientPlayerEntity p) {
        int n = 0;
        for (ItemStack st : p.getInventory().main) {
            if (st.isEmpty()) continue;
            if (SurvivalCrafter.isPlanksStack(st) || st.isOf(Items.COBBLESTONE) || st.isOf(Items.COBBLED_DEEPSLATE)
                    || st.isOf(Items.DIRT) || st.isOf(Items.STONE) || st.isOf(Items.NETHERRACK)) {
                n += st.getCount();
            }
        }
        return n;
    }

    public static void lookAt(ClientPlayerEntity p, Vec3d target) {
        double dx = target.x - p.getX();
        double dy = target.y - p.getEyeY();
        double dz = target.z - p.getZ();
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, h));
        p.setYaw(yaw);
        p.setHeadYaw(yaw);
        p.setPitch(MathHelper.clamp(pitch, -89f, 89f));
    }

    public static void lookAt(ClientPlayerEntity p, Entity e) {
        lookAt(p, new Vec3d(e.getX(), e.getY() + e.getHeight() * 0.5, e.getZ()));
    }

    private static float armorScore(ItemStack st) {
        if (st.isEmpty() || !(st.getItem() instanceof ArmorItem a)) return -1f;
        return a.getProtection() * 10f + a.getToughness() * 4f;
    }

    /** Se pone la mejor armadura y el escudo del inventario. Hace un movimiento por llamada. */
    public static void equipBest(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (p == null || client.interactionManager == null || client.currentScreen != null || p.isUsingItem()
                || client.interactionManager.isBreakingBlock() || p.currentScreenHandler != p.playerScreenHandler
                || !p.playerScreenHandler.getCursorStack().isEmpty()) return;
        int sync = p.playerScreenHandler.syncId;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (st.isEmpty()) continue;
            int from = i < 9 ? 36 + i : i;
            if (st.isOf(Items.SHIELD) && p.getOffHandStack().isEmpty()) {
                client.interactionManager.clickSlot(sync, from, 40, SlotActionType.SWAP, p); // 40 = mano secundaria
                return;
            }
            if (!(st.getItem() instanceof ArmorItem a)) continue;
            EquipmentSlot slot = a.getSlotType();
            ItemStack worn = p.getEquippedStack(slot);
            if (armorScore(st) <= armorScore(worn)) continue;
            int to = 8 - slot.getEntitySlotId(); // casco 5, pecho 6, piernas 7, botas 8
            if (worn.isEmpty()) {
                client.interactionManager.clickSlot(sync, from, 0, SlotActionType.QUICK_MOVE, p);
            } else {
                client.interactionManager.clickSlot(sync, from, 0, SlotActionType.PICKUP, p);
                client.interactionManager.clickSlot(sync, to, 0, SlotActionType.PICKUP, p);
                client.interactionManager.clickSlot(sync, from, 0, SlotActionType.PICKUP, p);
            }
            return;
        }
    }
}
