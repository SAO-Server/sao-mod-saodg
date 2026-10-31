package cn.saodg.infrastructure.content;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.Port;
import cn.saodg.domain.layout.RoomShape;
import cn.saodg.domain.reward.RewardProfile;
import cn.saodg.domain.encounter.EncounterDefinition;
import cn.saodg.domain.encounter.BossDefinition;
import cn.saodg.domain.progression.AdmissionRequirements;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

public final class DungeonContent {
    public static final class Part {
        private final ResourceLocation template;
        private final Point offset;
        private final byte[] compressed;
        public Part(ResourceLocation template, Point offset, CompoundTag nbt) {
            this.template = template; this.offset = offset;
            try {
                var bytes = new java.io.ByteArrayOutputStream(); net.minecraft.nbt.NbtIo.writeCompressed(nbt, bytes); compressed = bytes.toByteArray();
            } catch (java.io.IOException error) { throw new IllegalArgumentException("template snapshot compression failed", error); }
        }
        public ResourceLocation template() { return template; }
        public Point offset() { return offset; }
        public CompoundTag nbt() {
            try { return cn.saodg.infrastructure.persistence.AtomicNbtStore.decode(compressed); }
            catch (java.io.IOException error) { throw new IllegalStateException("immutable template snapshot is corrupt", error); }
        }
    }
    public record PuzzleScene(Point clue, Point reset, Point emitter, Point receiver, List<Point> indicators, List<Point> terminals) {
        public PuzzleScene {
            indicators = List.copyOf(indicators); terminals = List.copyOf(terminals);
        }
        public PuzzleScene(Point clue, Point reset, Point emitter, Point receiver) {
            this(clue, reset, emitter, receiver, List.of(), List.of());
        }
    }
    public record PortalScene(cn.saodg.domain.layout.Facing facing, List<Point> cells) {
        public PortalScene { cells = List.copyOf(cells); }
    }
    public record SecretScene(int index, cn.saodg.domain.exploration.SecretProgress.Kind kind, Point clue, String text) {
        public SecretScene {
            if (index < 0 || index >= 32 || kind == null || clue == null || text == null || !text.matches("[a-z0-9_.-]{1,128}")) { throw new IllegalArgumentException("invalid secret scene"); }
        }
    }
    public record Room(String id, Layout.Kind kind, RoomShape shape, int height, List<Port> ports,
                       List<Integer> rotations, List<Part> parts, List<Point> spawns, Point arrival,
                       List<Point> secrets, List<Point> controls, List<Point> bossSeals, String puzzle, String encounter, String boss,
                       String json, int enemies, double health, double attack, PuzzleScene puzzleScene, List<SecretScene> secretScenes, int doorY) {
        public Room(String id, Layout.Kind kind, RoomShape shape, int height, List<Port> ports, List<Integer> rotations,
                    List<Part> parts, List<Point> spawns, Point arrival, List<Point> secrets, List<Point> controls, List<Point> bossSeals,
                    String puzzle, String encounter, String boss, String json, int enemies, double health, double attack, PuzzleScene puzzleScene, List<SecretScene> secretScenes) {
            this(id, kind, shape, height, ports, rotations, parts, spawns, arrival, secrets, controls, bossSeals, puzzle, encounter, boss, json, enemies, health, attack, puzzleScene, secretScenes, 2);
        }
        public Room(String id, Layout.Kind kind, RoomShape shape, int height, List<Port> ports, List<Integer> rotations,
                    List<Part> parts, List<Point> spawns, Point arrival, List<Point> secrets, List<Point> controls, List<Point> bossSeals,
                    String puzzle, String encounter, String boss, String json, int enemies, double health, double attack, PuzzleScene puzzleScene) {
            this(id, kind, shape, height, ports, rotations, parts, spawns, arrival, secrets, controls, bossSeals, puzzle, encounter, boss, json, enemies, health, attack, puzzleScene, List.of());
        }
        public Room {
            if (doorY < 2 || doorY + 5 >= height) { throw new IllegalArgumentException("door_y requires floor and roof inside room"); }
            ports = List.copyOf(ports); rotations = List.copyOf(rotations); parts = List.copyOf(parts);
            spawns = List.copyOf(spawns); secrets = List.copyOf(secrets);
            controls = List.copyOf(controls); bossSeals = List.copyOf(bossSeals);
            secretScenes = List.copyOf(secretScenes);
        }
        public LayoutGenerator.Template template() {
            var settings = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            // A graph-only endpoint identifies the portal edge. It is never an authored door.
            var graphPorts = new java.util.ArrayList<>(ports);
            String portalPort = "";
            if (portalOnly()) {
                portalPort = "portal_arrival";
                graphPorts.add(new Port(portalPort, new Point(21, 2, 0), new Point(26, 6, 0), cn.saodg.domain.layout.Facing.NORTH));
            } else if (portalScene() != null) {
                portalPort = "boss_portal";
                // Logical portal edge only. Its actual shape is the authored interior mask.
                graphPorts.add(new Port(portalPort, new Point(21, 2, 47), new Point(26, 6, 47), cn.saodg.domain.layout.Facing.SOUTH));
            }
            return new LayoutGenerator.Template(id, kind, shape, graphPorts, rotations,
                    settings.has("selection_priority") ? settings.get("selection_priority").getAsInt() : 0, portalPort);
        }
        public boolean portalOnly() {
            var settings = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            return kind == Layout.Kind.BOSS && ports.isEmpty() && settings.has("entry_mode") && settings.get("entry_mode").getAsString().equals("portal");
        }
        public Point mathNpc() {
            var settings = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            return settings.has("math_npc") ? ContentCatalog.point(settings.getAsJsonArray("math_npc")) : null;
        }
        public PortalScene portalScene() {
            return portalScene(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
        }
        public static PortalScene portalScene(com.google.gson.JsonObject settings) {
            if (!settings.has("boss_portal")) { return null; }
            var scene = settings.getAsJsonObject("boss_portal"); var cells = new java.util.ArrayList<Point>();
            for (var cell : scene.getAsJsonArray("cells")) { cells.add(ContentCatalog.point(cell.getAsJsonArray())); }
            return new PortalScene(cn.saodg.domain.layout.Facing.valueOf(scene.get("facing").getAsString().toUpperCase(java.util.Locale.ROOT)), cells);
        }
        public int baseY() { return 66 - doorY; }
        public RoomIdentity identity() {
            return RoomIdentity.parse(com.google.gson.JsonParser.parseString(json).getAsJsonObject(), shape, ports);
        }
    }
    public record Access(AdmissionRequirements requirements, String overview, String preparation, String rewards) {}
    public record Definition(String id, String version, List<String> roomPool, Map<String, List<Layout.Kind>> sequences,
                             Map<String, Long> targets, Map<String, Long> limits, String rewardProfile, String developmentMaterialRewardProfile,
                             Map<String, Access> access, int minimumPlayers, int maximumPlayers, String displayName, String json) {
        public Definition {
            roomPool = List.copyOf(roomPool);
            sequences = sequences.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> List.copyOf(e.getValue())));
            targets = Map.copyOf(targets); limits = Map.copyOf(limits); access = Map.copyOf(access);
            if (minimumPlayers < 1 || maximumPlayers < minimumPlayers || maximumPlayers > 4 || !access.keySet().equals(sequences.keySet())) {
                throw new IllegalArgumentException("invalid dungeon admission metadata");
            }
        }
    }
    public record Snapshot(String hash, Map<String, Room> rooms, Map<String, Definition> dungeons, Map<String, RewardProfile> rewards,
                           Map<String, EncounterDefinition> encounters, Map<String, BossDefinition> bosses) {
        public Snapshot {
            rooms = Map.copyOf(rooms); dungeons = Map.copyOf(dungeons); rewards = Map.copyOf(rewards);
            encounters = Map.copyOf(encounters); bosses = Map.copyOf(bosses);
        }
        public List<LayoutGenerator.Template> pool(Definition definition) {
            return definition.roomPool().stream().map(rooms::get).map(Room::template).toList();
        }
    }
    private DungeonContent() {}
}
