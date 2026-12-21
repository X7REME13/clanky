package com.localai.baritoneai;

/**
 * Que fabricar y cual es el proximo paso (sin Minecraft, para poder testearlo). Lo usan SurvivalCrafter y
 * hasPendingCraft, asi nunca se dice "hay algo para fabricar" cuando el crafter no puede terminarlo.
 */
public final class CraftPlan {
    private CraftPlan() {}

    /**
     * @param wool  lana del color que mas tiene (la cama exige 3 iguales)
     * @param table hay una mesa cerca o en el inventario
     */
    public record Inv(int pickTier, int swordTier, int axeTier, int logs, int planks, int sticks, int stone,
                      int iron, int wool, boolean bed, boolean shield, boolean helmet, boolean chestplate,
                      boolean leggings, boolean boots, boolean furnace, boolean table, int emptySlots) {}

    public enum Kind { PLANKS, STICKS, TABLE, TARGET }

    /** logs = troncos a convertir (solo en PLANKS); target = receta final del plan. */
    public record Step(Kind kind, String target, int logs) {}

    private record Recipe(String name, int planks, int sticks) {}

    /** null = no hay nada que se pueda terminar con lo que tiene. */
    public static Step next(Inv i, boolean includeFurnace) {
        if (i.emptySlots() <= 0) return null;
        Recipe[] wanted = {
                need(i.pickTier() < 2 && i.iron() >= 3, "iron_pickaxe", 0, 2),
                need(i.pickTier() < 1 && i.stone() >= 3, "stone_pickaxe", 0, 2),
                need(i.pickTier() < 0, "wooden_pickaxe", 3, 2),
                need(i.swordTier() < 2 && i.iron() >= 2 && i.pickTier() >= 2, "iron_sword", 0, 1),
                need(i.swordTier() < 1 && i.stone() >= 2 && i.pickTier() >= 1, "stone_sword", 0, 1),
                need(i.swordTier() < 0 && i.pickTier() >= 0, "wooden_sword", 2, 1),
                need(i.axeTier() < 2 && i.iron() >= 3 && i.pickTier() >= 2, "iron_axe", 0, 2),
                need(i.axeTier() < 1 && i.stone() >= 3 && i.pickTier() >= 1, "stone_axe", 0, 2),
                need(i.axeTier() < 0 && i.pickTier() >= 0, "wooden_axe", 3, 2),
                need(!i.shield() && i.iron() >= 1, "shield", 6, 0),
                need(!i.chestplate() && i.iron() >= 8, "iron_chestplate", 0, 0),
                need(!i.leggings() && i.iron() >= 7, "iron_leggings", 0, 0),
                need(!i.helmet() && i.iron() >= 5, "iron_helmet", 0, 0),
                need(!i.boots() && i.iron() >= 4, "iron_boots", 0, 0),
                need(!i.bed() && i.wool() >= 3, "bed", 3, 0),
                need(includeFurnace && !i.furnace() && i.pickTier() >= 1 && i.stone() >= 11, "furnace", 0, 0),
        };
        for (Recipe r : wanted) {
            if (r == null) continue;
            boolean needSticks = i.sticks() < r.sticks();
            int planksNeeded = r.planks() + (needSticks ? 2 : 0) + (i.table() ? 0 : 4);
            if (i.planks() + 4 * i.logs() < planksNeeded) continue;
            if (i.planks() < planksNeeded) {
                int logs = Math.min(4, (planksNeeded - i.planks() + 3) / 4);
                return new Step(Kind.PLANKS, r.name(), logs);
            }
            if (needSticks) return new Step(Kind.STICKS, r.name(), 0);
            if (!i.table()) return new Step(Kind.TABLE, r.name(), 0);
            return new Step(Kind.TARGET, r.name(), 0);
        }
        return null;
    }

    private static Recipe need(boolean wanted, String name, int planks, int sticks) {
        return wanted ? new Recipe(name, planks, sticks) : null;
    }
}
