package cn.saodg.infrastructure.content;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.reward.RewardProfile;
import cn.saodg.domain.reward.MaterialBinding;
import cn.saodg.domain.encounter.EncounterDefinition;
import cn.saodg.domain.encounter.BossDefinition;
import cn.saodg.domain.encounter.EnemyBehavior;
import cn.saodg.domain.progression.AdmissionRequirements;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import com.google.gson.*;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class ContentCatalog extends SimplePreparableReloadListener<DungeonContent.Snapshot> {
    private volatile DungeonContent.Snapshot snapshot = new DungeonContent.Snapshot("unloaded", Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    private volatile String lastError = "unloaded";

    public DungeonContent.Snapshot snapshot() { return snapshot; }
    public String lastError() { return lastError; }

    @Override
    protected DungeonContent.Snapshot prepare(ResourceManager resources, ProfilerFiller profiler) {
        try {
            Map<String, DungeonContent.Definition> dungeons = new TreeMap<>();
            Map<String, DungeonContent.Room> rooms = new TreeMap<>();
            Map<String, RewardProfile> rewards = new TreeMap<>();
            Map<String, EncounterDefinition> encounters = new TreeMap<>(); Map<String, BossDefinition> bosses = new TreeMap<>();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            var files = new TreeMap<>(resources.listResources("dungeons", id -> id.getNamespace().equals("saodg") && id.getPath().endsWith(".json")));
            if (files.isEmpty()) { throw new IllegalArgumentException("no saodg dungeon definitions"); }
            for (ResourceLocation file : files.keySet()) {
                JsonObject json = readJson(resources, file);
                dungeonSchema(json);
                String id = file.getNamespace() + ":" + file.getPath().substring(9, file.getPath().length() - 5);
                List<String> pool = new ArrayList<>();
                json.getAsJsonObject("layout").getAsJsonArray("room_pool").forEach(v -> pool.add(v.getAsString()));
                if (pool.isEmpty() || pool.size() > 256 || new HashSet<>(pool).size() != pool.size()) { throw new IllegalArgumentException("invalid room pool"); }
                Map<String, List<Layout.Kind>> sequences = new TreeMap<>();
                Map<String, Long> targets = new TreeMap<>(), limits = new TreeMap<>();
                Map<String, DungeonContent.Access> access = new TreeMap<>();
                for (var difficulty : json.getAsJsonObject("difficulties").entrySet()) {
                    if (!Set.of("trial", "standard", "elite", "extreme").contains(difficulty.getKey())) { throw new IllegalArgumentException("unsupported difficulty: " + difficulty.getKey()); }
                    JsonObject settings = difficulty.getValue().getAsJsonObject();
                    List<Layout.Kind> sequence = new ArrayList<>();
                    settings.getAsJsonArray("sequence").forEach(v -> sequence.add(Layout.Kind.valueOf(v.getAsString().toUpperCase(Locale.ROOT))));
                    long target = settings.get("target_ticks").getAsLong(), limit = settings.get("limit_ticks").getAsLong();
                    if (target < 20 || limit <= target || limit > 72000 || sequence.size() > 30
                            || sequence.stream().filter(k -> k == Layout.Kind.ENTRANCE).count() != 1
                            || sequence.stream().filter(k -> k == Layout.Kind.OUTPOST).count() != 1
                            || sequence.stream().filter(k -> k == Layout.Kind.BOSS).count() != 1) {
                        throw new IllegalArgumentException("invalid difficulty limits/objectives");
                    }
                    sequences.put(difficulty.getKey(), List.copyOf(sequence));
                    targets.put(difficulty.getKey(), target); limits.put(difficulty.getKey(), limit);
                    access.put(difficulty.getKey(), parseAccess(settings));
                }
                if (sequences.isEmpty() || sequences.size() > 8) { throw new IllegalArgumentException("invalid difficulty count"); }
                String canonical = canonical(json);
                String rewardId = new ResourceLocation(json.get("reward_profile").getAsString()).toString();
                String materialRewardId = "";
                if (json.has("development_material_reward_profile")) {
                    if (!json.get("development_material_reward_profile").isJsonPrimitive() || !json.get("development_material_reward_profile").getAsJsonPrimitive().isString()) { throw new IllegalArgumentException("material reward reference must be a resource ID"); }
                    materialRewardId = new ResourceLocation(json.get("development_material_reward_profile").getAsString()).toString();
                }
                loadRewards(resources, rewardId, rewards, digest);
                if (!materialRewardId.isEmpty()) { loadRewards(resources, materialRewardId, rewards, digest); }
                var party = json.getAsJsonObject("party");
                dungeons.put(id, new DungeonContent.Definition(id, json.get("content_version").getAsString(), pool, sequences, targets, limits,
                        rewardId, materialRewardId, access, integer(party, "min", 1), integer(party, "max", 4), translation(json, "display_name", "saodg.guide.unknown"), canonical));
                digest.update((id + canonical).getBytes(StandardCharsets.UTF_8));
                int cellSize = integer(json.getAsJsonObject("layout"), "cell_size", 48);
                for (String roomId : pool) {
                    if (rooms.containsKey(roomId)) {
                        if (rooms.get(roomId).shape().cellSize() != cellSize) { throw new IllegalArgumentException(id + ": mixed cell sizes " + roomId); }
                        continue;
                    }
                    ResourceLocation rid = new ResourceLocation(roomId);
                    JsonObject roomJson = readJson(resources, new ResourceLocation(rid.getNamespace(), "rooms/" + rid.getPath() + ".json"));
                    DungeonContent.Room room = parseRoom(roomId, roomJson, resources, digest);
                    if (room.shape().cellSize() != cellSize) { throw new IllegalArgumentException(id + ": incompatible cell size " + roomId); }
                    rooms.put(roomId, room);
                    digest.update((roomId + room.json()).getBytes(StandardCharsets.UTF_8));
                    if (!room.encounter().isEmpty() && !encounters.containsKey(room.encounter())) {
                        var reference = new ResourceLocation(room.encounter());
                        JsonObject encounter = readJson(resources, new ResourceLocation(reference.getNamespace(), "encounters/" + reference.getPath() + ".json"));
                        encounterSchema(encounter); encounters.put(room.encounter(), parseEncounter(encounter)); digest.update(canonical(encounter).getBytes(StandardCharsets.UTF_8));
                    }
                    if (!room.boss().isEmpty() && !bosses.containsKey(room.boss())) {
                        var reference = new ResourceLocation(room.boss());
                        var location = new ResourceLocation(reference.getNamespace(), "dungeon_bosses/" + reference.getPath() + ".json");
                        if (resources.getResource(location).isEmpty()) {
                            // Keep external legacy datapacks readable, but never ship SAODG definitions in
                            // Apotheosis's generic bosses directory. New packs must use dungeon_bosses.
                            location = new ResourceLocation(reference.getNamespace(), "bosses/" + reference.getPath() + ".json");
                            Saodg.LOGGER.warn("SAODG legacy boss resource {}; move this datapack definition to dungeon_bosses to avoid other mods' registries", location);
                        }
                        JsonObject boss = readJson(resources, location);
                        bosses.put(room.boss(), parseBoss(boss)); digest.update(canonical(boss).getBytes(StandardCharsets.UTF_8));
                    }
                    if (!room.encounter().isEmpty() && room.kind() != Layout.Kind.ELITE && room.kind() != Layout.Kind.OUTPOST && encounters.get(room.encounter()).waves().size() != 1) {
                        throw new IllegalArgumentException("only elite and blood rooms may define multiple enemy rounds: " + roomId);
                    }
                }
                // Validate existence, connectivity, key ordering and solo content before swapping.
                for (List<Layout.Kind> sequence : sequences.values()) {
                    new LayoutGenerator().generate(0, "validation", sequence, pool.stream().map(rooms::get).map(DungeonContent.Room::template).toList());
                }
            }
            Map<AdmissionRequirements.Route, AdmissionRequirements> rules = new HashMap<>();
            dungeons.values().forEach(dungeon -> dungeon.access().forEach((difficulty, value) -> rules.put(
                    new AdmissionRequirements.Route(dungeon.id(), difficulty), value.requirements())));
            AdmissionRequirements.validateGraph(rules);
            return new DungeonContent.Snapshot(HexFormat.of().formatHex(digest.digest()), rooms, dungeons, rewards, encounters, bosses);
        } catch (Exception error) {
            lastError = error.getMessage();
            Saodg.LOGGER.error("SAODG content reload rejected; previous catalog retained", error);
            return null;
        }
    }

    @Override
    protected void apply(DungeonContent.Snapshot prepared, ResourceManager resources, ProfilerFiller profiler) {
        if (prepared != null) {
            snapshot = prepared;
            lastError = "";
            Saodg.LOGGER.info("SAODG content: {} rooms, {} dungeons, sha256={}", prepared.rooms().size(), prepared.dungeons().size(), prepared.hash());
        }
    }

    private DungeonContent.Room parseRoom(String id, JsonObject json, ResourceManager resources, MessageDigest digest) throws Exception {
        int roomSchema = integer(json, "schema_version", -1);
        String puzzle = json.has("puzzle") ? json.get("puzzle").getAsString() : "none";
        int priority = integer(json, "selection_priority", 0);
        if (priority < 0 || priority > 100) { throw new IllegalArgumentException(id + ": invalid selection_priority"); }
        if (roomSchema < 1 || roomSchema > 5 || roomSchema == 1 && json.has("puzzle_scene") || roomSchema < 3 && json.has("secret_scenes") || roomSchema < 4 && json.has("door_y")) { throw new IllegalArgumentException(id + ": unsupported room scene schema"); }
        List<Point> secrets = points(json.getAsJsonArray("secrets"));
        if (secrets.size() > 32 || new HashSet<>(secrets).size() != secrets.size()) { throw new IllegalArgumentException(id + ": invalid/duplicate secret markers"); }
        List<DungeonContent.SecretScene> secretScenes = new ArrayList<>();
        if (roomSchema >= 3) {
            var configured = json.getAsJsonArray("secret_scenes");
            if (configured == null || configured.size() != secrets.size()) { throw new IllegalArgumentException(id + ": every secret requires its own scene"); }
            Set<Integer> indexes = new HashSet<>();
            for (var element : configured) {
                var settings = element.getAsJsonObject(); requireKeys(settings, Set.of("index", "kind", "clue", "text"));
                int index = integer(settings, "index", -1);
                if (index < 0 || index >= secrets.size() || !indexes.add(index)) { throw new IllegalArgumentException(id + ": duplicate/outside secret scene index"); }
                var coordinates = settings.getAsJsonArray("clue");
                if (coordinates == null || coordinates.size() != 3) { throw new IllegalArgumentException(id + ": secret clue requires three integers"); }
                int[] xyz = new int[3];
                for (int coordinate = 0; coordinate < 3; coordinate++) {
                    var value = coordinates.get(coordinate);
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) { throw new IllegalArgumentException(id + ": secret clue requires integers"); }
                    xyz[coordinate] = value.getAsBigDecimal().intValueExact();
                }
                var kind = settings.get("kind");
                if (kind == null || !kind.isJsonPrimitive() || !kind.getAsJsonPrimitive().isString()) { throw new IllegalArgumentException(id + ": secret kind required"); }
                String configuredKind = kind.getAsString().toUpperCase(Locale.ROOT);
                var progressKind = configuredKind.equals("INSCRIPTION")
                        ? cn.saodg.domain.exploration.SecretProgress.Kind.CACHE
                        : cn.saodg.domain.exploration.SecretProgress.Kind.valueOf(configuredKind);
                secretScenes.add(new DungeonContent.SecretScene(index, progressKind,
                        new Point(xyz[0], xyz[1], xyz[2]), translation(settings, "text", "")));
            }
        }
        DungeonContent.PuzzleScene scene = null;
        if (json.has("puzzle_scene")) {
            var settings = json.getAsJsonObject("puzzle_scene"); requireKeys(settings, Set.of("clue", "reset", "emitter", "receiver", "indicators", "terminals"));
            if (settings.has("emitter") != settings.has("receiver")) { throw new IllegalArgumentException(id + ": incomplete light endpoints"); }
            scene = new DungeonContent.PuzzleScene(point(settings.getAsJsonArray("clue")), point(settings.getAsJsonArray("reset")),
                    settings.has("emitter") ? point(settings.getAsJsonArray("emitter")) : null, settings.has("receiver") ? point(settings.getAsJsonArray("receiver")) : null,
                    settings.has("indicators") ? points(settings.getAsJsonArray("indicators")) : List.of(),
                    settings.has("terminals") ? points(settings.getAsJsonArray("terminals")) : List.of());
        }
        Map<Point, String> sceneMarkers = new HashMap<>();
        if (scene != null) {
            sceneMarkers.put(scene.clue(), "minecraft:lapis_block"); sceneMarkers.put(scene.reset(), "minecraft:red_terracotta");
            if (scene.emitter() != null) { sceneMarkers.put(scene.emitter(), "minecraft:diamond_block"); sceneMarkers.put(scene.receiver(), "minecraft:gold_block"); }
            for (Point p : scene.indicators()) {
                if (sceneMarkers.putIfAbsent(p, "minecraft:gray_wool") != null) { throw new IllegalArgumentException(id + ": overlapping puzzle indicator"); }
            }
            for (Point p : scene.terminals()) {
                if (sceneMarkers.putIfAbsent(p, "minecraft:cut_copper") != null) { throw new IllegalArgumentException(id + ": overlapping wiring terminal"); }
            }
            if (sceneMarkers.size() != (scene.emitter() == null ? 2 : 4) + scene.indicators().size() + scene.terminals().size()) { throw new IllegalArgumentException(id + ": overlapping puzzle scene markers"); }
        }
        Map<Point, String> sceneExpected = new HashMap<>(sceneMarkers);
        if (json.has("math_npc")) {
            for (var coordinate : json.getAsJsonArray("math_npc")) {
                if (!coordinate.isJsonPrimitive() || !coordinate.getAsJsonPrimitive().isNumber()) { throw new IllegalArgumentException(id + ": math NPC coordinates must be integers"); }
                coordinate.getAsBigDecimal().intValueExact();
            }
        }
        Point mathNpc = json.has("math_npc") ? point(json.getAsJsonArray("math_npc")) : null;
        if (puzzle.equals("math") != (mathNpc != null)
                || mathNpc != null && (roomSchema != 5 || scene != null)) { throw new IllegalArgumentException(id + ": math requires schema 5 and its own NPC marker"); }
        if (mathNpc != null) {
            for (int y = 0; y < 3; y++) { sceneExpected.put(mathNpc.add(new Point(0, y, 0)), "minecraft:air"); }
        }
        if (Set.of("balance", "flow", "circuit").contains(puzzle) && scene != null) {
            var authoredControls = points(json.getAsJsonArray("puzzle_controls"));
            if (authoredControls.size() != 3) { throw new IllegalArgumentException(id + ": three state puzzle controls required"); }
            for (int i = 0; i < 3; i++) {
                if (sceneExpected.putIfAbsent(authoredControls.get(i), List.of("minecraft:red_wool", "minecraft:green_wool", "minecraft:blue_wool").get(i)) != null) {
                    throw new IllegalArgumentException(id + ": overlapping state puzzle control");
                }
            }
            var headspace = new ArrayList<Point>(authoredControls); headspace.addAll(scene.indicators()); headspace.addAll(scene.terminals());
            for (Point marker : headspace) {
                for (int above = 1; above <= 2; above++) {
                    String previous = sceneExpected.putIfAbsent(marker.add(new Point(0, above, 0)), "minecraft:air");
                    if (previous != null && !previous.equals("minecraft:air")) { throw new IllegalArgumentException(id + ": state puzzle headspace overlaps another marker"); }
                }
            }
        }
        var bossPortal = DungeonContent.Room.portalScene(json);
        if (bossPortal != null) {
            requireKeys(json.getAsJsonObject("boss_portal"), Set.of("facing", "cells"));
            if (roomSchema < 5 || !json.get("type").getAsString().equals("outpost") || bossPortal.cells().isEmpty()
                    || bossPortal.cells().size() > 1024 || new HashSet<>(bossPortal.cells()).size() != bossPortal.cells().size()) {
                throw new IllegalArgumentException(id + ": invalid blood room portal mask");
            }
            var first = bossPortal.cells().get(0); var reached = new HashSet<Point>(); var queue = new ArrayDeque<Point>();
            queue.add(first); reached.add(first); var cells = new HashSet<>(bossPortal.cells());
            while (!queue.isEmpty()) {
                var at = queue.remove();
                for (var shift : List.of(new Point(1, 0, 0), new Point(-1, 0, 0), new Point(0, 1, 0), new Point(0, -1, 0), new Point(0, 0, 1), new Point(0, 0, -1))) {
                    var next = at.add(shift); if (cells.contains(next) && reached.add(next)) { queue.add(next); }
                }
            }
            if (reached.size() != cells.size()) { throw new IllegalArgumentException(id + ": disconnected portal mask"); }
            for (var cell : cells) {
                if ((bossPortal.facing().dx == 0 ? cell.z() != first.z() : cell.x() != first.x())
                        || sceneExpected.putIfAbsent(cell, "minecraft:air") != null) { throw new IllegalArgumentException(id + ": portal must be a non-overlapping single plane"); }
            }
        }
        if (scene != null && scene.emitter() != null) {
            var controls = points(json.getAsJsonArray("puzzle_controls")); if (controls.size() != 3) { throw new IllegalArgumentException(id + ": three light controls required"); }
            Point a = controls.get(0), b = controls.get(1), c = controls.get(2);
            long dx = (long) c.x() - b.x(), dz = (long) a.z() - b.z();
            if (b.x() < 0 || b.x() >= 288 || b.z() < 0 || b.z() >= 288 || b.y() < 0 || b.y() >= 47
                    || dx < 2 || dx > 12 || dz < 2 || dz > 12 || dx % 2 != 0 || dz % 2 != 0 || a.x() - (long) scene.emitter().x() < 1 || a.x() - (long) scene.emitter().x() > 12) {
                throw new IllegalArgumentException(id + ": light board exceeds bounded presentation geometry");
            }
            for (int x = b.x() - (int) dx; x <= b.x() + 2 * dx; x++) {
                for (int z = b.z() - (int) dz; z <= b.z() + 2 * dz; z++) {
                    Point point = new Point(x, b.y() + 1, z);
                    if (sceneExpected.put(point, "minecraft:air") != null) { throw new IllegalArgumentException(id + ": light path overlaps scene marker"); }
                }
            }
        }
        Set<Point> secretMarkers = new HashSet<>();
        for (var secret : secretScenes) {
            for (var marker : List.of(secrets.get(secret.index()), secret.clue())) {
                if (sceneMarkers.containsKey(marker) || !secretMarkers.add(marker)) { throw new IllegalArgumentException(id + ": overlapping secret/puzzle markers"); }
                String block = marker.equals(secret.clue()) ? "minecraft:gilded_blackstone" : "minecraft:lodestone";
                String previous = sceneExpected.putIfAbsent(marker, block);
                if (previous != null && !previous.equals(block)) { throw new IllegalArgumentException(id + ": secret overlaps fixed beam corridor"); }
                for (int above = 1; above <= 2; above++) {
                    Point air = marker.add(new Point(0, above, 0));
                    previous = sceneExpected.putIfAbsent(air, "minecraft:air");
                    if (previous != null && !previous.equals("minecraft:air")) { throw new IllegalArgumentException(id + ": secret headspace overlaps a marker"); }
                }
            }
        }
        Map<Point, String> actualSceneBlocks = new HashMap<>();
        JsonArray footprint = json.getAsJsonArray("footprint");
        int width = footprint.get(0).getAsBigDecimal().intValueExact(), depth = footprint.get(1).getAsBigDecimal().intValueExact();
        if (width < 1 || width > 6 || depth < 1 || depth > 6) { throw new IllegalArgumentException(id + ": invalid footprint"); }
        Set<Cell> cells = new HashSet<>();
        if (json.has("cells")) {
            for (JsonElement item : json.getAsJsonArray("cells")) {
                JsonArray a = item.getAsJsonArray();
                if (!cells.add(new Cell(a.get(0).getAsInt(), a.get(1).getAsInt()))) { throw new IllegalArgumentException(id + ": duplicate cell"); }
            }
        } else {
            for (int x = 0; x < width; x++) { for (int z = 0; z < depth; z++) { cells.add(new Cell(x, z)); } }
        }
        int sizeXZ = json.getAsJsonArray("size").get(0).getAsBigDecimal().intValueExact() / width;
        RoomShape shape = new RoomShape(width, depth, cells, sizeXZ);
        int height = json.getAsJsonArray("size").get(1).getAsInt();
        if (bossPortal != null && (bossPortal.cells().stream().anyMatch(cell -> !shape.contains(cell, sizeXZ, height))
                || json.getAsJsonArray("ports").asList().stream().anyMatch(value -> value.getAsJsonObject().get("id").getAsString().equals("boss_portal")))) {
            throw new IllegalArgumentException(id + ": portal mask outside room or colliding graph ID");
        }
        if (height < 8 || height > 48 || json.getAsJsonArray("size").get(0).getAsInt() != width * sizeXZ
                || json.getAsJsonArray("size").get(2).getAsBigDecimal().intValueExact() != depth * sizeXZ) { throw new IllegalArgumentException(id + ": invalid size"); }
        List<Port> ports = new ArrayList<>();
        int doorY = 2;
        if (json.has("door_y")) {
            var raw = json.get("door_y");
            if (!raw.isJsonPrimitive() || !raw.getAsJsonPrimitive().isNumber() || !raw.getAsString().matches("[0-9]{1,2}")) { throw new IllegalArgumentException(id + ": door_y must be an integer"); }
            doorY = raw.getAsInt();
        }
        if (doorY < 2 || doorY + 5 >= height) { throw new IllegalArgumentException(id + ": door_y leaves no floor/roof"); }
        Set<String> portNames = new HashSet<>();
        for (JsonElement item : json.getAsJsonArray("ports")) {
            JsonObject p = item.getAsJsonObject();
            Port port = new Port(p.get("id").getAsString(), point(p.getAsJsonArray("min")), point(p.getAsJsonArray("max")),
                    Facing.valueOf(p.get("facing").getAsString().toUpperCase(Locale.ROOT)));
            port.validate(shape, sizeXZ, height, doorY);
            if (!portNames.add(port.id())) { throw new IllegalArgumentException(id + ": duplicate port"); }
            // Graph and door logic use a common reference plane; markers/templates retain authored local Y.
            var shift = new Point(0, 2 - doorY, 0);
            ports.add(new Port(port.id(), port.min().add(shift), port.max().add(shift), port.facing(), sizeXZ));
        }
        List<Integer> rotations = new ArrayList<>();
        if (bossPortal != null) {
            if (ports.size() != 1) { throw new IllegalArgumentException(id + ": authored portal requires exactly one physical entry"); }
            PortalAlignment.validate(ports.get(0), bossPortal.facing(), bossPortal.cells());
        }
        RoomIdentity.parse(json, shape, ports);
        for (JsonElement angle : json.getAsJsonArray("rotations")) {
            int value = angle.getAsInt();
            if (value != 0 && value != 90 && value != 180 && value != 270) { throw new IllegalArgumentException(id + ": invalid rotation"); }
            rotations.add(value / 90);
        }
        List<DungeonContent.Part> parts = new ArrayList<>();
        JsonArray definitions = json.has("parts") ? json.getAsJsonArray("parts") : new JsonArray();
        if (json.has("template")) {
            if (!definitions.isEmpty()) { throw new IllegalArgumentException(id + ": template and parts are exclusive"); }
            JsonObject part = new JsonObject();
            part.addProperty("template", json.get("template").getAsString());
            part.add("offset", JsonParser.parseString("[0,0,0]")); definitions.add(part);
        }
        if (definitions.isEmpty() || definitions.size() > 36) { throw new IllegalArgumentException(id + ": no template parts"); }
        Set<Point> occupiedBlocks = new HashSet<>();
        for (JsonElement item : definitions) {
            JsonObject part = item.getAsJsonObject();
            boolean layered = part.has("body_template") || part.has("wall_template");
            if (layered && (roomSchema < 5 || part.has("template") || !part.has("body_template") || !part.has("wall_template"))) {
                throw new IllegalArgumentException(id + ": layered parts require schema 5, body_template and wall_template, without template");
            }
            if (layered) { requireKeys(part, Set.of("body_template", "wall_template", "offset")); }
            ResourceLocation template = new ResourceLocation(part.get(layered ? "body_template" : "template").getAsString());
            Point offset = point(part.getAsJsonArray("offset"));
            byte[] bytes = readTemplate(resources, template);
            var nbt = AtomicNbtStore.decode(bytes);
            if (layered) {
                var wallTemplate = new ResourceLocation(part.get("wall_template").getAsString());
                byte[] walls = readTemplate(resources, wallTemplate);
                nbt = LayeredRoomTemplate.compose(nbt, AtomicNbtStore.decode(walls)); digest.update(walls);
            }
            var size = nbt.getList("size", Tag.TAG_INT);
            if (size.size() != 3 || size.getInt(0) < 1 || size.getInt(1) < 1 || size.getInt(2) < 1
                    || size.getInt(0) > 48 || size.getInt(1) > 48 || size.getInt(2) > 48
                    || !nbt.getList("entities", Tag.TAG_COMPOUND).isEmpty() || nbt.contains("palettes")) {
                throw new IllegalArgumentException(id + ": unsafe/multivariant template");
            }
            for (int x = 0; x < size.getInt(0); x++) {
                for (int z = 0; z < size.getInt(2); z++) {
                    Point p = new Point(offset.x() + x, offset.y(), offset.z() + z);
                    if (!shape.contains(p, sizeXZ, height) || offset.y() + size.getInt(1) > height) {
                        throw new IllegalArgumentException(id + ": template writes into unoccupied cell");
                    }
                    // Parts must not overlap even where they contain air.
                    for (int y = 0; y < size.getInt(1); y++) {
                        if (!occupiedBlocks.add(p.add(new Point(0, y, 0)))) { throw new IllegalArgumentException(id + ": overlapping parts"); }
                    }
                }
            }
            for (var value : nbt.getList("palette", Tag.TAG_COMPOUND)) {
                String block = ((net.minecraft.nbt.CompoundTag) value).getString("Name");
                if (!block.startsWith("minecraft:") || block.contains("command_block") || block.contains("structure_block")
                        || block.contains("jigsaw") || block.contains("spawner") || block.contains("portal")) {
                    throw new IllegalArgumentException(id + ": block is not in the initial safe template policy: " + block);
                }
            }
            for (var block : nbt.getList("blocks", Tag.TAG_COMPOUND)) {
                if (((net.minecraft.nbt.CompoundTag) block).contains("nbt")) {
                    throw new IllegalArgumentException(id + ": block entities require an audited importer");
                }
            }
            var palette = nbt.getList("palette", Tag.TAG_COMPOUND);
            var blocks = nbt.getList("blocks", Tag.TAG_COMPOUND);
            if (palette.isEmpty() || palette.size() > 4096 || blocks.size() != size.getInt(0) * size.getInt(1) * size.getInt(2)) {
                throw new IllegalArgumentException(id + ": templates must explicitly contain the full bounded volume, including air");
            }
            Set<Point> positions = new HashSet<>();
            for (var value : blocks) {
                var block = (net.minecraft.nbt.CompoundTag) value;
                var p = block.getList("pos", Tag.TAG_INT);
                if (p.size() != 3 || p.getInt(0) < 0 || p.getInt(1) < 0 || p.getInt(2) < 0
                        || p.getInt(0) >= size.getInt(0) || p.getInt(1) >= size.getInt(1) || p.getInt(2) >= size.getInt(2)
                        || block.getInt("state") < 0 || block.getInt("state") >= palette.size()
                        || !positions.add(new Point(p.getInt(0), p.getInt(1), p.getInt(2)))) {
                    throw new IllegalArgumentException(id + ": invalid block position/palette index");
                }
                if (!sceneExpected.isEmpty()) {
                    Point absolute = new Point(p.getInt(0) + offset.x(), p.getInt(1) + offset.y(), p.getInt(2) + offset.z());
                    if (sceneExpected.containsKey(absolute)) { actualSceneBlocks.put(absolute, palette.getCompound(block.getInt("state")).getString("Name")); }
                }
            }
            digest.update(bytes);
            parts.add(new DungeonContent.Part(template, offset, nbt));
        }
        if (occupiedBlocks.size() != cells.size() * sizeXZ * sizeXZ * height) {
            throw new IllegalArgumentException(id + ": parts must exactly cover the occupied cells");
        }
        List<Point> spawns = points(json.getAsJsonArray("spawns"));
        Point arrival = point(json.getAsJsonArray("arrival"));
        for (Point p : java.util.stream.Stream.concat(java.util.stream.Stream.concat(spawns.stream(), secrets.stream()), java.util.stream.Stream.of(arrival)).toList()) {
            if (!shape.contains(p, sizeXZ, height)) { throw new IllegalArgumentException(id + ": marker outside footprint"); }
        }
        int enemies = json.get("enemies").getAsInt();
        double health = json.get("health").getAsDouble(), attack = json.get("attack").getAsDouble();
        if (enemies < 0 || enemies > 16 || (enemies > 0 && spawns.isEmpty()) || !Double.isFinite(health)
                || !Double.isFinite(attack) || health < 1 || health > 100000 || attack < 0 || attack > 1000) {
            throw new IllegalArgumentException(id + ": invalid encounter stats");
        }
        Layout.Kind kind = Layout.Kind.valueOf(json.get("type").getAsString().toUpperCase(Locale.ROOT));
        boolean portalOnly = json.has("entry_mode");
        if (portalOnly && (roomSchema < 5 || kind != Layout.Kind.BOSS || !json.get("entry_mode").isJsonPrimitive()
                || !json.get("entry_mode").getAsJsonPrimitive().isString() || !json.get("entry_mode").getAsString().equals("portal") || !ports.isEmpty())
                || !portalOnly && ports.isEmpty()) {
            throw new IllegalArgumentException(id + ": empty ports require a schema 5 portal-only boss arena");
        }
        if (kind == Layout.Kind.BOSS && !secrets.isEmpty()) { throw new IllegalArgumentException(id + ": exploration secrets cannot be placed in a locked boss room"); }
        if (kind == Layout.Kind.PUZZLE && !puzzle.equals("math") && !cn.saodg.domain.puzzle.PuzzleProgress.TYPES.contains(puzzle)) {
            throw new IllegalArgumentException(id + ": unknown puzzle type");
        }
        List<Point> controls = json.has("puzzle_controls") ? points(json.getAsJsonArray("puzzle_controls")) : List.of();
        List<Point> seals = json.has("boss_seals") ? points(json.getAsJsonArray("boss_seals")) : List.of();
        if ((kind == Layout.Kind.PUZZLE && controls.size() != (puzzle.equals("math") ? 0 : 3)) || (kind == Layout.Kind.BOSS && seals.size() != 2)
                || (Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.OUTPOST, Layout.Kind.BOSS).contains(kind) && enemies < 1)
                || new HashSet<>(controls).size() != controls.size() || new HashSet<>(seals).size() != seals.size()) {
            throw new IllegalArgumentException(id + ": invalid puzzle/boss controls or empty required encounter");
        }
        for (Point p : java.util.stream.Stream.concat(controls.stream(), seals.stream()).toList()) {
            if (!shape.contains(p, sizeXZ, height)) { throw new IllegalArgumentException(id + ": control outside occupied cells"); }
        }
        if (mathNpc != null && (kind != Layout.Kind.PUZZLE || !shape.contains(mathNpc, sizeXZ, height)
                || !shape.contains(mathNpc.add(new Point(0, 2, 0)), sizeXZ, height) || mathNpc.y() < 1
                || arrival.equals(mathNpc) || spawns.contains(mathNpc) || secrets.contains(mathNpc))) {
            throw new IllegalArgumentException(id + ": unsafe math NPC marker");
        }
        if (scene != null) {
            if (kind != Layout.Kind.PUZZLE) { throw new IllegalArgumentException(id + ": puzzle scene on non-puzzle room"); }
            int indicators = puzzle.equals("balance") ? 1 : Set.of("flow", "circuit").contains(puzzle) ? 3 : 0;
            int terminals = puzzle.equals("circuit") ? 7 : 0;
            if (scene.indicators().size() != indicators || scene.terminals().size() != terminals
                    || (indicators > 0 && roomSchema < 5)) { throw new IllegalArgumentException(id + ": invalid state puzzle presentation"); }
            for (Point marker : sceneMarkers.keySet()) {
                if (!shape.contains(marker, sizeXZ, height) || controls.contains(marker) || secrets.contains(marker) || spawns.contains(marker) || arrival.equals(marker)) {
                    throw new IllegalArgumentException(id + ": unsafe/overlapping puzzle scene marker");
                }
            }
            if (puzzle.equals("light")) {
                Point a = controls.get(0), b = controls.get(1), c = controls.get(2), emitter = scene.emitter(), receiver = scene.receiver();
                if (emitter == null || a.x() != b.x() || b.z() != c.z() || a.z() <= b.z() || c.x() <= b.x()
                        || a.y() != b.y() || b.y() != c.y() || emitter.y() != a.y() || receiver.y() != a.y()
                        || emitter.x() >= a.x() || emitter.z() != a.z() || receiver.x() != c.x() || receiver.z() != a.z()) {
                    throw new IllegalArgumentException(id + ": light board geometry does not match its fixed mirror graph");
                }
            } else if (scene.emitter() != null) { throw new IllegalArgumentException(id + ": light endpoints on non-light puzzle"); }
        }
        if (Set.of("balance", "flow", "circuit").contains(puzzle) && scene == null) { throw new IllegalArgumentException(id + ": state puzzle requires a physical scene"); }
        if (!sceneExpected.equals(actualSceneBlocks)) { throw new IllegalArgumentException(id + ": scene marker/headspace/beam block mismatch"); }
        for (Point marker : secretMarkers) {
            if (!shape.contains(marker, sizeXZ, height) || !shape.contains(marker.add(new Point(0, 2, 0)), sizeXZ, height)
                    || controls.contains(marker) || seals.contains(marker) || spawns.contains(marker) || arrival.equals(marker)) {
                throw new IllegalArgumentException(id + ": unsafe/overlapping secret marker");
            }
        }
        String encounter = json.has("encounter") ? json.get("encounter").getAsString() : "";
        String boss = json.has("boss") ? json.get("boss").getAsString() : "";
        if ((Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.OUTPOST).contains(kind) && encounter.isEmpty()) || (kind == Layout.Kind.BOSS && boss.isEmpty())) {
            throw new IllegalArgumentException(id + ": missing encounter/boss definition");
        }
        return new DungeonContent.Room(id, kind, shape, height, ports, rotations, parts, spawns, arrival, secrets, controls, seals, puzzle, encounter, boss,
                canonical(json), enemies, health, attack, scene, secretScenes, doorY);
    }

    private static byte[] readTemplate(ResourceManager resources, ResourceLocation template) throws Exception {
        byte[] bytes;
        try (var input = resources.getResourceOrThrow(new ResourceLocation(template.getNamespace(), "structures/" + template.getPath() + ".nbt")).open()) {
            bytes = input.readNBytes(2 * 1024 * 1024 + 1);
        }
        if (bytes.length > 2 * 1024 * 1024) { throw new IllegalArgumentException("oversized template: " + template); }
        return bytes;
    }

    private static JsonObject readJson(ResourceManager resources, ResourceLocation file) throws Exception {
        try (var reader = resources.getResourceOrThrow(file).openAsReader()) { return JsonParser.parseReader(reader).getAsJsonObject(); }
    }
    private static void loadRewards(ResourceManager resources, String id, Map<String, RewardProfile> rewards, MessageDigest digest) throws Exception {
        if (rewards.containsKey(id)) { return; } var location = new ResourceLocation(id);
        var json = readJson(resources, new ResourceLocation(location.getNamespace(), "reward_profiles/" + location.getPath() + ".json"));
        rewards.put(id, parseRewards(json)); digest.update((id + canonical(json)).getBytes(StandardCharsets.UTF_8));
    }
    private static RewardProfile parseRewards(JsonObject json) throws Exception {
        int schema = integer(json, "schema_version", -1);
        if (schema != 1 && schema != 2 && schema != 3) { throw new IllegalArgumentException("unknown reward profile schema"); }
        List<RewardProfile.Drop> base = drops(json.getAsJsonArray("base"), schema);
        List<RewardProfile.Chest> chests = new ArrayList<>();
        for (JsonElement value : json.getAsJsonArray("chests")) {
            JsonObject chest = value.getAsJsonObject();
            long delta = chest.get("kol_delta").getAsLong();
            if (delta != 0) { throw new IllegalArgumentException("paid/currency rewards require a verified wallet adapter and are disabled"); }
            List<RewardProfile.WeightedDrop> pool = new ArrayList<>();
            if (chest.has("pool") || chest.has("rolls")) {
                if (schema != 3 || !chest.has("pool") || !chest.has("rolls")) { throw new IllegalArgumentException("weighted pools require schema 3, pool and rolls"); }
                for (var entry : chest.getAsJsonArray("pool")) {
                    var weighted = entry.getAsJsonObject().deepCopy();
                    int weight = integer(weighted, "weight", -1); weighted.remove("weight");
                    var singleton = new JsonArray(); singleton.add(weighted);
                    pool.add(new RewardProfile.WeightedDrop(drops(singleton, schema).get(0), weight));
                }
            }
            chests.add(new RewardProfile.Chest(chest.get("id").getAsString(), integer(chest, "minimum_score", -1), delta,
                    drops(chest.getAsJsonArray("items"), schema), integer(chest, "rolls", 0), pool));
        }
        return new RewardProfile(json.get("content_version").getAsString(), base, chests);
    }
    private static void dungeonSchema(JsonObject json) {
        int version = integer(json, "schema_version", -1);
        if (version != 1 && version != 2) { throw new IllegalArgumentException("unsupported dungeon schema"); }
        if (version == 1) {
            for (var value : json.getAsJsonObject("difficulties").entrySet()) {
                var settings = value.getValue().getAsJsonObject();
                if (settings.has("admission") || settings.has("guide")) {
                    throw new IllegalArgumentException("admission/guide require dungeon schema 2");
                }
            }
        }
    }
    private static DungeonContent.Access parseAccess(JsonObject settings) {
        var rules = settings.has("admission") ? settings.getAsJsonObject("admission") : new JsonObject();
        requireKeys(rules, Set.of("minimum_dungeon_level", "requires_clears"));
        List<AdmissionRequirements.Clear> clears = new ArrayList<>();
        if (rules.has("requires_clears")) {
            for (var value : rules.getAsJsonArray("requires_clears")) {
                var clear = value.getAsJsonObject();
                requireKeys(clear, Set.of("dungeon", "difficulty", "count"));
                clears.add(new AdmissionRequirements.Clear(new AdmissionRequirements.Route(clear.get("dungeon").getAsString(),
                        clear.get("difficulty").getAsString()), integer(clear, "count", 1)));
            }
        }
        var guide = settings.has("guide") ? settings.getAsJsonObject("guide") : new JsonObject();
        requireKeys(guide, Set.of("overview", "preparation", "rewards"));
        return new DungeonContent.Access(new AdmissionRequirements(integer(rules, "minimum_dungeon_level", 1), clears),
                translation(guide, "overview", "saodg.guide.overview_default"), translation(guide, "preparation", "saodg.guide.preparation_default"),
                translation(guide, "rewards", "saodg.guide.rewards_default"));
    }
    private static void requireKeys(JsonObject object, Set<String> allowed) {
        if (!allowed.containsAll(object.keySet())) {
            throw new IllegalArgumentException("unknown definition fields: " + object.keySet().stream().filter(key -> !allowed.contains(key)).sorted().toList());
        }
    }
    private static int integer(JsonObject object, String key, int fallback) {
        if (!object.has(key)) { return fallback; }
        var value = object.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) { throw new IllegalArgumentException("integer required: " + key); }
        return value.getAsBigDecimal().intValueExact();
    }
    private static String translation(JsonObject object, String key, String fallback) {
        if (!object.has(key)) { return fallback; }
        var value = object.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || !value.getAsString().matches("[a-z0-9_.-]{1,128}")) {
            throw new IllegalArgumentException("translation key required: " + key);
        }
        return value.getAsString();
    }
    private static EncounterDefinition parseEncounter(JsonObject json) {
        List<EncounterDefinition.Wave> waves = new ArrayList<>();
        for (JsonElement value : json.getAsJsonArray("waves")) {
            JsonObject wave = value.getAsJsonObject();
            if (json.get("schema_version").getAsInt() == 2) {
                requireKeys(wave, Set.of("entity", "count", "health", "attack", "prepare_ticks", "timeout_ticks", "behaviors"));
            } else if (json.get("schema_version").getAsInt() == 3) {
                requireKeys(wave, Set.of("entity", "count", "starred_count", "health", "attack", "prepare_ticks", "timeout_ticks", "behaviors"));
            } else if (json.get("schema_version").getAsInt() == 4) {
                requireKeys(wave, wave.has("miniboss")
                        ? Set.of("entity", "count", "starred_count", "health", "attack", "prepare_ticks", "timeout_ticks", "behaviors", "miniboss")
                        : Set.of("entity", "count", "starred_count", "health", "attack", "prepare_ticks", "timeout_ticks", "behaviors"));
            }
            List<EnemyBehavior> behaviors = new ArrayList<>();
            if (wave.has("behaviors")) { for (var behavior : wave.getAsJsonArray("behaviors")) { behaviors.add(parseBehavior(behavior.getAsJsonObject())); } }
            EncounterDefinition.Miniboss miniboss = null;
            if (wave.has("miniboss")) {
                var mini = wave.getAsJsonObject("miniboss"); requireKeys(mini, Set.of("index", "name", "health", "attack"));
                miniboss = new EncounterDefinition.Miniboss(integer(mini, "index", -1), mini.get("name").getAsString(), mini.get("health").getAsDouble(), mini.get("attack").getAsDouble());
            }
            waves.add(new EncounterDefinition.Wave(wave.get("entity").getAsString(), integer(wave, "count", -1), wave.get("health").getAsDouble(),
                    wave.get("attack").getAsDouble(), integer(wave, "prepare_ticks", -1), integer(wave, "timeout_ticks", -1), behaviors,
                    json.get("schema_version").getAsInt() >= 3 ? integer(wave, "starred_count", -1) : integer(wave, "count", -1), miniboss));
        }
        return new EncounterDefinition(json.get("content_version").getAsString(), waves);
    }
    private static void encounterSchema(JsonObject json) {
        int version = integer(json, "schema_version", -1);
        if (version < 1 || version > 4) { throw new IllegalArgumentException("unsupported encounter schema"); }
        if (version < 4) { for (var value : json.getAsJsonArray("waves")) {
            if (value.getAsJsonObject().has("miniboss")) { throw new IllegalArgumentException("miniboss requires encounter schema 4"); }
        } }
        if (version < 3) { for (var value : json.getAsJsonArray("waves")) {
            if (value.getAsJsonObject().has("starred_count")) { throw new IllegalArgumentException("starred_count requires encounter schema 3"); }
        } }
        if (version == 1) {
            for (var value : json.getAsJsonArray("waves")) {
                if (value.getAsJsonObject().has("behaviors")) { throw new IllegalArgumentException("enemy behaviors require encounter schema 2"); }
            }
        }
    }
    private static EnemyBehavior parseBehavior(JsonObject json) {
        requireKeys(json, Set.of("role", "windup_ticks", "recovery_ticks", "engage_range", "extent", "half_width", "half_angle_degrees", "damage_scale", "movement_speed", "interruptible"));
        var interruptible = json.get("interruptible");
        if (interruptible == null || !interruptible.isJsonPrimitive() || !interruptible.getAsJsonPrimitive().isBoolean()) { throw new IllegalArgumentException("interruptible must be a boolean"); }
        return new EnemyBehavior(EnemyBehavior.Role.valueOf(json.get("role").getAsString().toUpperCase(Locale.ROOT)),
                integer(json, "windup_ticks", -1), integer(json, "recovery_ticks", -1), number(json, "engage_range"), number(json, "extent"),
                number(json, "half_width"), number(json, "half_angle_degrees"), number(json, "damage_scale"), number(json, "movement_speed"), interruptible.getAsBoolean());
    }
    private static double number(JsonObject json, String key) {
        var value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) { throw new IllegalArgumentException("number required: " + key); }
        return value.getAsDouble();
    }
    static BossDefinition parseBoss(JsonObject json) {
        int schema = integer(json, "schema_version", -1);
        if (schema != 1 && schema != 2) { throw new IllegalArgumentException("unsupported boss schema"); }
        requireKeys(json, Set.of("schema_version", "content_version", "health", "attack", "first_threshold", "final_threshold", "intermission_ticks", "guards", "attacks", "cadence"));
        if (schema == 1 && json.has("cadence") || schema == 2 && !json.has("cadence")) { throw new IllegalArgumentException("boss cadence requires schema 2"); }
        JsonObject guards = json.getAsJsonObject("guards"), attacks = json.getAsJsonObject("attacks");
        requireKeys(guards, Set.of("count", "health", "attack"));
        requireKeys(attacks, Set.of("windup_ticks", "first_interval", "second_interval", "final_interval", "cleave_radius", "slam_radius", "charge_distance", "charge_width"));
        double chargeDistance = number(attacks, "charge_distance"); int second = integer(attacks, "second_interval", -1), last = integer(attacks, "final_interval", -1);
        var cadence = new cn.saodg.domain.encounter.SentinelCadence(Math.max(12, (int) Math.ceil(chargeDistance)), 1, second, last);
        if (schema == 2) {
            var data = json.getAsJsonObject("cadence");
            requireKeys(data, Set.of("charge_ticks", "second_charges", "chain_recovery_ticks", "final_window_ticks", "targeted_slam"));
            var targeted = data.get("targeted_slam");
            if (targeted == null || !targeted.isJsonPrimitive() || !targeted.getAsJsonPrimitive().isBoolean()) { throw new IllegalArgumentException("targeted_slam must be boolean"); }
            cadence = new cn.saodg.domain.encounter.SentinelCadence(integer(data, "charge_ticks", -1), integer(data, "second_charges", -1), integer(data, "chain_recovery_ticks", -1), integer(data, "final_window_ticks", -1), targeted.getAsBoolean());
        }
        return new BossDefinition(json.get("content_version").getAsString(), number(json, "health"), number(json, "attack"),
                (float) number(json, "first_threshold"), (float) number(json, "final_threshold"), integer(guards, "count", -1), number(guards, "health"),
                number(guards, "attack"), integer(json, "intermission_ticks", -1), integer(attacks, "windup_ticks", -1),
                integer(attacks, "first_interval", -1), second, last, number(attacks, "cleave_radius"), number(attacks, "slam_radius"), chargeDistance, number(attacks, "charge_width"), cadence);
    }
    private static List<RewardProfile.Drop> drops(JsonArray array, int schema) throws Exception {
        List<RewardProfile.Drop> drops = new ArrayList<>();
        for (JsonElement value : array) {
            JsonObject item = value.getAsJsonObject(); String tag = item.has("tag") ? item.get("tag").getAsString() : "";
            requireKeys(item, Set.of("item", "min", "max", "tag", "bound", "chance", "only_difficulties"));
            if (schema == 1 && (item.has("bound") || item.has("chance") || item.has("only_difficulties"))) { throw new IllegalArgumentException("conditional/bound rewards require schema 2"); }
            boolean bound = false;
            if (item.has("bound")) {
                if (!item.get("bound").isJsonPrimitive() || !item.get("bound").getAsJsonPrimitive().isBoolean()) { throw new IllegalArgumentException("bound must be boolean"); }
                bound = item.get("bound").getAsBoolean();
            }
            var itemId = new ResourceLocation(item.get("item").getAsString());
            if (!net.minecraftforge.registries.ForgeRegistries.ITEMS.containsKey(itemId) || itemId.toString().equals("minecraft:air")) {
                throw new IllegalArgumentException("unregistered reward item: " + itemId);
            }
            if (MaterialBinding.supports(itemId.toString()) && !bound) { throw new IllegalArgumentException("own materials require explicit recipient binding"); }
            if (!tag.isEmpty()) {
                var parsed = net.minecraft.nbt.TagParser.parseTag(tag);
                if (MaterialBinding.supports(itemId.toString()) && parsed.contains("saodg_bound_material")) { throw new IllegalArgumentException("binding metadata cannot come from a profile tag"); }
                tag = cn.saodg.infrastructure.persistence.RewardCodec.canonical(parsed);
            }
            Set<String> difficulties = new HashSet<>(Set.of("trial", "standard", "elite", "extreme"));
            if (item.has("only_difficulties")) {
                difficulties.clear();
                for (var difficulty : item.getAsJsonArray("only_difficulties")) {
                    if (!difficulty.isJsonPrimitive() || !difficulty.getAsJsonPrimitive().isString() || !difficulties.add(difficulty.getAsString())) { throw new IllegalArgumentException("invalid/duplicate reward difficulty"); }
                }
            }
            drops.add(new RewardProfile.Drop(itemId.toString(), integer(item, "min", -1), integer(item, "max", -1), tag,
                    item.has("chance") ? number(item, "chance") : 1, bound, difficulties));
        }
        return List.copyOf(drops);
    }
    private static void schema(JsonObject json) {
        if (!json.has("schema_version") || json.get("schema_version").getAsInt() != 1) { throw new IllegalArgumentException("unsupported content schema"); }
    }
    public static Point point(JsonArray array) {
        if (array.size() != 3) { throw new IllegalArgumentException("point must have three coordinates"); }
        return new Point(array.get(0).getAsInt(), array.get(1).getAsInt(), array.get(2).getAsInt());
    }
    private static List<Point> points(JsonArray array) {
        List<Point> points = new ArrayList<>(); array.forEach(v -> points.add(point(v.getAsJsonArray()))); return List.copyOf(points);
    }
    public static String canonical(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject sorted = new JsonObject();
            new TreeMap<>(element.getAsJsonObject().asMap()).forEach((key, value) -> sorted.add(key, JsonParser.parseString(canonical(value))));
            return sorted.toString();
        }
        if (element.isJsonArray()) {
            JsonArray result = new JsonArray(); element.getAsJsonArray().forEach(v -> result.add(JsonParser.parseString(canonical(v)))); return result.toString();
        }
        return element.toString();
    }
}
