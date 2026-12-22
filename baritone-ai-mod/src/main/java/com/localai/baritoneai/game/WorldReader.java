package com.localai.baritoneai.game;

import com.localai.baritoneai.ModKnowledge;
import com.localai.baritoneai.NightRest;
import com.localai.baritoneai.SurvivalCrafter;
import com.localai.baritoneai.WorldInteractor;
import com.localai.baritoneai.core.Animal;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.Threat;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.skills.BoatSkill;
import com.localai.baritoneai.game.skills.Cooker;
import com.localai.baritoneai.game.skills.SkillLogic;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Saca la foto del mundo. Entidades en cada tick; los barridos de bloques, espaciados porque son caros. */
public class WorldReader {
    private static final double THREAT_RANGE = 32;
    private static final int MAX_THREATS = 12;
    /** Mismo alcance que la caza: solo se listan animales que de verdad puede ir a buscar. */
    private static final double HUNT_RANGE = 48;

    private final GameContext ctx;
    private long lastCraftMs;
    private boolean craftable;
    private int rawFood;
    private boolean canFurnace;
    private boolean canBoat;
    private Pos waterAhead;
    private final ChestLook chests;
    private long lastChestMs;
    private Pos chest;
    private long lastBedMs;
    private long lastResourceMs;
    private Pos bed;
    private String nearLog;
    private boolean stoneNear;

    public WorldReader(GameContext ctx) {
        this.ctx = ctx;
        this.chests = new ChestLook(ctx);
    }

    public void reset() {
        lastBedMs = 0;
        lastChestMs = 0;
        chest = null;
        lastResourceMs = 0;
        bed = null;
        nearLog = null;
        stoneNear = false;
    }

    public WorldState read(ClientPlayerEntity p, ClientWorld w) {
        WorldState s = new WorldState();
        s.nowMs = System.currentTimeMillis();
        s.alive = p.isAlive() && !p.isDead();
        s.x = p.getX();
        s.y = p.getY();
        s.z = p.getZ();
        s.hp = p.getHealth();
        s.recentlyHurt = p.hurtTime > 0;
        s.food = p.getHungerManager().getFoodLevel();
        s.foodItems = PlayerTools.countFood(p);
        s.pickTier = SurvivalCrafter.getBestPickaxeTier(p);
        s.swordTier = SurvivalCrafter.getBestSwordTier(p);
        s.shield = p.getOffHandStack().isOf(Items.SHIELD);
        s.armor = p.getArmor();
        s.blocks = PlayerTools.countBlocks(p);
        s.freeSlots = PlayerTools.freeSlots(p);
        s.logs = SurvivalCrafter.countLogs(p);
        s.bedItem = WorldInteractor.hasBedItem(p);
        if (s.nowMs - lastCraftMs >= 1000L) {
            lastCraftMs = s.nowMs;
            craftable = SurvivalCrafter.hasPendingCraft(p);
            rawFood = Cooker.countRaw(p, w);
            canFurnace = rawFood > 0 && Cooker.canGetFurnace(p, w);
            canBoat = BoatSkill.boatSlot(p) >= 0 || SurvivalCrafter.canCraft(p, "boat");
            waterAhead = p.hasVehicle() || w.getRegistryKey() != World.OVERWORLD ? null
                    : WaterScout.find(p, w, ctx.memory.targetX(), ctx.memory.targetZ());
        }
        s.craftable = craftable;
        s.rawFood = rawFood;
        s.canFurnace = canFurnace;
        s.fuel = Cooker.hasFuel(p);
        s.canBoat = canBoat;
        s.waterAhead = waterAhead;
        s.wood = SkillLogic.woodUnits(SurvivalCrafter.countLogs(p), SurvivalCrafter.countPlanks(p));
        s.riding = p.hasVehicle();
        s.thunder = w.isThundering();
        // En el desierto y la nieve no llueve: ahi los mobs se queman igual
        s.rain = w.isRaining() && w.getBiome(p.getBlockPos()).value().getPrecipitation(p.getBlockPos()) == Biome.Precipitation.RAIN;
        s.timeOfDay = Math.floorMod(w.getTimeOfDay(), 24000L);
        s.day = Math.floorDiv(w.getTimeOfDay(), 24000L);
        s.biome = w.getBiome(p.getBlockPos()).getKey().map(k -> k.getValue().getPath()).orElse("");
        s.canSleep = w.getDimension().bedWorks() && NightRest.canSleepNow(s.timeOfDay, w.isRaining(), w.isThundering());
        s.overworld = w.getRegistryKey() == World.OVERWORLD;
        s.sky = w.isSkyVisible(p.getBlockPos().up());
        s.inLava = p.isInLava();
        s.lowAir = p.isSubmergedInWater() && p.getAir() < p.getMaxAir() * 0.5f;
        s.sleeping = p.isSleeping();
        s.players = w.getPlayers().stream().filter(o -> o != p)
                .map(o -> o.getGameProfile().getName().toLowerCase(java.util.Locale.ROOT)).toList();
        readEntities(s, p, w);
        readBlocks(s, p, w);
        return s;
    }

