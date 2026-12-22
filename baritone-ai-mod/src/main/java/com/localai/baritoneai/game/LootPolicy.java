package com.localai.baritoneai.game;

import com.localai.baritoneai.SurvivalCrafter;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PickaxeItem;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.Registries;

import java.util.Set;

/** Que se lleva de un cofre: lo que le sirve para sobrevivir y viajar. El resto queda. */
public final class LootPolicy {
    private static final Set<String> ALWAYS = Set.of("iron_ingot", "diamond", "totem_of_undying", "stick", "crafting_table");
    private static final int FOOD_ENOUGH = 32;
    private static final int BLOCKS_ENOUGH = 32;

    private LootPolicy() {}

    public static boolean wants(ClientPlayerEntity p, ItemStack st) {
        if (st.isEmpty()) return false;
        String id = Registries.ITEM.getId(st.getItem()).getPath();
        if (st.isFood()) return PlayerTools.isSafeFood(st) && PlayerTools.countFood(p) < FOOD_ENOUGH;
        if (st.getItem() instanceof PickaxeItem t) return t.getMaterial().getMiningLevel() > SurvivalCrafter.getBestPickaxeTier(p);
        if (st.getItem() instanceof SwordItem t) return t.getMaterial().getMiningLevel() > SurvivalCrafter.getBestSwordTier(p);
        if (st.getItem() instanceof AxeItem t) return t.getMaterial().getMiningLevel() > SurvivalCrafter.getBestAxeTier(p);
        if (st.getItem() instanceof ArmorItem a) return PlayerTools.isBetterArmor(p, a, st);
        if (st.isOf(Items.SHIELD)) return !p.getOffHandStack().isOf(Items.SHIELD) && SurvivalCrafter.countOf(p, Items.SHIELD) == 0;
        if (id.endsWith("_bed")) return !com.localai.baritoneai.WorldInteractor.hasBedItem(p);
        if (id.endsWith("_wool")) return !com.localai.baritoneai.WorldInteractor.hasBedItem(p) && SurvivalCrafter.countOf(p, st.getItem()) < 3;
        if (id.endsWith("_log")) return SurvivalCrafter.countLogs(p) < 8;
        if (id.endsWith("_planks") || id.equals("cobblestone")) return PlayerTools.countBlocks(p) < BLOCKS_ENOUGH;
        return ALWAYS.contains(id);
    }
}
