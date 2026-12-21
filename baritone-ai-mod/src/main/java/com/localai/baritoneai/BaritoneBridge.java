package com.localai.baritoneai;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3i;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public class BaritoneBridge {
    private static final Set<String> ALLOWED_COMMANDS = Set.of(
            "mine", "follow", "goto", "farm", "explore", "tunnel", "surface",
            "stop", "cancel", "invert", "come", "axis", "find", "path", "goal",
            "wp", "build", "sel", "pickup"
    );
    private static final Pattern FORBIDDEN_CHARS = Pattern.compile("[;\\n\\r`$|&]");

    private boolean checked = false;
    private boolean available = false;
    private Method getPrimaryBaritone;
    private Method getCommandManager;
    private Method executeCommand;
    private Method getPathingBehavior;
    private Method isPathing;
    private Method cancelEverything;
    private Method getBuilderProcess;
    private Method builderIsActive;
    private Method builderBuild;
    private Class<?> schematicClass;
    private Method getCustomGoalProcess;
    private Method setGoalAndPath;
    private Constructor<?> goalNearCtor;
    private Method getFollowProcess;
    private Method followEntitiesMethod;

    private void ensureInit() {
        if (checked) return;
        checked = true;
        try {
            Class<?> apiClass = Class.forName("baritone.api.BaritoneAPI");
            Method getProvider = apiClass.getMethod("getProvider");
            Object provider = getProvider.invoke(null);
            if (provider == null) return;

            Class<?> providerClass = Class.forName("baritone.api.IBaritoneProvider");
            getPrimaryBaritone = providerClass.getMethod("getPrimaryBaritone");

            Class<?> baritoneClass = Class.forName("baritone.api.IBaritone");
            getCommandManager = baritoneClass.getMethod("getCommandManager");
            getPathingBehavior = baritoneClass.getMethod("getPathingBehavior");

            Class<?> cmdMgrClass = Class.forName("baritone.api.command.manager.ICommandManager");
            executeCommand = cmdMgrClass.getMethod("execute", String.class);

            Class<?> pathingClass = Class.forName("baritone.api.behavior.IPathingBehavior");
            isPathing = pathingClass.getMethod("isPathing");
            cancelEverything = pathingClass.getMethod("cancelEverything");

            try {
                getBuilderProcess = baritoneClass.getMethod("getBuilderProcess");
                schematicClass = Class.forName("baritone.api.schematic.ISchematic");
                Class<?> builderClass = Class.forName("baritone.api.process.IBuilderProcess");
                builderIsActive = builderClass.getMethod("isActive");
                builderBuild = builderClass.getMethod("build", String.class, schematicClass, Vec3i.class);
            } catch (Throwable t) {
                ClankyLog.warn("BARITONE", "BuilderProcess no disponible (no se puede construir la casa)", t);
            }

            try {
                getCustomGoalProcess = baritoneClass.getMethod("getCustomGoalProcess");
                Class<?> goalClass = Class.forName("baritone.api.pathing.goals.Goal");
                Class<?> customGoalClass = Class.forName("baritone.api.process.ICustomGoalProcess");
                setGoalAndPath = customGoalClass.getMethod("setGoalAndPath", goalClass);
                Class<?> goalNearClass = Class.forName("baritone.api.pathing.goals.GoalNear");
                goalNearCtor = goalNearClass.getConstructor(BlockPos.class, int.class);
            } catch (Throwable t) {
                ClankyLog.warn("BARITONE", "GoalNear no disponible (se usa goto)", t);
            }

            try {
                getFollowProcess = baritoneClass.getMethod("getFollowProcess");
                Class<?> followClass = Class.forName("baritone.api.process.IFollowProcess");
                followEntitiesMethod = followClass.getMethod("follow", Predicate.class);
            } catch (Throwable t) {
                ClankyLog.warn("BARITONE", "FollowProcess no disponible (no puede seguir entidades)", t);
            }

            available = true;
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] Baritone no disponible: " + t.getMessage());
            available = false;
        }
    }

    public boolean isAvailable() {
        ensureInit();
        return available;
    }

    private Object getPrimary() throws Exception {
        ensureInit();
        if (!available) return null;
        Class<?> apiClass = Class.forName("baritone.api.BaritoneAPI");
        Object provider = apiClass.getMethod("getProvider").invoke(null);
        if (provider == null) return null;
        return getPrimaryBaritone.invoke(provider);
    }

    public boolean isPathing() {
        try {
            Object baritone = getPrimary();
            if (baritone == null) return false;
            Object behavior = getPathingBehavior.invoke(baritone);
            if (behavior == null) return false;
            return Boolean.TRUE.equals(isPathing.invoke(behavior));
        } catch (Throwable t) {
            ClankyLog.warnRateLimited("baritone-isPathing", 60000L, "BARITONE", "isPathing fallo", t);
            return false;
        }
    }

    public boolean cancel() {
        try {
            Object baritone = getPrimary();
            if (baritone == null) return false;
            Object behavior = getPathingBehavior.invoke(baritone);
            boolean ok = false;
            if (behavior != null) {
                ok = Boolean.TRUE.equals(cancelEverything.invoke(behavior));
            }
            Object cmdMgr = getCommandManager.invoke(baritone);
            if (cmdMgr != null) {
                executeCommand.invoke(cmdMgr, "stop");
            }
            ClankyLog.info("BARITONE", "cancel (desde " + ClankyLog.caller() + ")");
            return ok;
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] Error cancelando Baritone: " + t.getMessage());
            return false;
        }
    }

    public boolean gotoNear(BlockPos pos, int range) {
        if (pos == null) return false;
        int safeRange = Math.max(1, Math.min(range, 6));
        try {
            Object baritone = getPrimary();
            if (baritone != null && getCustomGoalProcess != null && setGoalAndPath != null && goalNearCtor != null) {
                Object customProc = getCustomGoalProcess.invoke(baritone);
                if (customProc != null) {
                    Object goalNear = goalNearCtor.newInstance(pos, safeRange);
                    setGoalAndPath.invoke(customProc, goalNear);
                    ClankyLog.info("BARITONE", "gotoNear " + pos.toShortString() + " r=" + safeRange
                            + " (desde " + ClankyLog.caller() + ")");
                    return true;
                }
            }
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] Error iniciando GoalNear: " + t.getMessage());
        }
        return executeSafe("goto " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
    }

    private String lastModes = "";

    /** Que puede hacer Baritone con esta habilidad. Solo manda los comandos si algo cambio. */
    public void setModes(boolean breakBlocks, boolean placeBlocks, boolean sprint) {
        String modes = breakBlocks + "/" + placeBlocks + "/" + sprint;
        if (modes.equals(lastModes)) return;
        try {
            Object baritone = getPrimary();
            if (baritone == null) return;
            Object cmdMgr = getCommandManager.invoke(baritone);
            if (cmdMgr == null) return;
            executeCommand.invoke(cmdMgr, "set allowBreak " + breakBlocks);
            executeCommand.invoke(cmdMgr, "set allowPlace " + placeBlocks);
            executeCommand.invoke(cmdMgr, "set allowSprint " + sprint);
            lastModes = modes;
            ClankyLog.info("BARITONE", "modo romper/poner/correr = " + modes);
        } catch (Throwable t) {
            ClankyLog.warnRateLimited("baritone-modes", 60000L, "BARITONE", "No pude cambiar el modo", t);
        }
    }

    public boolean gotoXZ(int x, int z) {
        return executeSafe("goto " + x + " " + z);
    }

    /** Parado exactamente en ese bloque (los pies). */
    public boolean gotoExact(BlockPos pos) {
        return executeSafe("goto " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
    }

    public boolean followEntityId(int entityId) {
        if (entityId < 0) return false;
        try {
            Object baritone = getPrimary();
            if (baritone != null && getFollowProcess != null && followEntitiesMethod != null) {
                Object followProc = getFollowProcess.invoke(baritone);
                if (followProc != null) {
                    Predicate<Entity> pred = e -> e != null && e.getId() == entityId;
                    followEntitiesMethod.invoke(followProc, pred);
                    ClankyLog.info("BARITONE", "follow entidad #" + entityId + " (desde " + ClankyLog.caller() + ")");
                    return true;
                }
            }
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] Error iniciando followEntityId: " + t.getMessage());
        }
        return false;
    }

    public String sanitizeCommand(String rawCmd) {
        return sanitizeCommandCore(rawCmd, this::resolveBlockId, this::resolveItemId);
    }

    public static String sanitizeCommandCore(String rawCmd,
                                             Function<String, String> blockResolver,
                                             Function<String, String> itemResolver) {
        if (rawCmd == null) return "";
        String cmd = rawCmd.trim();
        while (cmd.startsWith("#") || cmd.startsWith("/")) {
            cmd = cmd.substring(1).trim();
        }
        if (cmd.isEmpty() || cmd.equalsIgnoreCase("none") || cmd.equalsIgnoreCase("null")) {
            return "";
        }
        if (FORBIDDEN_CHARS.matcher(cmd).find()) {
            return "";
        }

        // Normalizar coordenadas con comas/parentesis en goto (ej: "goto 20, 98, 6" o "goto (20, 98, 6)")
        String lowerPre = cmd.toLowerCase(Locale.ROOT);
        if (lowerPre.startsWith("goto ") || lowerPre.startsWith("goal ")) {
            String verb = cmd.substring(0, 4).toLowerCase(Locale.ROOT);
            String rest = cmd.substring(4).trim();
            // Cortar si hay otro comando encadenado despues de coma seguida de letras
            rest = rest.replaceAll(",\\s*[a-zA-Z_].*$", "").trim();
            String cleanedCoords = rest.replaceAll("[(),@]", " ").trim().replaceAll("\\s+", " ");
            String[] coords = cleanedCoords.isEmpty() ? new String[0] : cleanedCoords.split("\\s+");
            if (coords.length == 3 && isSignedInt(coords[0]) && isSignedInt(coords[1]) && isSignedInt(coords[2])) {
                return verb + " " + coords[0] + " " + coords[1] + " " + coords[2];
            }
            if (coords.length == 2 && isSignedInt(coords[0]) && isSignedInt(coords[1])) {
                return verb + " " + coords[0] + " " + coords[1];
            }
            if (coords.length == 1 && !isSignedInt(coords[0])) {
                String resolved = blockResolver.apply(coords[0]);
                if (!resolved.isEmpty() && !ModKnowledge.isProtectedMineTarget(resolved)) {
                    return verb + " " + resolved;
                }
            }
            // Evitar "goto 20" (GoalYLevel accidental) o argumentos invalidos
            return "";
        }

        int comma = cmd.indexOf(',');
        if (comma >= 0) {
            cmd = cmd.substring(0, comma).trim();
        }
        String[] parts = cmd.split("\\s+");
        if (parts.length == 0) return "";
        String first = parts[0].toLowerCase(Locale.ROOT);
        if (!ALLOWED_COMMANDS.contains(first)) {
            return "";
        }
        if (first.equals("pickup")) {
            if (parts.length == 1) {
                return "pickup";
            }
            List<String> validItems = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                String tok = parts[i].trim().toLowerCase(Locale.ROOT);
                if (tok.isEmpty() || tok.matches("\\d+")
                        || tok.equals("all") || tok.equals("drops") || tok.equals("drop")
                        || tok.equals("items") || tok.equals("item") || tok.equals("todo")) {
                    continue;
                }
                String resolvedItem = itemResolver.apply(tok);
                if (!resolvedItem.isEmpty()) {
                    validItems.add(resolvedItem);
                }
            }
            return validItems.isEmpty() ? "pickup" : ("pickup " + String.join(" ", validItems));
        }
        if (first.equals("mine")) {
            String count = null;
            String blockRaw = null;
            if (parts.length >= 3 && parts[1].matches("\\d+")) {
                count = parts[1];
                blockRaw = parts[2];
            } else if (parts.length >= 3 && parts[2].matches("\\d+") && !parts[1].matches("\\d+")) {
                count = parts[2];
                blockRaw = parts[1];
            } else if (parts.length >= 2 && !parts[1].matches("\\d+")) {
                blockRaw = parts[1];
            }
            if (blockRaw == null) {
                return "";
            }
            String resolved = blockResolver.apply(blockRaw);
            if (resolved.isEmpty()) {
                ClankyLog.out("[BaritoneAI] Bloque desconocido para #mine: " + blockRaw);
                return "";
            }
            if (resolved.equals("water") || resolved.equals("lava")
                    || ModKnowledge.isProtectedMineTarget(resolved) || ModKnowledge.isProtectedMineTarget(blockRaw)) {
                ClankyLog.out("[BaritoneAI] Anti-grief bloqueo comando: #mine " + resolved);
                DecisionLogger.log("ANTI-GRIEF", "Bloqueado #mine " + resolved);
                return "";
            }
            cmd = (count != null) ? ("mine " + count + " " + resolved) : ("mine " + resolved);
        }
        return cmd;
    }

    private static boolean isSignedInt(String s) {
        return s != null && s.matches("-?\\d+");
    }

    private String resolveBlockId(String rawBlock) {
        if (rawBlock == null || rawBlock.isBlank()) return "";
        String clean = rawBlock.trim().toLowerCase(Locale.ROOT);
        Identifier direct = Identifier.tryParse(clean);
        if (direct != null && Registries.BLOCK.containsId(direct)) {
            return direct.getNamespace().equals("minecraft") ? direct.getPath() : direct.toString();
        }
        if (!clean.contains(":")) {
            for (Identifier id : Registries.BLOCK.getIds()) {
                if (id.getPath().equals(clean)) {
                    return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
                }
            }
        }
        return "";
    }

    private String resolveItemId(String rawItem) {
        if (rawItem == null || rawItem.isBlank()) return "";
        String clean = rawItem.trim().toLowerCase(Locale.ROOT);
        Identifier direct = Identifier.tryParse(clean);
        if (direct != null && Registries.ITEM.containsId(direct)) {
            return direct.getNamespace().equals("minecraft") ? direct.getPath() : direct.toString();
        }
        if (!clean.contains(":")) {
            for (Identifier id : Registries.ITEM.getIds()) {
                if (id.getPath().equals(clean)) {
                    return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
                }
            }
        }
        return "";
    }

    public void applySafeDefaults() {
        patchBaritoneDrops();
        applyProtectedBlocksToBaritone();
        try {
            Object baritone = getPrimary();
            if (baritone == null) return;
            Object cmdMgr = getCommandManager.invoke(baritone);
            if (cmdMgr == null) return;
            executeCommand.invoke(cmdMgr, "set autoTool true");
            executeCommand.invoke(cmdMgr, "set useSwordToMine false");
            executeCommand.invoke(cmdMgr, "set allowInventory true");
            executeCommand.invoke(cmdMgr, "set allowPlace true");
            executeCommand.invoke(cmdMgr, "set buildInLayers true");
            executeCommand.invoke(cmdMgr, "set layerOrder false");
            executeCommand.invoke(cmdMgr, "set skipFailedLayers false");
            executeCommand.invoke(cmdMgr, "set buildIgnoreExisting false");
            executeCommand.invoke(cmdMgr, "set avoidance true");
            executeCommand.invoke(cmdMgr, "set allowSprint true");
            executeCommand.invoke(cmdMgr, "set allowParkour false");
            executeCommand.invoke(cmdMgr, "set freeLook false");
            executeCommand.invoke(cmdMgr, "set remainWithExistingLookDirection false");
            executeCommand.invoke(cmdMgr, "set smoothLook true");
            executeCommand.invoke(cmdMgr, "set smoothLookTicks 6");
            executeCommand.invoke(cmdMgr, "set randomLooking 0");
            executeCommand.invoke(cmdMgr, "set randomLooking113 0");
        } catch (Throwable ignored) {
        }
    }

    private void applyProtectedBlocksToBaritone() {
        // Protecciones de rotura desactivadas a pedido del usuario (supervivencia libre).
        ClankyLog.out("[BaritoneAI] Protecciones anti-grief de Baritone desactivadas (modo supervivencia libre).");
    }

    @SuppressWarnings("unchecked")
    private void patchBaritoneDrops() {
        try {
            Class<?> bomClass = Class.forName("baritone.api.utils.BlockOptionalMeta");
            Field dropsField = bomClass.getDeclaredField("drops");
            dropsField.setAccessible(true);
            Map<Block, List<Item>> map = (Map<Block, List<Item>>) dropsField.get(null);
            if (map == null) {
                map = new HashMap<>();
                dropsField.set(null, map);
            }
            try {
                map.put(Blocks.COAL_ORE, List.of(Items.COAL));
            } catch (UnsupportedOperationException uoe) {
                map = new HashMap<>(map);
                dropsField.set(null, map);
                map.put(Blocks.COAL_ORE, List.of(Items.COAL));
            }
            map.put(Blocks.DEEPSLATE_COAL_ORE, List.of(Items.COAL));
            map.put(Blocks.IRON_ORE, List.of(Items.RAW_IRON));
            map.put(Blocks.DEEPSLATE_IRON_ORE, List.of(Items.RAW_IRON));
            map.put(Blocks.COPPER_ORE, List.of(Items.RAW_COPPER));
            map.put(Blocks.DEEPSLATE_COPPER_ORE, List.of(Items.RAW_COPPER));
            map.put(Blocks.GOLD_ORE, List.of(Items.RAW_GOLD));
            map.put(Blocks.DEEPSLATE_GOLD_ORE, List.of(Items.RAW_GOLD));
            map.put(Blocks.DIAMOND_ORE, List.of(Items.DIAMOND));
            map.put(Blocks.DEEPSLATE_DIAMOND_ORE, List.of(Items.DIAMOND));
            map.put(Blocks.REDSTONE_ORE, List.of(Items.REDSTONE));
            map.put(Blocks.DEEPSLATE_REDSTONE_ORE, List.of(Items.REDSTONE));
            map.put(Blocks.LAPIS_ORE, List.of(Items.LAPIS_LAZULI));
            map.put(Blocks.DEEPSLATE_LAPIS_ORE, List.of(Items.LAPIS_LAZULI));
            map.put(Blocks.EMERALD_ORE, List.of(Items.EMERALD));
            map.put(Blocks.DEEPSLATE_EMERALD_ORE, List.of(Items.EMERALD));
            map.put(Blocks.STONE, List.of(Items.COBBLESTONE));
            map.put(Blocks.GRASS_BLOCK, List.of(Items.DIRT));
            for (Block b : Registries.BLOCK) {
                Item it = b.asItem();
                map.putIfAbsent(b, it != Items.AIR ? List.of(it) : List.of());
            }
            ClankyLog.out("[BaritoneAI] Cache de drops de Baritone precargada (" + map.size() + " bloques) para evitar conflicto con mods.");
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] No se pudo precargar drops de Baritone: " + t.getMessage());
        }
    }

    public boolean executeSafe(String rawCmd) {
        String cmd = sanitizeCommand(rawCmd);
        if (cmd.isEmpty()) {
            ClankyLog.info("BARITONE", "comando descartado al sanear: '" + rawCmd + "' (desde " + ClankyLog.caller() + ")");
            return false;
        }
        try {
            Object baritone = getPrimary();
            if (baritone == null) return false;
            if (cmd.equalsIgnoreCase("stop") || cmd.equalsIgnoreCase("cancel")) {
                cancel();
                return true;
            }
            Object cmdMgr = getCommandManager.invoke(baritone);
            if (cmdMgr == null) return false;
            Object res = executeCommand.invoke(cmdMgr, cmd);
            boolean ok = Boolean.TRUE.equals(res);
            ClankyLog.info("BARITONE", "#" + cmd + " -> " + (ok ? "ok" : "rechazado")
                    + (cmd.equals(rawCmd == null ? "" : rawCmd.trim()) ? "" : " (pedido: '" + rawCmd + "')")
                    + " (desde " + ClankyLog.caller() + ")");
            return ok;
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] Error ejecutando '" + cmd + "': " + t.getMessage());
            return false;
        }
    }

    public boolean isBuilding() {
        try {
            Object baritone = getPrimary();
            if (baritone == null || getBuilderProcess == null || builderIsActive == null) return false;
            Object builder = getBuilderProcess.invoke(baritone);
            if (builder == null) return false;
            return Boolean.TRUE.equals(builderIsActive.invoke(builder));
        } catch (Throwable t) {
            ClankyLog.warnRateLimited("baritone-isBuilding", 60000L, "BARITONE", "isBuilding fallo", t);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public boolean startHouseBuild(BlockPos origin, BlockState fallbackWall, BlockState fallbackBase) {
        if (origin == null) return false;
        try {
            Object baritone = getPrimary();
            if (baritone == null || getBuilderProcess == null || builderBuild == null || schematicClass == null) {
                return false;
            }
            Object builder = getBuilderProcess.invoke(baritone);
            if (builder == null) return false;

            BlockState safeWall = (fallbackWall != null) ? fallbackWall : Blocks.OAK_PLANKS.getDefaultState();
            BlockState safeBase = (fallbackBase != null) ? fallbackBase : Blocks.COBBLESTONE.getDefaultState();

            Object schematicProxy = Proxy.newProxyInstance(
                    schematicClass.getClassLoader(),
                    new Class<?>[]{schematicClass},
                    (proxy, method, args) -> {
                        String mName = method.getName();
                        switch (mName) {
                            case "widthX":
                                return HouseBuilder.WIDTH;
                            case "heightY":
                                return HouseBuilder.HEIGHT;
                            case "lengthZ":
                                return HouseBuilder.LENGTH;
                            case "inSchematic": {
                                int x = (Integer) args[0];
                                int y = (Integer) args[1];
                                int z = (Integer) args[2];
                                return x >= 0 && x < HouseBuilder.WIDTH
                                        && y >= 0 && y < HouseBuilder.HEIGHT
                                        && z >= 0 && z < HouseBuilder.LENGTH;
                            }
                            case "size": {
                                Direction.Axis axis = (Direction.Axis) args[0];
                                if (axis == Direction.Axis.X) return HouseBuilder.WIDTH;
                                if (axis == Direction.Axis.Y) return HouseBuilder.HEIGHT;
                                return HouseBuilder.LENGTH;
                            }
                            case "desiredState": {
                                int x = (Integer) args[0];
                                int y = (Integer) args[1];
                                int z = (Integer) args[2];
                                BlockState current = (BlockState) args[3];
                                List<BlockState> approxPlaceable = (List<BlockState>) args[4];
                                return computeHouseDesiredState(x, y, z, current, approxPlaceable, safeWall, safeBase);
                            }
                            case "reset":
                                return null;
                            case "equals":
                                return args != null && args.length > 0 && proxy == args[0];
                            case "hashCode":
                                return System.identityHashCode(proxy);
                            case "toString":
                                return "ClankyHouseSchematic";
                            default:
                                return null;
                        }
                    }
            );

            builderBuild.invoke(builder, "clanky_house", schematicProxy, origin);
            ClankyLog.out("[BaritoneAI] BuilderProcess iniciado para clanky_house en " + origin.toShortString());
            return true;
        } catch (Throwable t) {
            ClankyLog.err("[BaritoneAI] Error iniciando BuilderProcess para casa: " + t.getMessage());
            return false;
        }
    }

    private BlockState computeHouseDesiredState(int x, int y, int z, BlockState current,
                                                List<BlockState> approxPlaceable,
                                                BlockState fallbackWall, BlockState fallbackBase) {
        // Puerta frontal abierta (1x2)
        if (x == 2 && z == 0 && (y == 0 || y == 1)) {
            return Blocks.AIR.getDefaultState();
        }
        // Interior hueco (preservando muebles/antorchas/camas utiles)
        if (x >= 1 && x <= 3 && z >= 1 && z <= 3 && y >= 0 && y <= 2) {
            if (current == null || current.isAir()) {
                return Blocks.AIR.getDefaultState();
            }
            if (isPreserveInteriorBlock(current)) {
                return current;
            }
            return Blocks.AIR.getDefaultState();
        }
        // Paredes y techo solidos
        if (current != null && HouseBuilder.isValidHouseBlock(current)) {
            return current;
        }
        if (approxPlaceable != null && !approxPlaceable.isEmpty()) {
            boolean preferStone = (y == 0);
            BlockState picked = pickHouseMaterial(approxPlaceable, preferStone);
            if (picked != null) return picked;
            picked = pickHouseMaterial(approxPlaceable, !preferStone);
            if (picked != null) return picked;
        }
        return (y == 0) ? fallbackBase : fallbackWall;
    }

    private BlockState pickHouseMaterial(List<BlockState> list, boolean preferStone) {
        for (BlockState st : list) {
            if (st == null) continue;
            String p = Registries.BLOCK.getId(st.getBlock()).getPath();
            if (preferStone) {
                if (p.equals("cobblestone") || p.equals("cobbled_deepslate") || p.equals("stone_bricks")) {
                    return st;
                }
            } else {
                if (p.endsWith("_planks")) {
                    return st;
                }
            }
        }
        return null;
    }

    private boolean isPreserveInteriorBlock(BlockState current) {
        String p = Registries.BLOCK.getId(current.getBlock()).getPath();
        return p.equals("crafting_table") || p.equals("furnace") || p.equals("chest")
                || p.equals("barrel") || p.equals("torch") || p.equals("wall_torch")
                || p.equals("lantern") || p.equals("soul_lantern") || p.endsWith("_bed");
    }
}
