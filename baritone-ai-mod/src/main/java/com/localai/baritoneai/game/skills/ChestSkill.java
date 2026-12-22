package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.core.ChestPolicy;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.ChestLook;
import com.localai.baritoneai.game.GameContext;
import com.localai.baritoneai.game.LootPolicy;
import com.localai.baritoneai.game.PlayerTools;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

/** COFRE: caminar hasta el cofre, abrirlo, sacar lo util y cerrarlo. */
public class ChestSkill extends GameSkill {
    private static final double REACH = 4.0;
    private static final int OPEN_WAIT_TICKS = 60;
    /** Un click cada tantos ticks, a ritmo humano y dando tiempo al server. */
    private static final int CLICK_EVERY = 4;

    private BlockPos chest;
    private boolean opened;
    private int openTicks;
    private int openTries;
    private int lootTicks;
    private int clicks;
    private final Map<String, Integer> taken = new LinkedHashMap<>();
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();

    public ChestSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        return s.chest == null ? "no hay ningun cofre seguro a la vista" : null;
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
        if (chest == null) chest = new BlockPos(s.chest.x(), s.chest.y(), s.chest.z());
        opened = false;
        openTicks = 0;
        lootTicks = 0;
        quiet.reset();
        if (!inReach()) ctx.baritone.gotoNear(chest, 2);
    }

    private boolean inReach() {
        ClientPlayerEntity p = ctx.client.player;
        return p.getEyePos().distanceTo(Vec3d.ofCenter(chest)) <= REACH && ChestLook.canSee(p, ctx.client.world, chest);
    }

    @Override
    public SkillResult tick(WorldState s) {
        ClientPlayerEntity p = ctx.client.player;
        if (opened) return loot(p);
        if (p.currentScreenHandler != p.playerScreenHandler) {
            opened = true;
            return SkillResult.RUNNING;
        }
        if (!inReach()) {
            if (quiet.update(s.nowMs, ctx.baritone.isPathing()) >= 5000L) return done(SkillResult.failed("no llego hasta el cofre"));
            return SkillResult.RUNNING;
        }
        if (ctx.baritone.isPathing()) ctx.baritone.cancel();
        // De cerca se ve mejor: se vuelve a mirar antes de tocarlo
        if (ChestLook.classify(ctx.client.world, chest) != ChestPolicy.Kind.SAFE) {
            return done(SkillResult.failed("de cerca parece una trampa"));
        }
        if (openTicks++ % OPEN_WAIT_TICKS == 0) {
            if (++openTries > 2) return done(SkillResult.failed("no se abre, debe estar protegido"));
            Vec3d hit = Vec3d.ofCenter(chest);
            PlayerTools.lookAt(p, hit);
            Direction face = Direction.getFacing(p.getX() - hit.x, p.getEyeY() - hit.y, p.getZ() - hit.z);
            ctx.client.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(hit, face, chest, false));
            p.swingHand(Hand.MAIN_HAND);
        }
        return SkillResult.RUNNING;
    }

    private SkillResult loot(ClientPlayerEntity p) {
        ScreenHandler h = p.currentScreenHandler;
        if (h == p.playerScreenHandler) return done(result()); // lo cerro el server
        // El contenido llega un momento despues de abrir
        if (++lootTicks < 10 || lootTicks % CLICK_EVERY != 0) return SkillResult.RUNNING;
        if (clicks < 40 && p.getInventory().getEmptySlot() >= 0) {
            for (Slot slot : h.slots) {
                if (slot.inventory == p.getInventory() || !slot.canTakeItems(p)) continue;
                ItemStack st = slot.getStack();
                if (!LootPolicy.wants(p, st)) continue;
                String name = st.getName().getString();
                int count = st.getCount();
                ctx.client.interactionManager.clickSlot(h.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, p);
                clicks++;
                int moved = count - slot.getStack().getCount();
                if (moved > 0) taken.merge(name, moved, Integer::sum);
                return SkillResult.RUNNING;
            }
        }
        p.closeHandledScreen();
        return done(result());
    }

    private SkillResult result() {
        if (taken.isEmpty()) return SkillResult.ok("nada que me sirva");
        StringJoiner out = new StringJoiner(", ", "me llevo ", "");
        int shown = 0;
        for (Map.Entry<String, Integer> e : taken.entrySet()) {
            if (++shown > 4) {
                out.add("y otras cosas");
                break;
            }
            out.add(e.getValue() + " " + e.getKey());
        }
        return SkillResult.ok(out.toString());
    }

    /** Haya salido bien o mal, a este cofre no se vuelve. */
    private SkillResult done(SkillResult r) {
        remember(chest);
        BlockPos other = ChestLook.otherHalf(ctx.client.world, chest);
        if (other != null) remember(other);
        return r;
    }

    private void remember(BlockPos b) {
        ctx.memory.rememberChest(new Pos(b.getX(), b.getY(), b.getZ()));
    }

    @Override
    public void cancel() {
        ClientPlayerEntity p = ctx.client.player;
        if (p != null && p.currentScreenHandler != p.playerScreenHandler) p.closeHandledScreen();
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 45_000L;
    }
}
