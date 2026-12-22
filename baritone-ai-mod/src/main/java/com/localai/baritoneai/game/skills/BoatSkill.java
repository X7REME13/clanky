package com.localai.baritoneai.game.skills;

import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.BlockBreaker;
import com.localai.baritoneai.game.GameContext;
import com.localai.baritoneai.game.PlayerTools;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.item.BoatItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** BARCO: fabricarlo si hace falta, ponerlo en el agua, remar hacia el destino, bajar y llevarselo. Baritone no navega. */
public class BoatSkill extends GameSkill {
    private enum Phase { CRAFT, SHORE, PLACE, MOUNT, ROW, LAND, PICK }

    private Phase phase = Phase.CRAFT;
    private int ticks;
    private int tries;
    private BlockPos water;
    private int boatId = -1;
    private double startDist = -1;
    private double bestProgress;
    private final BoatPilot pilot = new BoatPilot();
    private final SkillLogic.Quiet quiet = new SkillLogic.Quiet();

    public BoatSkill(GameContext ctx, Order order) {
        super(ctx, order);
    }

    /** Barco comun: los que llevan cofre no se fabrican ni se usan. */
    public static int boatSlot(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (st.getItem() instanceof BoatItem && !Registries.ITEM.getId(st.getItem()).getPath().contains("chest")) return i;
        }
        return -1;
    }

    @Override
    public String cannotStart(WorldState s) {
        String no = super.cannotStart(s);
        if (no != null) return no;
        if (s.waterAhead == null) return "no hay un gran cuerpo de agua adelante";
        return s.canBoat ? null : "no tengo barco ni madera para hacerlo";
    }

    @Override
    public void start(WorldState s) {
        ctx.baritone.setModes(false, false, false);
        if (water == null) water = new BlockPos(s.waterAhead.x(), s.waterAhead.y(), s.waterAhead.z());
        if (startDist < 0) startDist = goalDist(s);
        ClientPlayerEntity p = ctx.client.player;
        if (p.getVehicle() instanceof BoatEntity) go(Phase.ROW);
        else if (phase != Phase.PICK) go(boatSlot(p) >= 0 ? Phase.SHORE : nearBoat(p) != null ? Phase.MOUNT : Phase.CRAFT);
    }

    private double goalDist(WorldState s) {
        return s.distTo(ctx.memory.targetX(), ctx.memory.targetZ());
    }

    private void go(Phase next) {
        releaseKeys();
        phase = next;
        ticks = 0;
        tries = 0;
        quiet.reset();
        if (next == Phase.ROW) pilot.restart();
    }

    private BoatEntity nearBoat(ClientPlayerEntity p) {
        if (boatId >= 0 && ctx.client.world.getEntityById(boatId) instanceof BoatEntity b && b.isAlive()) return b;
        BoatEntity best = null;
        for (Entity e : ctx.client.world.getEntities()) {
            if (!(e instanceof BoatEntity b) || b.hasPassengers() || b.distanceTo(p) > 5.5) continue;
            if (best == null || b.distanceTo(p) < best.distanceTo(p)) best = b;
        }
        return best;
    }

    @Override
    public SkillResult tick(WorldState s) {
        ClientPlayerEntity p = ctx.client.player;
        ticks++;
        return switch (phase) {
            case CRAFT -> craft(p);
            case SHORE -> shore(s, p);
            case PLACE -> place(p);
            case MOUNT -> mount(p);
            case ROW -> row(s, p);
            case LAND -> land(p);
            case PICK -> pick(p);
        };
    }

    private SkillResult craft(ClientPlayerEntity p) {
        if (boatSlot(p) >= 0 && !ctx.crafter.isBusy()) {
            ctx.crafter.setWanted(null);
            go(Phase.SHORE);
            return SkillResult.RUNNING;
        }
        if (ticks > 700 || (!ctx.crafter.isBusy() && boatSlot(p) < 0 && !SurvivalCrafter.canCraft(p, "boat"))) {
            return SkillResult.failed("no pude fabricar el barco");
        }
        ctx.crafter.setWanted("boat");
        ctx.crafter.tick(ctx.client, ctx.baritone, null, false);
        return SkillResult.RUNNING;
    }

    private SkillResult shore(WorldState s, ClientPlayerEntity p) {
        if (p.getEyePos().distanceTo(Vec3d.ofCenter(water)) <= 4.2) {
            ctx.baritone.cancel();
            go(Phase.PLACE);
            return SkillResult.RUNNING;
        }
        if (ticks == 1) ctx.baritone.gotoNear(water, 2);
        if (quiet.update(s.nowMs, ctx.baritone.isPathing()) >= 5000L) return SkillResult.failed("no llego a la orilla");
        return SkillResult.RUNNING;
    }

    private SkillResult place(ClientPlayerEntity p) {
        BoatEntity boat = tries > 0 ? nearBoat(p) : null;
        if (boat != null) {
            boatId = boat.getId();
            go(Phase.MOUNT);
            return SkillResult.RUNNING;
        }
        if (ticks % 15 != 5) return SkillResult.RUNNING;
        int slot = boatSlot(p);
        if (slot < 0) return tries > 0 && ticks < 80 ? SkillResult.RUNNING : SkillResult.failed("me quede sin barco");
        if (++tries > 4) return SkillResult.failed("no pude poner el barco en el agua");
        BlockBreaker.select(ctx.client, p, slot);
        PlayerTools.lookAt(p, Vec3d.ofCenter(water).add(0, 0.4, 0)); // el item apunta segun la mirada
        ctx.client.interactionManager.interactItem(p, Hand.MAIN_HAND);
        p.swingHand(Hand.MAIN_HAND);
        return SkillResult.RUNNING;
    }

    private SkillResult mount(ClientPlayerEntity p) {
        if (p.getVehicle() instanceof BoatEntity b) {
            boatId = b.getId();
            ctx.say("a_bordo", "a bordo, ahora a remar");
            go(Phase.ROW);
            return SkillResult.RUNNING;
        }
        BoatEntity boat = nearBoat(p);
        if (boat == null || tries > 6) return SkillResult.failed("no pude subir al barco");
        if (ticks % 10 == 1) {
            tries++;
            PlayerTools.lookAt(p, boat);
            ctx.client.interactionManager.interactEntity(p, boat, Hand.MAIN_HAND);
        }
        return SkillResult.RUNNING;
    }

    private SkillResult row(WorldState s, ClientPlayerEntity p) {
        if (!(p.getVehicle() instanceof BoatEntity boat)) {
            go(Phase.PICK); // se rompio o lo bajaron
            return SkillResult.RUNNING;
        }
        double progress = startDist - goalDist(s);
        bestProgress = Math.max(bestProgress, progress);
        if (goalDist(s) <= ctx.memory.arrivalRadius || pilot.finished(s.nowMs, s.x, s.z, progress)) {
            go(Phase.LAND);
            return SkillResult.RUNNING;
        }
        BoatPilot.Keys k = pilot.steer(s.nowMs, boat.getYaw(), ctx.memory.targetX() - s.x, ctx.memory.targetZ() - s.z);
        ctx.client.options.forwardKey.setPressed(k.forward());
        ctx.client.options.leftKey.setPressed(k.left());
        ctx.client.options.rightKey.setPressed(k.right());
        return SkillResult.RUNNING;
    }

    private SkillResult land(ClientPlayerEntity p) {
        if (!p.hasVehicle()) {
            go(Phase.PICK);
            return SkillResult.RUNNING;
        }
        if (ticks > 60) return SkillResult.failed("no me puedo bajar del barco");
        ctx.client.options.sneakKey.setPressed(true);
        return SkillResult.RUNNING;
    }

    /** A golpes, como un jugador; el item cae al lado. */
    private SkillResult pick(ClientPlayerEntity p) {
        if (boatSlot(p) >= 0 || ticks > 300) return result();
        Entity boat = boatId < 0 ? null : ctx.client.world.getEntityById(boatId);
        if (boat != null && boat.isAlive()) {
            if (p.distanceTo(boat) > 5) return result();
            if (p.getAttackCooldownProgress(0.5f) >= 0.9f) {
                PlayerTools.lookAt(p, boat);
                ctx.client.interactionManager.attackEntity(p, boat);
                p.swingHand(Hand.MAIN_HAND);
            }
            tries = ticks;
            return SkillResult.RUNNING;
        }
        if (ticks == tries + 5) ctx.baritone.executeSafe("pickup");
        return ticks > tries + 100 ? result() : SkillResult.RUNNING;
    }

    private SkillResult result() {
        return bestProgress >= BoatPilot.CROSSED_METERS
                ? SkillResult.ok("cruce " + Math.round(bestProgress) + "m en barco")
                : SkillResult.failed("el barco no pudo avanzar");
    }

    private void releaseKeys() {
        var o = ctx.client.options;
        if (o == null) return;
        o.forwardKey.setPressed(false);
        o.leftKey.setPressed(false);
        o.rightKey.setPressed(false);
        o.sneakKey.setPressed(false);
    }

    @Override
    public void cancel() {
        releaseKeys();
        if (phase == Phase.CRAFT) ctx.crafter.abort(ctx.client);
        super.cancel();
    }

    @Override
    public long timeoutMs() {
        return 8L * 60_000L;
    }
}
