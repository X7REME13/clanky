package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.ModKnowledge;
import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.GameContext;
import net.minecraft.block.Block;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;

/** MADERA, PIEDRA y MINAR: Baritone pica y aca se mide cuanto se junto. */
public class GatherSkill extends GameSkill {
    private static final long QUIET_MS = 8000L;

    private String blockId = "";
    private Map<Item, Integer> before;
    private int lastAmount;
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();

    public GatherSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    private int goal() {
        return switch (order.type()) {
            case MADERA -> 6;
            case PIEDRA -> 24;
            default -> 8;
        };
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        String raw = switch (order.type()) {
            case MADERA -> order.arg().isEmpty() ? s.nearLog : order.arg();
            case PIEDRA -> "stone";
            default -> order.arg();
        };
        String query = SkillLogic.blockQuery(raw);
        if (query.isEmpty()) return order.type() == Order.Type.MADERA ? "no hay troncos cerca" : "falta el id del bloque";
        String cmd = ctx.baritone.sanitizeCommand("mine " + query);
        if (cmd.isEmpty()) return "no conozco el bloque '" + raw + "' o no se puede picar";
        blockId = cmd.substring("mine ".length());

        Identifier id = Identifier.tryParse(blockId);
        Block block = Registries.BLOCK.get(id);
        int required = ModKnowledge.requiredPickaxeTier(id, block.getDefaultState().isToolRequired());
        int tier = SurvivalCrafter.getBestPickaxeTier(ctx.client.player);
        if (tier < required) {
            return "para picar " + blockId + " hace falta un pico de " + SurvivalCrafter.tierLabel(required)
                    + " y tengo " + SurvivalCrafter.tierLabel(tier);
        }
        return null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(true, true, false);
        startError = null;
        quiet.reset();
        if (before == null) before = snapshot();
        lastAmount = amount();
        if (lastAmount < goal() && !ctx.baritone.executeSafe("mine " + blockId)) {
            startError = "Baritone rechazo picar " + blockId;
        }
    }

    @Override
    public SkillResult tick(WorldState s) {
        if (startError != null) return SkillResult.failed(startError);
        int amount = amount();
        if (amount >= goal()) return SkillResult.ok("junte " + amount + " de " + blockId);

        boolean busy = amount > lastAmount || ctx.baritone.isPathing()
                || ctx.client.interactionManager.isBreakingBlock();
        lastAmount = amount;
        if (quiet.update(s.nowMs, busy) < QUIET_MS) return SkillResult.RUNNING;

        boolean enough = order.type() == Order.Type.MINAR ? amount > 0 : amount >= goal() / 2;
        return enough ? SkillResult.ok("junte " + amount + " de " + blockId)
                : SkillResult.failed("no encontre o no alcance " + blockId + " (tengo " + amount + " de " + goal() + ")");
    }

    private int amount() {
        ClientPlayerEntity p = ctx.client.player;
        return switch (order.type()) {
            case MADERA -> SkillLogic.woodUnits(SurvivalCrafter.countLogs(p), SurvivalCrafter.countPlanks(p));
            case PIEDRA -> SurvivalCrafter.countStoneToolMaterial(p);
            default -> SkillLogic.gained(before, snapshot());
        };
    }

    private Map<Item, Integer> snapshot() {
        Map<Item, Integer> out = new HashMap<>();
        for (ItemStack st : ctx.client.player.getInventory().main) {
            if (!st.isEmpty()) out.merge(st.getItem(), st.getCount(), Integer::sum);
        }
        return out;
    }

    @Override
    public long timeoutMs() {
        return 120_000L;
    }
}