    private void readEntities(WorldState s, ClientPlayerEntity p, ClientWorld w) {
        List<LivingEntity> mobs = new ArrayList<>();
        List<Animal> animals = new ArrayList<>();
        for (Entity e : w.getEntities()) {
            if (e == p || !(e instanceof LivingEntity le) || !le.isAlive()) continue;
            double d = e.distanceTo(p);
            if (e instanceof Monster && d <= THREAT_RANGE && !isCalm(e)) {
                mobs.add(le);
            } else if (d <= HUNT_RANGE && ModKnowledge.isHuntableEdibleAnimal(e)
                    && !ctx.isDanger(e.getBlockX(), e.getBlockZ())) {
                Identifier id = Registries.ENTITY_TYPE.getId(e.getType());
                animals.add(new Animal(id.getNamespace().equals("minecraft") ? id.getPath() : id.toString(), d));
            }
        }
        mobs.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(p)));
        List<Threat> threats = new ArrayList<>();
        for (LivingEntity e : mobs.subList(0, Math.min(MAX_THREATS, mobs.size()))) {
            threats.add(new Threat(e.getId(), e.getName().getString(), kindOf(e), e.getX(), e.getY(), e.getZ(),
                    e.distanceTo(p), p.canSee(e)));
        }
        animals.sort(Comparator.comparingDouble(Animal::dist));
        s.threats = threats;
        s.animals = animals;
    }

    /** Neutrales que solo atacan si los provocan. */
    private static boolean isCalm(Entity e) {
        return (e instanceof EndermanEntity || e instanceof ZombifiedPiglinEntity) && !((MobEntity) e).isAttacking();
    }

    private static Threat.Kind kindOf(LivingEntity e) {
        if (e instanceof CreeperEntity) return Threat.Kind.CREEPER;
        String id = Registries.ENTITY_TYPE.getId(e.getType()).getPath();
        boolean ranged = (id.contains("skeleton") && !id.contains("wither")) || id.contains("stray")
                || id.contains("pillager") || id.contains("illusioner") || id.contains("witch")
                || id.contains("blaze") || id.contains("archer");
        return ranged ? Threat.Kind.ARCHER : Threat.Kind.MELEE;
    }

    private void readBlocks(WorldState s, ClientPlayerEntity p, ClientWorld w) {
        if (s.nowMs - lastBedMs >= 4000L) {
            lastBedMs = s.nowMs;
            BlockPos b = ctx.interactor.findNearestBed(ctx.client, ctx::isDanger);
            bed = b == null ? null : new Pos(b.getX(), b.getY(), b.getZ());
        }
        if (s.nowMs - lastChestMs >= 1000L) {
            lastChestMs = s.nowMs;
            chest = ctx.openChests && s.overworld ? chests.find(p, w) : null;
        }
        s.chest = chest != null && ctx.memory.saved.chests.contains(chest) ? null : chest;
        if (s.nowMs - lastResourceMs >= 5000L) {
            lastResourceMs = s.nowMs;
            nearLog = findLog(w, p.getBlockPos());
            stoneNear = s.pickTier >= 0 && s.blocks < 24 && hasOpenStone(w, p.getBlockPos());
        }
        s.bed = bed;
        s.nearLog = nearLog;
        s.stoneNear = stoneNear;
    }

    private static String findLog(ClientWorld w, BlockPos c) {
        String best = null;
        int bestD = Integer.MAX_VALUE;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -32; dx <= 32; dx++) {
            for (int dz = -32; dz <= 32; dz++) {
                int d = dx * dx + dz * dz;
                if (d >= bestD) continue;
                for (int dy = -8; dy <= 12; dy++) {
                    pos.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    BlockState st = w.getBlockState(pos);
                    if (st.isAir()) continue;
                    Identifier id = Registries.BLOCK.getId(st.getBlock());
                    if (id.getPath().endsWith("_log") && !id.getPath().startsWith("stripped")) {
                        best = id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
                        bestD = d;
                        break;
                    }
                }
            }
        }
        return best;
    }

    /** Piedra con una cara al aire y cerca de la superficie: no manda a cavar cuevas. */
    private static boolean hasOpenStone(ClientWorld w, BlockPos c) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -16; dx <= 16; dx++) {
            for (int dz = -16; dz <= 16; dz++) {
                for (int dy = -6; dy <= 6; dy++) {
                    int y = c.getY() + dy;
                    if (y < 55) continue;
                    pos.set(c.getX() + dx, y, c.getZ() + dz);
                    if (!w.getBlockState(pos).isOf(Blocks.STONE)) continue;
                    for (Direction d : Direction.values()) {
                        if (w.getBlockState(pos.offset(d)).isAir()) return true;
                    }
                }
            }
        }
        return false;
    }
}
