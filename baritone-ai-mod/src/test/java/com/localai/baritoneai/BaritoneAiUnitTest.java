package com.localai.baritoneai;

import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class BaritoneAiUnitTest {

    @Test
    void aiConfigDefaultsHierarchyAndSafeHotReload(@TempDir Path tmp) throws Exception {
        Path cfgPath = tmp.resolve("clanky_test.json");
        AiConfig cfg = AiConfig.loadFrom(cfgPath, true);
        assertTrue(Files.exists(cfgPath));
        assertTrue(cfg.mainGoal.toUpperCase().contains("SOBREVIVIR"));
        assertFalse(cfg.shortTermGoal.isBlank());
        assertFalse(cfg.mediumTermGoal.isBlank());
        assertFalse(cfg.hasHome);
        assertEquals("Qwen3.5-9B-Q4_K_M.gguf", cfg.model);
        assertTrue(cfg.wantsHouseGoal());

        long mtimeBefore = Files.getLastModifiedTime(cfgPath).toMillis();
        Thread.sleep(20);
        AiConfig quiet = AiConfig.loadFrom(cfgPath, false);
        long mtimeAfter = Files.getLastModifiedTime(cfgPath).toMillis();
        assertEquals(mtimeBefore, mtimeAfter, "loadQuiet must not rewrite config file");
        assertEquals(cfg.mainGoal, quiet.mainGoal);
        assertEquals(cfg.shortTermGoal, quiet.shortTermGoal);
        assertEquals(cfg.mediumTermGoal, quiet.mediumTermGoal);

        // Corrupted/partial JSON during live edit must return null instead of wiping live config
        Path badPath = tmp.resolve("clanky_partial.json");
        Files.writeString(badPath, "{\"mainGoal\": \"SOBREVIVIR\", ", StandardCharsets.UTF_8);
        assertNull(AiConfig.loadQuietOrNull(badPath), "Partial JSON must not reset active config");
        assertNotNull(AiConfig.loadQuietOrNull(cfgPath), "Valid JSON must load cleanly");
    }

    @Test
    void aiConfigSanitizeAndWantsHouseEdgeCases() {
        AiConfig cfg = new AiConfig();
        cfg.mainGoal = "   ";
        cfg.shortTermGoal = "";
        cfg.mediumTermGoal = "";
        cfg.listenMode = "invalid";
        cfg.temperature = 9.0;
        cfg.timeoutSeconds = 1;
        cfg.maxHomeRadius = 5;
        cfg.sanitize();

        assertEquals(AiConfig.DEFAULT_MAIN_GOAL, cfg.mainGoal);
        assertEquals("", cfg.shortTermGoal, "Explicitly cleared shortTermGoal must stay empty");
        assertEquals("", cfg.mediumTermGoal, "Explicitly cleared mediumTermGoal must stay empty");
        assertEquals("trigger", cfg.listenMode);
        assertEquals(0.65, cfg.temperature, 1e-6);
        assertEquals(15, cfg.timeoutSeconds);
        assertEquals(30, cfg.maxHomeRadius);
        assertTrue(cfg.wantsHouseGoal(), "When both short & medium are empty and no home, house survival stays allowed");

        cfg.shortTermGoal = "Probar flores de Botania";
        cfg.mediumTermGoal = "Explorar dungeons de Dungeons Arise";
        assertFalse(cfg.wantsHouseGoal(), "Non-house short & medium goals should not force house auto-build");

        // Negation & word-boundary checks
        cfg.shortTermGoal = "Explorar el mapa sin casa todavia";
        cfg.mediumTermGoal = "Juntar materiales en base a los mods";
        assertFalse(cfg.wantsHouseGoal(), "Negated 'sin casa' and unrelated 'en base a' must NOT enable house auto-build");

        cfg.shortTermGoal = "NO construyas casa aun";
        cfg.mediumTermGoal = "Conseguir comida";
        assertFalse(cfg.wantsHouseGoal(), "Explicit 'NO construyas casa' must disable house auto-build");

        cfg.shortTermGoal = "Conseguir comida";
        cfg.mediumTermGoal = "Construir una casa propia";
        assertTrue(cfg.wantsHouseGoal());
        cfg.hasHome = true;
        assertFalse(cfg.wantsHouseGoal());
    }

    @Test
    void modKnowledgeProtectsRealModStructuresWithoutFalsePositives() {
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("minecraft", "chest")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("minecraft", "oak_planks")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("minecraft", "red_bed")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("waystones", "waystone")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("bountiful", "bountyboard")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("create", "mechanical_press")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("botania", "mana_pool")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("ae2", "crafting_terminal")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("ae2", "flawless_budding_quartz")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("spectrum", "budding_citrine")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("yigd", "grave")));
        // Real MineVegas Casino namespaces
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("roulettecasino", "slot_machine")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("roulettecasino", "fortune_wheel")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("casinodeco", "casino_sofa")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("casinosound", "casino_speaker")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("farmersdelight", "cooking_pot")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("farmersdelight", "rice_bag")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("chipped", "acacia_planks_mosaic")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("handcrafted", "acacia_nightstand")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("vs_eureka", "oak_ship_helm")));
        assertTrue(ModKnowledge.isProtectedStructureBlock(new Identifier("mythicmetals", "banglum_nuke_core")));

        // Critical non-false-positive checks (gravel != grave, potatoes != pot)
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("minecraft", "gravel")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("minecraft", "potatoes")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("farmersdelight", "wild_potatoes")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("minecraft", "oak_log")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("techreborn", "rubber_log")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("create", "zinc_ore")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("botania", "white_mystical_flower")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("chococraft", "gysahl_green")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("supplementaries", "wild_flax")));
        assertFalse(ModKnowledge.isProtectedStructureBlock(new Identifier("jewelry", "gem_vein")));

        // Disallow-break set stays focused (excludes chipped decorative blocks & cobblestone)
        assertTrue(ModKnowledge.isDisallowBreakBlock(new Identifier("waystones", "waystone")));
        assertTrue(ModKnowledge.isDisallowBreakBlock(new Identifier("bountiful", "bountyboard")));
        assertTrue(ModKnowledge.isDisallowBreakBlock(new Identifier("roulettecasino", "slot_machine")));
        assertTrue(ModKnowledge.isDisallowBreakBlock(new Identifier("ae2", "flawless_budding_quartz")));
        assertFalse(ModKnowledge.isDisallowBreakBlock(new Identifier("minecraft", "cobblestone")));
        assertFalse(ModKnowledge.isDisallowBreakBlock(new Identifier("chipped", "acacia_planks_mosaic")));
    }

    @Test
    void modKnowledgeInteractivePoiGatherablesAndPickaxeTiers() {
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("waystones", "waystone"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("bountiful", "bountyboard"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("minecraft", "sweet_berry_bush"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("farmersdelight", "cooking_pot"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("botania", "mana_pool"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("create", "depot"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("create", "hand_crank"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("roulettecasino", "slot_machine"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("roulettecasino", "fortune_wheel"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("supplementaries", "globe"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("spell_engine", "spell_binding"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("simplyswords", "runic_forge"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("paladins", "monk_workbench"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("archers", "archers_workbench"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("chipped", "botanist_workbench"), null));
        assertTrue(ModKnowledge.isInteractivePoiBlock(new Identifier("minecraft", "bell"), null));

        // Sit-traps, unsafe blocks, and private containers excluded
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("create", "red_seat"), null), "Seats cause sitting softlock");
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("roulettecasino", "casino_chair"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("casinodeco", "casino_sofa"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("vs_eureka", "oak_ship_helm"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("minecraft", "tnt"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("mythicmetals", "banglum_nuke_core"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("minecraft", "chest"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("minecraft", "barrel"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("yigd", "grave"), null));
        assertFalse(ModKnowledge.isInteractivePoiBlock(new Identifier("minecraft", "stone"), null));

        // Natural gatherables (vanilla + real modpack blocks)
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("minecraft", "oak_log")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("techreborn", "rubber_log")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("create", "zinc_ore")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("mythicmetals", "tin_ore")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("jewelry", "gem_vein")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("ae2", "quartz_cluster")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("farmersdelight", "wild_cabbages")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("chococraft", "gysahl_green")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("supplementaries", "wild_flax")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("botania", "white_mystical_flower")));
        assertTrue(ModKnowledge.isGatherableNaturalBlock(new Identifier("spectrum", "topaz_cluster")));

        // Must NOT be gatherable: water, budding blocks, player storage bags/crates, protected blocks
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("minecraft", "water")));
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("spectrum", "budding_citrine")));
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("ae2", "flawless_budding_quartz")));
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("farmersdelight", "rice_bag")));
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("farmersdelight", "rice_bale")));
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("waystones", "waystone")));
        assertFalse(ModKnowledge.isGatherableNaturalBlock(new Identifier("minecraft", "oak_planks")));

        // Pickaxe tier mapping for vanilla + modded ores
        assertEquals(-1, ModKnowledge.requiredPickaxeTier(new Identifier("minecraft", "oak_log"), false));
        assertEquals(0, ModKnowledge.requiredPickaxeTier(new Identifier("minecraft", "coal_ore"), true));
        assertEquals(0, ModKnowledge.requiredPickaxeTier(new Identifier("minecraft", "stone"), true));
        assertEquals(1, ModKnowledge.requiredPickaxeTier(new Identifier("minecraft", "iron_ore"), true));
        assertEquals(1, ModKnowledge.requiredPickaxeTier(new Identifier("create", "zinc_ore"), true));
        assertEquals(1, ModKnowledge.requiredPickaxeTier(new Identifier("mythicmetals", "tin_ore"), true));
        assertEquals(1, ModKnowledge.requiredPickaxeTier(new Identifier("ae2", "quartz_cluster"), true));
        assertEquals(2, ModKnowledge.requiredPickaxeTier(new Identifier("minecraft", "diamond_ore"), true));
        assertEquals(2, ModKnowledge.requiredPickaxeTier(new Identifier("powah", "uraninite_ore"), true));
        assertEquals(2, ModKnowledge.requiredPickaxeTier(new Identifier("jewelry", "gem_vein"), true));
        assertEquals(3, ModKnowledge.requiredPickaxeTier(new Identifier("minecraft", "obsidian"), true));
        assertEquals(3, ModKnowledge.requiredPickaxeTier(new Identifier("mythicmetals", "adamantite_ore"), true));
    }

    @Test
    void baritoneCommandSanitizerFixesLivePickupGotoAndAntiGriefBugs() {
        Set<String> blocks = Set.of("oak_log", "stone", "water", "lava", "create:zinc_ore",
                "roulettecasino:slot_machine", "ae2:flawless_budding_quartz", "waystones:waystone");
        Set<String> items = Set.of("oak_log", "cobblestone", "apple", "farmersdelight:cabbage");
        Function<String, String> blockRes = s -> blocks.contains(s.toLowerCase()) ? s.toLowerCase() : "";
        Function<String, String> itemRes = s -> items.contains(s.toLowerCase()) ? s.toLowerCase() : "";

        // Regression test for live stuck loop: "#pickup 3" / "#pickup 4" -> "pickup"
        assertEquals("pickup", BaritoneBridge.sanitizeCommandCore("pickup 3", blockRes, itemRes));
        assertEquals("pickup", BaritoneBridge.sanitizeCommandCore("#pickup 4 drops", blockRes, itemRes));
        assertEquals("pickup", BaritoneBridge.sanitizeCommandCore("pickup all", blockRes, itemRes));
        assertEquals("pickup oak_log", BaritoneBridge.sanitizeCommandCore("pickup 4 oak_log", blockRes, itemRes));
        assertEquals("pickup farmersdelight:cabbage", BaritoneBridge.sanitizeCommandCore("pickup farmersdelight:cabbage", blockRes, itemRes));

        // Regression test for comma-separated goto coordinates (must NOT truncate to "goto 20"!)
        assertEquals("goto 20 98 6", BaritoneBridge.sanitizeCommandCore("goto 20, 98, 6", blockRes, itemRes));
        assertEquals("goto -15 70 42", BaritoneBridge.sanitizeCommandCore("goto (-15, 70, 42)", blockRes, itemRes));
        assertEquals("goto 45 -30", BaritoneBridge.sanitizeCommandCore("goto 45, -30", blockRes, itemRes));
        assertEquals("goto 20 98 6", BaritoneBridge.sanitizeCommandCore("goto 20, 98, 6, explore", blockRes, itemRes));
        assertEquals("", BaritoneBridge.sanitizeCommandCore("goto 20", blockRes, itemRes), "Single Y-level goto must be blocked");

        // Mine count reordering, comma chaining, and anti-grief
        assertEquals("mine 4 oak_log", BaritoneBridge.sanitizeCommandCore("mine oak_log 4", blockRes, itemRes));
        assertEquals("mine 4 oak_log", BaritoneBridge.sanitizeCommandCore("mine 4 oak_log, explore", blockRes, itemRes));
        assertEquals("mine 6 create:zinc_ore", BaritoneBridge.sanitizeCommandCore("mine 6 create:zinc_ore", blockRes, itemRes));
        assertEquals("", BaritoneBridge.sanitizeCommandCore("mine water", blockRes, itemRes));
        assertEquals("", BaritoneBridge.sanitizeCommandCore("mine 2 roulettecasino:slot_machine", blockRes, itemRes));
        assertEquals("", BaritoneBridge.sanitizeCommandCore("mine ae2:flawless_budding_quartz", blockRes, itemRes));
        assertEquals("", BaritoneBridge.sanitizeCommandCore("mine waystones:waystone", blockRes, itemRes));
    }

    @Test
    void worldInteractorQueryMatchingHandlesTelemetryTagsAndSpanish() {
        // Regression test for live Qwen3.5-9B output: "inspect Chocobo [chococraft:chocobo]"
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("chococraft", "chocobo"), "Chocobo", "Chocobo [chococraft:chocobo]"));
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("naturalist", "duck"), "Duck", "Duck [naturalist:duck] (6m)"));
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("minecraft", "villager"), "Villager", "con el aldeano"));
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("naturescompass", "naturescompass"), "Nature's Compass",
                "Nature's Compass x1 [naturescompass:naturescompass]"));
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("minecraft", "sweet_berry_bush"), "Sweet Berry Bush", "sweet berry bush"));
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("waystones", "waystone"), "Waystone", "con la waystone"));
        assertTrue(WorldInteractor.matchesIdentifierQuery(
                new Identifier("roulettecasino", "slot_machine"), "Slot Machine", "la tragamonedas"));
        assertFalse(WorldInteractor.matchesIdentifierQuery(
                new Identifier("minecraft", "pig"), "Pig", "waystone"));

        // Coordinate parser
        assertEquals(new BlockPos(28, 98, 10), WorldInteractor.parseBlockCoords("waystones:waystone@(28,98,10)"));
        assertEquals(new BlockPos(15, 98, 9), WorldInteractor.parseBlockCoords("15, 98, 9"));
        assertEquals(new BlockPos(-4, 64, 12), WorldInteractor.parseBlockCoords("-4 64 12"));
        assertNull(WorldInteractor.parseBlockCoords("waystones:waystone"));
    }

    @Test
    void clientChatBroadcastFilterAndTriggerPrefixStripping() {
        // Regression test: self-advancement messages must be ignored
        assertTrue(BaritoneAiClient.isIgnoredSystemBroadcast("ClankyBot has made the advancement [Stone Age]", "ClankyBot"));
        assertTrue(BaritoneAiClient.isIgnoredSystemBroadcast("ClankyBot has made the advancement [Getting an Upgrade]", "ClankyBot"));
        assertTrue(BaritoneAiClient.isIgnoredSystemBroadcast("ClankyBot has completed the challenge [A Furious Cocktail]", "ClankyBot"));
        assertTrue(BaritoneAiClient.isIgnoredSystemBroadcast("Your grave is located at X: 46 / Y: 51 / Z: 32 / minecraft:overworld", "ClankyBot"));
        assertFalse(BaritoneAiClient.isIgnoredSystemBroadcast("<Steve> ClankyBot veni aca", "ClankyBot"));

        // Regression test: tab-completed "ClankyBot" name must strip cleanly without leaving "bot "
        assertEquals("stop", BaritoneAiClient.stripTriggerPrefix("ClankyBot stop", "clanky", "ClankyBot"));
        assertEquals("objetivos", BaritoneAiClient.stripTriggerPrefix("ClankyBot, objetivos!", "clanky", "ClankyBot"));
        assertEquals("veni", BaritoneAiClient.stripTriggerPrefix("clanky veni", "clanky", "ClankyBot"));
        assertEquals("vida off", BaritoneAiClient.stripTriggerPrefix("ClankyBot: vida off", "clanky", "ClankyBot"));
    }

    @Test
    void llmClientParsingAndSystemPromptHierarchy() {
        String fenced = "```json\n{\"subgoal\":\"activar waystone\",\"chat\":\"mira una waystone\",\"baritone\":\"\",\"action\":\"interact waystones:waystone\",\"emote\":\"wave\"}\n```";
        LlmClient.BotDecision d1 = LlmClient.parseDecisionJson(fenced);
        assertEquals("", d1.error);
        assertEquals("activar waystone", d1.subgoal);
        assertEquals("mira una waystone", d1.chat);
        assertEquals("", d1.baritone);
        assertEquals("interact waystones:waystone", d1.action);
        assertEquals("wave", d1.emote);

        LlmClient.BotDecision d2 = LlmClient.parseDecisionJson("{\"subgoal\":\"talar\",\"chat\":\"\",\"baritone\":\"mine 6 oak_log\",\"action\":\"none\",\"emote\":\"none\"}");
        assertEquals("mine 6 oak_log", d2.baritone);
        assertEquals("", d2.action);

        LlmClient.BotDecision d3 = LlmClient.parseDecisionJson("{\"subgoal\":\"explorar\",\"chat\":\"\",\"baritone\":\"explore\",\"emote\":\"none\"}");
        assertEquals("explore", d3.baritone);
        assertEquals("", d3.action);

        LlmClient.BotDecision dEmpty = LlmClient.parseDecisionJson("   ");
        assertFalse(dEmpty.error.isEmpty());

        LlmClient.BotDecision dPlain = LlmClient.parseDecisionJson("hola que tal");
        assertEquals("hola que tal", dPlain.chat);
        assertEquals("", dPlain.baritone);
        assertEquals("", dPlain.action);

        AiConfig cfg = new AiConfig();
        String prompt = LlmClient.buildSystemPrompt(cfg);
        assertTrue(prompt.contains("OBJETIVO GENERAL (MAIN GOAL):"));
        assertTrue(prompt.contains("OBJETIVO A CORTO PLAZO:"));
        assertTrue(prompt.contains("OBJETIVO A MEDIANO PLAZO:"));
        assertTrue(prompt.contains("pickup (SIN numeros"));
        assertTrue(prompt.contains("SIN comas"));
        assertTrue(prompt.contains("interact <x> <y> <z>"));
        assertTrue(prompt.contains("inspect <entidad>"));
        assertTrue(prompt.contains("use_item <item>"));
        assertTrue(prompt.contains("hunt <animal>"));
        assertTrue(prompt.contains("PROHIBIDO decir 'vuelvo a casa'"));
    }

    @Test
    void houseBuilderShellGeometryMatchesTotalSolidBlocks() {
        int count = 0;
        for (int y = 0; y < HouseBuilder.HEIGHT; y++) {
            for (int x = 0; x < HouseBuilder.WIDTH; x++) {
                for (int z = 0; z < HouseBuilder.LENGTH; z++) {
                    if (HouseBuilder.isHouseShellCell(x, y, z)) {
                        count++;
                    }
                }
            }
        }
        assertEquals(HouseBuilder.TOTAL_SOLID_BLOCKS, count);
        assertFalse(HouseBuilder.isHouseShellCell(2, 0, 0), "Door bottom must be open");
        assertFalse(HouseBuilder.isHouseShellCell(2, 1, 0), "Door top must be open");
        assertFalse(HouseBuilder.isHouseShellCell(2, 1, 2), "Interior must be hollow");
        assertTrue(HouseBuilder.isHouseShellCell(2, 3, 2), "Roof center must be solid");
    }
}
