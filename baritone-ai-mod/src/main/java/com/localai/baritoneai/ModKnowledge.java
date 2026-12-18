package com.localai.baritoneai;

import com.google.common.collect.Multimap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.ChickenEntity;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.passive.RabbitEntity;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MiningToolItem;
import net.minecraft.item.PickaxeItem;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ModKnowledge {
    private static final Set<String> PROTECTED_EXACT_PATHS = Set.of(
            "chest", "trapped_chest", "ender_chest", "barrel", "crafting_table", "furnace",
            "smoker", "blast_furnace", "anvil", "chipped_anvil", "damaged_anvil",
            "enchanting_table", "beacon", "bookshelf", "chiseled_bookshelf", "spawner",
            "hopper", "dispenser", "dropper", "lectern", "brewing_stand", "torch",
            "wall_torch", "soul_torch", "soul_wall_torch", "lantern", "soul_lantern",
            "bell", "campfire", "soul_campfire", "jukebox", "note_block", "stonecutter",
            "smithing_table", "grindstone", "cartography_table", "loom", "composter",
            "bountyboard", "cooking_pot", "cutting_board", "stove", "skillet", "basket",
            "grave", "gravestone", "tombstone", "cobblestone", "stone_bricks", "glass",
            "spell_binding", "runic_forge", "monk_workbench", "archers_workbench",
            "crafting_altar", "jewelers_kit", "nasa_workbench", "notice_board", "blackboard"
    );

    private static final Set<String> PROTECTED_SUBSTRINGS = Set.of(
            "shulker_box", "chest", "barrel", "waystone", "sharestone", "portstone",
            "bountyboard", "cooking_pot", "flower_pot", "cutting_board", "backpack",
            "gravestone", "tombstone", "slot_machine", "roulette", "blackjack", "casino",
            "fortune_wheel", "duck_derby", "dealer_station", "plinko",
            "controller", "terminal", "storage_monitor", "drawer", "inscriber", "charger",
            "generator", "reactor", "capacitor", "mana_pool", "mana_spreader", "apothecary",
            "pedestal", "alembic", "water_wheel", "windmill", "mechanical_", "gearbox",
            "clutch", "encased_", "depot", "basin", "blaze_burner", "steam_engine",
            "bridge", "counter", "cabinet", "cupboard", "bookshelf", "enchanting",
            "anvil", "beacon", "banner", "lantern", "torch", "fence", "gate",
            "glass_pane", "stained_glass", "tinted_glass", "trapdoor", "spawner", "hopper",
            "budding_", "ship_helm", "workbench", "_planks_", "nuke"
    );

    private static final Set<String> PROTECTED_SUFFIXES = Set.of(
            "_bed", "_planks", "_door", "_stairs", "_slab", "_sign", "_wall_sign",
            "_hanging_sign", "_wall_hanging_sign", "_chair", "_bench", "_couch",
            "_table", "_crate", "_shelf", "_sink", "_desk", "_lamp", "_machine",
            "_bag", "_bale", "_seat", "_stool", "_sofa", "_nightstand", "_trim"
    );

    private static final Set<String> DANGEROUS_INTERACT_SUBSTRINGS = Set.of(
            "tnt", "nuke", "spawner", "respawn_anchor", "end_crystal", "lava", "fire",
            "magma", "cactus", "wither_rose", "command_block", "structure_block", "jigsaw",
            "ship_helm"
    );

    private static final Set<String> SIT_TRAP_SUBSTRINGS = Set.of(
            "_seat", "_chair", "_stool", "_sofa", "_bench", "_couch", "ship_helm"
    );

    private static final Set<String> PRIVATE_STORAGE_SUBSTRINGS = Set.of(
            "chest", "barrel", "shulker", "drawer", "crate", "cabinet", "cupboard",
            "backpack", "gravestone", "tombstone", "hopper", "dropper", "dispenser", "safe"
    );

    private static final Set<String> SAFE_MOD_HUNT_PATHS = Set.of(
            "duck", "boar", "deer", "turkey", "pheasant", "crab", "tortoise"
    );

    private static final Set<String> UNSAFE_ENTITY_PATHS = Set.of(
            "wolf", "cat", "ocelot", "horse", "donkey", "mule", "llama", "trader_llama",
            "iron_golem", "snow_golem", "villager", "wandering_trader", "allay", "axolotl",
            "dolphin", "panda", "polar_bear", "bear", "grizzly_bear", "rhino", "elephant",
            "hippo", "lion", "alligator", "snake", "rattlesnake", "coral_snake", "chocobo",
            "bee", "fox", "parrot", "frog", "turtle", "sniffer", "camel"
    );

    private static volatile String cachedModpackSummary = null;
    private static volatile int cachedGameplayModCount = -1;

    private ModKnowledge() {}

    private static boolean isModLoadedSafe(String modId) {
        try {
            return FabricLoader.getInstance().isModLoaded(modId);
        } catch (Throwable t) {
            return false;
        }
    }

    public static int getLoadedGameplayModCount() {
        if (cachedGameplayModCount >= 0) return cachedGameplayModCount;
        getModpackSummary();
        return Math.max(0, cachedGameplayModCount);
    }

    public static String getModpackSummary() {
        if (cachedModpackSummary != null) {
            return cachedModpackSummary;
        }
        Map<String, List<String>> groups = new LinkedHashMap<>();
        int count = 0;

        count += addIfLoaded(groups, "Comida/Cultivos", "farmersdelight", "Farmer's Delight (cultivos silvestres farmersdelight:wild_*, ollas, tablas)");
        count += addIfLoaded(groups, "Comida/Cultivos", "mynethersdelight", "My Nether's Delight");
        count += addIfLoaded(groups, "Comida/Cultivos", "sliceanddice", "Slice & Dice");

        count += addIfLoaded(groups, "Exploracion/Viaje", "waystones", "Waystones (activar con action: interact)");
        count += addIfLoaded(groups, "Exploracion/Viaje", "bountiful", "Bountiful (tablones de misiones en aldeas con action: interact)");
        count += addIfLoaded(groups, "Exploracion/Viaje", "terralith", "Terralith (biomas complejos)");
        count += addIfLoaded(groups, "Exploracion/Viaje", "t_and_t", "Towns & Towers");
        count += addIfLoaded(groups, "Exploracion/Viaje", "dungeons_arise", "Dungeons Arise");
        count += addIfLoaded(groups, "Exploracion/Viaje", "mr_dungeons_andtaverns", "Dungeons & Taverns");
        count += addIfLoaded(groups, "Exploracion/Viaje", "naturescompass", "Nature's Compass (use_item)");
        count += addIfLoaded(groups, "Exploracion/Viaje", "explorerscompass", "Explorer's Compass (use_item)");

        count += addIfLoaded(groups, "Magia/RPG", "botania", "Botania (flores misticas botania:*_mystical_flower)");
        count += addIfLoaded(groups, "Magia/RPG", "spectrum", "Spectrum (geodas y cristales spectrum:*_cluster)");
        count += addIfLoaded(groups, "Magia/RPG", "spell_engine", "Spell Engine / RPG Series (Wizards/Paladins/Archers/Runes)");
        count += addIfLoaded(groups, "Magia/RPG", "simplyswords", "Simply Swords (armas cuerpo a cuerpo, runic_forge)");
        count += addIfLoaded(groups, "Magia/RPG", "artifacts", "Artifacts / Trinkets / Jewelry (jewelry:gem_vein)");

        count += addIfLoaded(groups, "Tecnologia/Menas", "create", "Create (create:zinc_ore, maquinas, hand_crank, depot)");
        count += addIfLoaded(groups, "Tecnologia/Menas", "techreborn", "Tech Reborn (techreborn:rubber_log, menas nuevas)");
        count += addIfLoaded(groups, "Tecnologia/Menas", "mythicmetals", "Mythic Metals (menas mythicmetals:*_ore)");
        count += addIfLoaded(groups, "Tecnologia/Menas", "ae2", "AE2 (ae2:quartz_cluster) / Tom's Storage");
        count += addIfLoaded(groups, "Tecnologia/Menas", "powah", "Powah");
        count += addIfLoaded(groups, "Tecnologia/Menas", "alloy_forgery", "Alloy Forgery");
        count += addIfLoaded(groups, "Tecnologia/Menas", "ad_astra", "Ad Astra");
        count += addIfLoaded(groups, "Tecnologia/Menas", "valkyrienskies", "Valkyrien Skies / Eureka");

        count += addIfLoaded(groups, "Fauna/Mundo", "naturalist", "Naturalist (patos, ciervos, jabalies, osos, serpientes)");
        count += addIfLoaded(groups, "Fauna/Mundo", "chococraft", "Chococraft (chocobos y chococraft:gysahl_green)");
        count += addIfLoaded(groups, "Fauna/Mundo", "friendsandfoes", "Friends & Foes");
        count += addIfLoaded(groups, "Fauna/Mundo", "adventurez", "AdventureZ");
        count += addIfLoaded(groups, "Fauna/Mundo", "bosses_of_mass_destruction", "BOMD (jefes peligrosos)");
        count += addIfLoaded(groups, "Fauna/Mundo", "roulettecasino", "MineVegas Casino (roulettecasino:slot_machine/roulette_table/fortune_wheel con interact)");
        count += addIfLoaded(groups, "Fauna/Mundo", "supplementaries", "Supplementaries (wild_flax, globe, notice_board)");
        count += addIfLoaded(groups, "Fauna/Mundo", "handcrafted", "Handcrafted");
        count += addIfLoaded(groups, "Fauna/Mundo", "chipped", "Chipped (mesas de decoracion)");
        count += addIfLoaded(groups, "Fauna/Mundo", "deeperdarker", "Deeper & Darker");
        count += addIfLoaded(groups, "Fauna/Mundo", "fallingtree", "FallingTree (talar el tronco base derriba el arbol entero)");
        count += addIfLoaded(groups, "Fauna/Mundo", "travelersbackpack", "Traveler's Backpack");
        count += addIfLoaded(groups, "Fauna/Mundo", "yigd", "You're in Grave Danger (tumbas al morir)");

        cachedGameplayModCount = count;
        if (groups.isEmpty()) {
            cachedModpackSummary = "Entorno vanilla/modded estandar; usa IDs exactos de bloques y entidades que veas en tu telemetria.";
            return cachedModpackSummary;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("MODPACK ACTIVO (").append(count).append(" mods de contenido detectados):\n");
        for (Map.Entry<String, List<String>> e : groups.entrySet()) {
            sb.append("- ").append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append("\n");
        }
        cachedModpackSummary = sb.toString().trim();
        return cachedModpackSummary;
    }

    private static int addIfLoaded(Map<String, List<String>> groups, String group, String modId, String label) {
        if (isModLoadedSafe(modId)) {
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(label);
            return 1;
        }
        return 0;
    }

    public static boolean isProtectedStructureBlock(Identifier id) {
        if (id == null) return false;
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (PROTECTED_EXACT_PATHS.contains(path)) return true;
        if (ns.equals("waystones") || ns.equals("bountiful") || ns.equals("yigd")
                || ns.equals("roulettecasino") || ns.equals("casinodeco") || ns.equals("casinosound")
                || ns.equals("minevegas") || ns.equals("toms_storage") || ns.equals("extended_drawers")
                || ns.equals("travelersbackpack") || ns.equals("mcwbridges") || ns.equals("handcrafted")
                || ns.equals("chipped") || ns.equals("spell_engine") || ns.equals("archers")
                || ns.equals("paladins") || ns.equals("runes")) {
            return true;
        }
        for (String suf : PROTECTED_SUFFIXES) {
            if (path.endsWith(suf)) return true;
        }
        for (String sub : PROTECTED_SUBSTRINGS) {
            if (path.contains(sub)) return true;
        }
        return false;
    }

    public static boolean isDisallowBreakBlock(Identifier id) {
        if (id == null) return false;
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        // Mantener la lista compacta para el A* de Baritone: proteger estaciones, cofres, tumbas y bloques clave de mods
        if (ns.equals("waystones") || ns.equals("bountiful") || ns.equals("yigd")
                || ns.equals("roulettecasino") || ns.equals("toms_storage")
                || ns.equals("extended_drawers") || ns.equals("travelersbackpack")
                || ns.equals("spell_engine") || ns.equals("archers")
                || ns.equals("paladins") || ns.equals("runes")) {
            return true;
        }
        if (path.contains("budding_") || path.contains("shulker_box")
                || path.equals("chest") || path.equals("trapped_chest") || path.equals("ender_chest")
                || path.equals("barrel") || path.equals("spawner") || path.equals("beacon")
                || path.equals("enchanting_table") || path.equals("furnace") || path.equals("blast_furnace")
                || path.equals("smoker") || path.equals("crafting_table") || path.equals("anvil")
                || path.equals("cooking_pot") || path.equals("cutting_board") || path.equals("stove")
                || path.equals("skillet") || path.equals("runic_forge") || path.equals("jewelers_kit")
                || path.equals("nasa_workbench") || path.endsWith("_bed")
                || path.contains("mana_pool") || path.contains("apothecary")
                || path.contains("forge_controller") || path.contains("terminal")) {
            return true;
        }
        return false;
    }

    public static boolean isProtectedMineTarget(String rawOrResolved) {
        if (rawOrResolved == null || rawOrResolved.isBlank()) return false;
        String clean = rawOrResolved.trim().toLowerCase(Locale.ROOT);
        Identifier parsed = Identifier.tryParse(clean.contains(":") ? clean : ("minecraft:" + clean));
        if (parsed != null) {
            return isProtectedStructureBlock(parsed);
        }
        for (String sub : PROTECTED_SUBSTRINGS) {
            if (clean.contains(sub)) return true;
        }
        return false;
    }

    public static boolean isSafeToInteractBlock(Identifier id) {
        if (id == null) return false;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        if (ns.equals("yigd") || ns.equals("casinosound")) return false;
        for (String bad : DANGEROUS_INTERACT_SUBSTRINGS) {
            if (path.contains(bad)) return false;
        }
        for (String priv : PRIVATE_STORAGE_SUBSTRINGS) {
            if (path.contains(priv)) return false;
        }
        return true;
    }

    public static boolean isSitTrapBlock(Identifier id) {
        if (id == null) return false;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        for (String s : SIT_TRAP_SUBSTRINGS) {
            if (path.contains(s)) return true;
        }
        return false;
    }

    public static boolean isInteractivePoiBlock(Identifier id, BlockState state) {
        if (id == null || !isSafeToInteractBlock(id) || isSitTrapBlock(id)) return false;
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);

        if (ns.equals("waystones") && (path.contains("waystone") || path.contains("sharestone") || path.contains("portstone"))) {
            return true;
        }
        if (ns.equals("bountiful") && path.contains("bounty")) {
            return true;
        }
        if (ns.equals("roulettecasino") && (path.contains("slot_machine") || path.contains("roulette")
                || path.contains("blackjack") || path.contains("fortune_wheel")
                || path.contains("plinko") || path.contains("duck_derby") || path.contains("dealer_station"))) {
            return true;
        }
        if (ns.equals("farmersdelight") && (path.contains("cooking_pot") || path.contains("cutting_board")
                || path.contains("stove") || path.contains("skillet"))) {
            return true;
        }
        if (ns.equals("botania") && (path.contains("pool") || path.contains("apothecary")
                || path.contains("altar") || path.contains("spreader"))) {
            return true;
        }
        if (ns.equals("create") && (path.contains("depot") || path.contains("basin")
                || path.equals("hand_crank") || path.equals("desk_bell")
                || path.equals("analog_lever") || path.equals("clipboard") || path.equals("display_board"))) {
            return true;
        }
        if (ns.equals("supplementaries") && (path.equals("globe") || path.equals("globe_sepia")
                || path.equals("notice_board") || path.equals("blackboard")
                || path.equals("crank") || path.equals("cracked_bell"))) {
            return true;
        }
        if (ns.equals("chipped") && (path.equals("alchemy_bench") || path.equals("botanist_workbench")
                || path.equals("carpenters_table") || path.equals("glassblower")
                || path.equals("loom_table") || path.equals("mason_table") || path.equals("tinkering_table"))) {
            return true;
        }
        if ((ns.equals("spell_engine") && path.equals("spell_binding"))
                || (ns.equals("archers") && path.equals("archers_workbench"))
                || (ns.equals("paladins") && path.equals("monk_workbench"))
                || (ns.equals("simplyswords") && path.equals("runic_forge"))
                || (ns.equals("runes") && path.equals("crafting_altar"))
                || (ns.equals("jewelry") && path.equals("jewelers_kit"))
                || (ns.equals("ad_astra") && path.equals("nasa_workbench"))) {
            return true;
        }
        if ((ns.equals("techreborn") || ns.equals("ae2") || ns.equals("powah")
                || ns.equals("alloy_forgery") || ns.equals("toms_storage") || ns.equals("spectrum"))
                && (path.contains("terminal") || path.contains("controller") || path.contains("pedestal")
                || path.contains("charger") || path.contains("inscriber") || path.contains("machine")
                || path.contains("generator") || path.contains("furnace") || path.contains("anvil")
                || path.contains("workbench"))) {
            return true;
        }
        return path.equals("sweet_berry_bush")
                || path.equals("bell")
                || path.equals("campfire")
                || path.equals("soul_campfire")
                || path.equals("stonecutter")
                || path.equals("smithing_table")
                || path.equals("enchanting_table")
                || path.equals("brewing_stand")
                || path.equals("lectern")
                || path.equals("grindstone")
                || path.equals("cartography_table")
                || path.equals("loom")
                || path.equals("jukebox")
                || path.equals("beehive")
                || path.equals("bee_nest")
                || path.endsWith("_bed");
    }

    public static boolean isGatherableNaturalBlock(Identifier id) {
        if (id == null) return false;
        if (isProtectedStructureBlock(id)) return false;
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);

        if (path.endsWith("_log") || path.endsWith("_stem")) return true;
        if (path.endsWith("_ore") || path.contains("_ore_")) return true;
        if (ns.equals("jewelry") && path.endsWith("gem_vein")) return true;
        if (ns.equals("ae2") && path.endsWith("_cluster")) return true;
        if (ns.equals("botania") && (path.contains("mystical_flower") || path.contains("double_flower"))) return true;
        if (ns.equals("spectrum") && path.endsWith("_cluster")) return true;
        if (ns.equals("chococraft") && path.equals("gysahl_green")) return true;
        if (ns.equals("supplementaries") && path.equals("wild_flax")) return true;
        if (ns.equals("farmersdelight") && (path.startsWith("wild_")
                || path.equals("cabbages") || path.equals("onions")
                || path.equals("tomatoes") || path.equals("budding_tomatoes")
                || path.equals("rice") || path.equals("rice_panicles"))) {
            return true;
        }
        return path.equals("sweet_berry_bush")
                || path.equals("sugar_cane")
                || path.equals("melon")
                || path.equals("pumpkin")
                || path.equals("wheat")
                || path.equals("carrots")
                || path.equals("potatoes")
                || path.equals("beetroots");
    }

    public static boolean isUsableInterestingItem(Identifier id) {
        if (id == null) return false;
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (ns.equals("naturescompass") || ns.equals("explorerscompass")) return true;
        if (ns.equals("waystones") && (path.contains("warp_stone") || path.contains("scroll"))) return true;
        if (ns.equals("patchouli") || ns.equals("modonomicon") || path.contains("lexicon") || path.contains("guide_book")) return true;
        return path.equals("potion") || path.equals("spyglass") || path.equals("goat_horn");
    }

    public static int requiredPickaxeTier(Identifier bid, boolean toolRequired) {
        if (bid == null) return -1;
        String path = bid.getPath().toLowerCase(Locale.ROOT);

        if (path.contains("obsidian") || path.contains("ancient_debris") || path.contains("netherite")
                || path.contains("adamantite_ore") || path.contains("orichalcum_ore")
                || path.contains("palladium_ore") || path.contains("mythril_ore")
                || path.contains("starrite_ore") || path.contains("stormyx_ore")
                || path.contains("iridium_ore")) {
            return 3;
        }
        if (path.contains("diamond_ore") || path.contains("gold_ore")
                || path.contains("redstone_ore") || path.contains("emerald_ore")
                || path.contains("ruby_ore") || path.contains("sapphire_ore")
                || path.contains("peridot_ore") || path.contains("uraninite_ore")
                || path.contains("tungsten_ore") || path.contains("titanium_ore")
                || path.contains("platinum_ore") || path.contains("carmot_ore")
                || path.contains("kyber_ore") || path.contains("promethium_ore")
                || path.contains("midas_gold_ore") || path.contains("runite_ore")
                || path.endsWith("gem_vein")) {
            return 2;
        }
        if (path.contains("iron_ore") || path.contains("copper_ore") || path.contains("lapis_ore")
                || path.contains("zinc_ore") || path.contains("tin_ore") || path.contains("lead_ore")
                || path.contains("silver_ore") || path.contains("nickel_ore")
                || path.contains("bauxite_ore") || path.contains("galena_ore")
                || path.contains("manganese_ore") || path.contains("osmium_ore")
                || path.contains("quadrillum_ore") || path.contains("aquarium_ore")
                || path.contains("banglum_ore") || path.contains("cinnabar_ore")
                || path.contains("pyrite_ore") || path.contains("sodalite_ore")
                || path.contains("sphalerite_ore") || path.contains("certus_quartz")
                || path.endsWith("_cluster")) {
            return 1;
        }
        if (path.contains("coal_ore") || path.contains("nether_quartz_ore")) {
            return 0;
        }
        if (path.endsWith("_ore") || path.contains("_ore_")) {
            return 1;
        }
        if (toolRequired
                || path.equals("stone") || path.equals("cobblestone") || path.contains("deepslate")
                || path.equals("netherrack") || path.equals("basalt") || path.equals("blackstone")
                || path.equals("andesite") || path.equals("diorite") || path.equals("granite")
                || path.equals("tuff") || path.equals("sandstone") || path.equals("calcite")
                || path.equals("dripstone_block")) {
            return 0;
        }
        return -1;
    }

    public static boolean isHuntableEdibleAnimal(Entity e) {
        if (e == null || !e.isAlive()) return false;
        if (e instanceof PlayerEntity || e instanceof HostileEntity || e instanceof MerchantEntity) return false;
        if (e instanceof TameableEntity tame && tame.isTamed()) return false;
        if (e.hasCustomName()) return false;

        Identifier tid = Registries.ENTITY_TYPE.getId(e.getType());
        String path = tid.getPath().toLowerCase(Locale.ROOT);
        if (UNSAFE_ENTITY_PATHS.contains(path)) return false;

        if (e instanceof PigEntity || e instanceof CowEntity || e instanceof SheepEntity
                || e instanceof ChickenEntity || e instanceof RabbitEntity) {
            return true;
        }
        return SAFE_MOD_HUNT_PATHS.contains(path);
    }

    public static boolean isInspectableNpcOrEntity(Entity e) {
        if (!(e instanceof LivingEntity living) || !living.isAlive()) return false;
        if (e instanceof PlayerEntity || e instanceof HostileEntity) return false;
        if (e instanceof MerchantEntity || e instanceof AnimalEntity) return true;
        Identifier tid = Registries.ENTITY_TYPE.getId(e.getType());
        String ns = tid.getNamespace().toLowerCase(Locale.ROOT);
        return !ns.equals("minecraft");
    }

    public static String formatEntityLabel(Entity e) {
        if (e == null) return "entidad";
        Identifier tid = Registries.ENTITY_TYPE.getId(e.getType());
        String display = e.getType().getName().getString();
        if (!tid.getNamespace().equals("minecraft")) {
            return display + " [" + tid.getNamespace() + ":" + tid.getPath() + "]";
        }
        return display;
    }

    public static String formatBlockId(Identifier bid) {
        if (bid == null) return "";
        return bid.getNamespace().equals("minecraft") ? bid.getPath() : bid.toString();
    }

    public static float getMeleeWeaponScore(ItemStack st) {
        if (st == null || st.isEmpty()) return 0.0f;
        float score = 0.0f;
        if (st.getItem() instanceof SwordItem sword) {
            score = 30.0f + sword.getAttackDamage();
        } else if (st.getItem() instanceof AxeItem axe) {
            score = 20.0f + axe.getAttackDamage();
        } else if (st.getItem() instanceof PickaxeItem pick) {
            score = 10.0f + pick.getAttackDamage();
        } else if (st.getItem() instanceof MiningToolItem tool) {
            score = 5.0f + tool.getAttackDamage();
        }

        try {
            Multimap<EntityAttribute, EntityAttributeModifier> mods = st.getAttributeModifiers(EquipmentSlot.MAINHAND);
            if (mods != null && mods.containsKey(EntityAttributes.GENERIC_ATTACK_DAMAGE)) {
                Collection<EntityAttributeModifier> dmgMods = mods.get(EntityAttributes.GENERIC_ATTACK_DAMAGE);
                double bonusDmg = 0.0;
                for (EntityAttributeModifier m : dmgMods) {
                    if (m.getOperation() == EntityAttributeModifier.Operation.ADDITION) {
                        bonusDmg += m.getValue();
                    }
                }
                if (bonusDmg >= 3.0) {
                    float attrScore = (st.getItem() instanceof PickaxeItem || st.getItem() instanceof MiningToolItem)
                            ? (float) (12.0 + bonusDmg)
                            : (float) (28.0 + bonusDmg);
                    if (attrScore > score) {
                        score = attrScore;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return score;
    }
}
