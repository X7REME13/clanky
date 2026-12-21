package com.localai.baritoneai;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;

public class SurvivalReflexes {
    private boolean eating = false;
    private int eatingSlot = -1;
    private int restoreSlot = -1;
    private int eatingTicks = 0;
    private long lastEatAttemptMs = 0L;
    private long lastCreeperDodgeMs = 0L;
    private long lastLavaDodgeMs = 0L;
    private long lastArmorCheckMs = 0L;
    private boolean combatLookActive = false;
    private boolean swimmingUp = false;
    private boolean shieldRaised = false;
    private long lastArcherFleeMs = 0L;
    private long fleeingArcherUntilMs = 0L;

    /** Alcance de disparo de esqueletos/strays/pillagers (bloques). */
    static final float ARCHER_RANGE = 16.0f;
    /** Mas cerca que esto lo resuelve el cuerpo a cuerpo. */
    static final float ARCHER_MELEE_RANGE = 3.6f;
    /** Con escudo y al menos esta vida, aguanta con el escudo en vez de huir. */
    static final float ARCHER_SHIELD_MIN_HEALTH = 12.0f;
    /** Cuanto se aleja del arquero al huir: queda fuera de su alcance. */
    static final int ARCHER_FLEE_DISTANCE = 22;

    /** El escudo se levanta solo con un arquero cerca, escudo en la mano secundaria y sin estar comiendo. */
    static boolean shouldHoldShield(boolean archerNear, boolean shieldInOffhand, boolean eating) {
        return archerNear && shieldInOffhand && !eating;
    }

    /**
     * Huir de un arquero que lo tiene a tiro. Antes el bot seguia talando o caminando mientras le
     * disparaban (en el log: muertes por esqueleto desde 20 de vida, casi siempre sin escudo ni armadura).
     */
    static boolean shouldFleeArcher(boolean archerSeesMe, float distance, boolean recentlyHurt,
                                    float health, boolean shieldInOffhand) {
        if (!archerSeesMe || distance >= ARCHER_RANGE || distance < ARCHER_MELEE_RANGE) return false;
        if (shieldInOffhand && health >= ARCHER_SHIELD_MIN_HEALTH) return false;
        return recentlyHurt || health < ARCHER_SHIELD_MIN_HEALTH;
    }

    /** Punto a {@code distance} bloques del jugador, en direccion opuesta a la amenaza (x,z). */
    static int[] escapePoint(int px, int pz, double playerX, double playerZ,
                             double threatX, double threatZ, double distance) {
        double vx = playerX - threatX;
        double vz = playerZ - threatZ;
        double len = Math.hypot(vx, vz);
        if (len < 0.2) {
            vx = 1.0;
            vz = 0.0;
            len = 1.0;
        }
        return new int[] {
                px + (int) Math.round((vx / len) * distance),
                pz + (int) Math.round((vz / len) * distance)
        };
    }

    private static boolean isArcher(HostileEntity h) {
        String n = h.getType().getTranslationKey().toLowerCase();
        return n.contains("skeleton") || n.contains("stray") || n.contains("pillager") || n.contains("illusioner");
    }

    public void reset(MinecraftClient client) {
        if ((eating || shieldRaised) && client != null && client.options != null) {
            client.options.useKey.setPressed(false);
        }
        shieldRaised = false;
        if (swimmingUp && client != null && client.options != null) {
            client.options.jumpKey.setPressed(false);
        }
        eating = false;
        eatingSlot = -1;
        restoreSlot = -1;
        eatingTicks = 0;
        combatLookActive = false;
        swimmingUp = false;
        fleeingArcherUntilMs = 0L;
    }

    public boolean isEating() {
        return eating;
    }

    /** Ocupado con un reflejo: comiendo, peleando o huyendo de un arquero (pausa crafteo, casa e interacciones). */
    public boolean isBusyWithLook() {
        return eating || combatLookActive || System.currentTimeMillis() < fleeingArcherUntilMs;
    }

    public void onStartClientTick(MinecraftClient client) {
        if (client == null || client.player == null || client.options == null) return;
        if (eating && !client.player.isUsingItem()) {
            client.options.useKey.setPressed(false);
        }
    }

    public void tick(MinecraftClient client, BaritoneBridge baritone, EmoteController emotes) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null || !player.isAlive()) {
            reset(client);
            return;
        }

        combatLookActive = false;
        long now = System.currentTimeMillis();

        // 0. Rescate en agua profunda / lava
        boolean inLava = player.isInLava();
        boolean lowAir = player.isSubmergedInWater() && player.getAir() < (int) (player.getMaxAir() * 0.65f);
        if (inLava || lowAir) {
            swimmingUp = true;
            if (client.options != null) {
                client.options.jumpKey.setPressed(true);
            }
            if (inLava && (now - lastLavaDodgeMs) >= 6000L) {
                lastLavaDodgeMs = now;
                emotes.trigger("panic");
                if (baritone.isPathing()) {
                    baritone.executeSafe("invert");
                } else {
                    baritone.executeSafe("surface");
                }
                System.out.println("[BaritoneAI] Reflejo: tocando lava, saliendo hacia arriba.");
                DecisionLogger.log("REFLEJO", "Rescate de lava -> saltando y buscando salida");
            }
        } else if (swimmingUp) {
            swimmingUp = false;
            if (client.options != null) {
                client.options.jumpKey.setPressed(false);
            }
        }

        // 1. Auto-comer si tiene hambre o poca vida
        if (tickAutoEat(client, player, baritone, now)) {
            if (player.getHealth() >= 6.0f) {
                return;
            }
        }

        // 2. Evitar creepers muy cerca (escape direccional opuesto real, no #invert sin objetivo)
        CreeperEntity closestCreeper = null;
        float closestCreeperDist = 9.0f;
        for (Entity e : world.getEntities()) {
            if (e instanceof CreeperEntity c && c.isAlive()) {
                float d = c.distanceTo(player);
                if (d < closestCreeperDist) {
                    closestCreeperDist = d;
                    closestCreeper = c;
                }
            }
        }
        if (closestCreeper != null && (now - lastCreeperDodgeMs) >= 4500L) {
            lastCreeperDodgeMs = now;
            emotes.trigger("panic");
            int[] esc = escapePoint(player.getBlockX(), player.getBlockZ(), player.getX(), player.getZ(),
                    closestCreeper.getX(), closestCreeper.getZ(), 14.0);
            int ex = esc[0];
            int ez = esc[1];
            if (baritone.isPathing()) {
                baritone.cancel();
            }
            baritone.executeSafe("goto " + ex + " " + ez);
            System.out.println("[BaritoneAI] Reflejo: Creeper cercano (" + String.format(java.util.Locale.US, "%.1f", closestCreeperDist)
                    + "m), escapando hacia (" + ex + ", " + ez + ").");
            DecisionLogger.log("REFLEJO", "Creeper cercano -> escape direccional a (" + ex + "," + ez + ")");
        }

        // 2b. Levantar escudo automatico si hay arquero (esqueleto/stray/pillager/illusioner) a <16b
        boolean archerNear = false;
        HostileEntity shootingArcher = null;
        float shootingArcherDist = ARCHER_RANGE;
        for (Entity e : world.getEntities()) {
            if (e instanceof HostileEntity h && h.isAlive() && isArcher(h)) {
                float d = h.distanceTo(player);
                if (d >= ARCHER_RANGE) continue;
                archerNear = true;
                if (d < shootingArcherDist && d >= ARCHER_MELEE_RANGE && h.canSee(player)) {
                    shootingArcherDist = d;
                    shootingArcher = h;
                }
            }
        }
        boolean shieldInOffhand = player.getOffHandStack().isOf(net.minecraft.item.Items.SHIELD);

        // 2c. Huir de un arquero que lo tiene a tiro (le pegaron hace poco o tiene poca vida).
        // Prioridad al creeper: si recien esquivo uno, no pisar ese escape.
        if (shootingArcher != null && (now - lastCreeperDodgeMs) >= 4500L && (now - lastArcherFleeMs) >= 3000L
                && shouldFleeArcher(true, shootingArcherDist, player.hurtTime > 0, player.getHealth(), shieldInOffhand)) {
            lastArcherFleeMs = now;
            fleeingArcherUntilMs = now + 3000L;
            emotes.trigger("panic");
            int[] esc = escapePoint(player.getBlockX(), player.getBlockZ(), player.getX(), player.getZ(),
                    shootingArcher.getX(), shootingArcher.getZ(), ARCHER_FLEE_DISTANCE);
            if (baritone.isPathing()) {
                baritone.cancel();
            }
            baritone.executeSafe("goto " + esc[0] + " " + esc[1]);
            String who = shootingArcher.getName().getString();
            System.out.println("[BaritoneAI] Reflejo: " + who + " disparando a "
                    + String.format(java.util.Locale.US, "%.1f", shootingArcherDist) + "m, huyendo hacia (" + esc[0] + ", " + esc[1] + ").");
            DecisionLogger.log("REFLEJO", "Arquero " + who + " a "
                    + String.format(java.util.Locale.US, "%.0f", shootingArcherDist) + "m (hp="
                    + String.format(java.util.Locale.US, "%.1f", player.getHealth()) + ") -> huyendo a (" + esc[0] + "," + esc[1] + ")");
        }

        boolean holdShield = shouldHoldShield(archerNear, shieldInOffhand, eating);
        if (client.options != null) {
            if (holdShield) {
                client.options.useKey.setPressed(true);
                shieldRaised = true;
            } else if (shieldRaised) {
                // Soltar el escudo cuando ya no hay arqueros (antes quedaba levantado para siempre).
                // Si esta comiendo, la tecla la maneja tickAutoEat: no cortar la comida.
                if (!eating) {
                    client.options.useKey.setPressed(false);
                }
                shieldRaised = false;
            }
        }

        // 3. Autodefensa cuerpo a cuerpo contra hostiles pegados (no creepers ni endermen/piglins pacificos)
        HostileEntity nearest = null;
        float bestDist = 3.6f;
        for (Entity e : world.getEntities()) {
            if (!(e instanceof HostileEntity hostile) || !hostile.isAlive()) continue;
            if (e instanceof CreeperEntity) continue;
            if ((e instanceof EndermanEntity || e instanceof ZombifiedPiglinEntity) && !((MobEntity) e).isAttacking()) {
                continue;
            }
            float d = hostile.distanceTo(player);
            if (d < bestDist && player.canSee(hostile)) {
                bestDist = d;
                nearest = hostile;
            }
        }

        if (nearest != null && client.interactionManager != null) {
            combatLookActive = true;
            int weaponSlot = findBestWeaponSlot(player);
            if (weaponSlot >= 0) {
                player.getInventory().selectedSlot = weaponSlot;
            }
            lookAtEntity(player, nearest);
            if (player.getAttackCooldownProgress(0.5f) >= 0.9f) {
                client.interactionManager.attackEntity(player, nearest);
                player.swingHand(Hand.MAIN_HAND);
            }
        } else {
            tickAutoEquipArmor(client, player, now);
        }
    }

    private void tickAutoEquipArmor(MinecraftClient client, ClientPlayerEntity player, long now) {
        if ((now - lastArmorCheckMs) < 4000L) return;
        lastArmorCheckMs = now;
        if (client.interactionManager == null || client.currentScreen != null) return;
        if (player.isUsingItem() || client.interactionManager.isBreakingBlock()) return;
        if (player.currentScreenHandler != player.playerScreenHandler) return;
        if (!player.playerScreenHandler.getCursorStack().isEmpty()) return;

        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().main.get(i);
            if (st.isEmpty() || !(st.getItem() instanceof ArmorItem armor)) continue;
            EquipmentSlot eqSlot = armor.getSlotType();
            int armorIdx = eqSlot.getEntitySlotId();
            if (armorIdx < 0 || armorIdx > 3) continue;

            ItemStack current = player.getInventory().armor.get(armorIdx);
            if (armorScore(st) <= armorScore(current)) continue;

            int containerSlot = (i < 9) ? (36 + i) : i;
            int targetArmorSlot = switch (eqSlot) {
                case HEAD -> 5;
                case CHEST -> 6;
                case LEGS -> 7;
                case FEET -> 8;
                default -> -1;
            };
            if (targetArmorSlot < 0) continue;

            int syncId = player.playerScreenHandler.syncId;
            String itemName = st.getName().getString();
            if (current.isEmpty()) {
                client.interactionManager.clickSlot(syncId, containerSlot, 0, SlotActionType.QUICK_MOVE, player);
            } else {
                client.interactionManager.clickSlot(syncId, containerSlot, 0, SlotActionType.PICKUP, player);
                client.interactionManager.clickSlot(syncId, targetArmorSlot, 0, SlotActionType.PICKUP, player);
                client.interactionManager.clickSlot(syncId, containerSlot, 0, SlotActionType.PICKUP, player);
            }
            System.out.println("[BaritoneAI] Equipo automatico: " + itemName + " en " + eqSlot.getName());
            DecisionLogger.log("EQUIPO", "Equipada armadura " + itemName + " (" + eqSlot.getName() + ")");
            return;
        }
    }

    private float armorScore(ItemStack st) {
        if (st == null || st.isEmpty() || !(st.getItem() instanceof ArmorItem armor)) return -1.0f;
        float kb = (armor.getMaterial() != null) ? armor.getMaterial().getKnockbackResistance() : 0.0f;
        return armor.getProtection() * 10.0f + armor.getToughness() * 4.0f + kb * 5.0f;
    }

    private boolean tickAutoEat(MinecraftClient client, ClientPlayerEntity player, BaritoneBridge baritone, long now) {
        if (eating) {
            int food = player.getHungerManager().getFoodLevel();
            boolean finishedChewing = eatingTicks < 32 && !player.isUsingItem();
            if (client.currentScreen != null || eatingTicks <= 0 || finishedChewing || (food >= 19 && player.getHealth() >= 18.0f)) {
                if (client.options != null) {
                    client.options.useKey.setPressed(false);
                }
                if (restoreSlot >= 0 && restoreSlot < 9) {
                    player.getInventory().selectedSlot = restoreSlot;
                }
                eating = false;
                eatingSlot = -1;
                restoreSlot = -1;
                eatingTicks = 0;
                return false;
            }
            player.getInventory().selectedSlot = eatingSlot;
            if (!player.isUsingItem() && eatingTicks >= 34 && client.interactionManager != null) {
                client.interactionManager.interactItem(player, Hand.MAIN_HAND);
            }
            if (client.options != null) {
                client.options.useKey.setPressed(player.isUsingItem());
            }
            eatingTicks--;
            return true;
        }

        if (client.currentScreen != null || client.interactionManager == null) {
            return false;
        }
        if (player.currentScreenHandler != player.playerScreenHandler) {
            return false;
        }

        int foodLevel = player.getHungerManager().getFoodLevel();
        boolean critical = player.getHealth() < 12.0f || foodLevel <= 8;
        boolean needsFood = foodLevel <= 15 || (player.getHealth() < 16.0f && foodLevel < 20);
        if (!needsFood || (now - lastEatAttemptMs) < 3000L) {
            return false;
        }
        if (!critical && client.interactionManager.isBreakingBlock()) {
            return false;
        }

        int slot = findBestFoodSlot(player, foodLevel <= 6);
        if (slot < 0) {
            return false;
        }
        if (critical && baritone != null && baritone.isPathing()) {
            baritone.cancel();
        }
        if (slot >= 9) {
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, slot, 8, SlotActionType.SWAP, player);
            slot = 8;
        }

        restoreSlot = player.getInventory().selectedSlot;
        eatingSlot = slot;
        eating = true;
        eatingTicks = 38;
        lastEatAttemptMs = now;
        player.getInventory().selectedSlot = eatingSlot;
        client.interactionManager.interactItem(player, Hand.MAIN_HAND);
        if (client.options != null) {
            client.options.useKey.setPressed(player.isUsingItem());
        }
        System.out.println("[BaritoneAI] Reflejo: comiendo comida del slot " + eatingSlot + " (hambre=" + foodLevel + "/20).");
        DecisionLogger.log("REFLEJO", "Auto-comer " + player.getInventory().main.get(eatingSlot).getName().getString()
                + " (hambre=" + foodLevel + "/20, hp=" + String.format(java.util.Locale.US, "%.1f", player.getHealth()) + ")");
        return true;
    }

    private int findBestFoodSlot(ClientPlayerEntity player, boolean allowRisky) {
        int bestSlot = -1;
        int bestScore = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().main.get(i);
            if (st.isEmpty() || !st.isFood()) continue;
            String id = Registries.ITEM.getId(st.getItem()).getPath();
            boolean risky = id.equals("rotten_flesh") || id.equals("spider_eye")
                    || id.equals("pufferfish") || id.equals("poisonous_potato")
                    || id.equals("chorus_fruit") || id.equals("chicken");
            if (risky && !allowRisky) continue;
            FoodComponent fc = st.getItem().getFoodComponent();
            int score = (fc != null ? fc.getHunger() * 10 : 10) - (risky ? 100 : 0);
            if (i < 9) score += 2;
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private int findBestWeaponSlot(ClientPlayerEntity player) {
        int bestSlot = -1;
        float bestScore = 0.0f;
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().main.get(i);
            if (st.isEmpty()) continue;
            float score = ModKnowledge.getMeleeWeaponScore(st);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestScore > 0.0f ? bestSlot : -1;
    }

    private void lookAtEntity(ClientPlayerEntity player, Entity target) {
        double dx = target.getX() - player.getX();
        double dy = (target.getY() + target.getHeight() * 0.5) - player.getEyeY();
        double dz = target.getZ() - player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float pitch = (float) (-(Math.atan2(dy, horiz) * (180.0 / Math.PI)));
        player.setYaw(yaw);
        player.setHeadYaw(yaw);
        player.setPitch(MathHelper.clamp(pitch, -89.0f, 89.0f));
    }
}
