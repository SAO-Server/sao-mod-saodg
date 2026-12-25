package cn.saodg.platform.forge;

import cn.saodg.domain.layout.*;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Disposable, versioned blueprints. No chunk tickets, leases, players or world writes. */
public final class PreparedPlanCache {
    public record Plan(Layout layout, List<StructurePlacer.Write> writes, boolean groupedUnique) {
        public Plan(Layout layout, List<StructurePlacer.Write> writes) { this(layout, writes, false); }
        public StructurePlacer placer(ServerLevel level, UUID id, int slot) {
            return StructurePlacer.cached(level, id, atSlot(slot), groupedUnique);
        }
        public List<StructurePlacer.Write> atSlot(int slot) {
            if (slot == 0) { return writes; }
            return writes.stream().map(w -> new StructurePlacer.Write(w.position().offset(slot * 1024, 0, 0), w.state())).toList();
        }
    }
    private record Header(String hash, String dungeon, String difficulty, long seed) {}
    private final Path directory;
    private final Map<Integer, Header> entries = new TreeMap<>();
    private boolean loaded;
    public PreparedPlanCache(Path directory) { this.directory = directory; }
    private Path path(int index) { return directory.resolve("plan_" + index + ".nbt"); }
    private void initialize() throws IOException {
        if (loaded) { return; }
        for (int i = 0; i < 3; i++) {
            try {
                var tag = new AtomicNbtStore(path(i)).load();
                if (tag != null && (tag.getInt("schema") == 2 || tag.getInt("schema") == 3)) { entries.put(i, header(tag)); }
            } catch (IOException | RuntimeException error) {
                // A cache is never authority for world ownership. Retain corrupt files until replaced.
                cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG ignoring unreadable blueprint {}", path(i), error);
            }
        }
        loaded = true;
    }
    private static Header header(CompoundTag tag) { return new Header(tag.getString("hash"), tag.getString("dungeon"), tag.getString("difficulty"), tag.getLong("seed")); }
    public String restoredDifficulty(String hash, String dungeon) throws IOException {
        initialize();
        return entries.values().stream().filter(e -> e.hash().equals(hash) && e.dungeon().equals(dungeon))
                .map(Header::difficulty).findFirst().orElse("standard");
    }
    public int count(String hash, String dungeon, String difficulty) throws IOException {
        initialize();
        entries.entrySet().removeIf(e -> !e.getValue().hash().equals(hash) || !e.getValue().dungeon().equals(dungeon) || !e.getValue().difficulty().equals(difficulty));
        return entries.size();
    }
    public void add(ServerLevel level, String dungeon, String difficulty, Plan plan) throws IOException {
        count(plan.layout().contentHash(), dungeon, difficulty);
        int index = 0; while (entries.containsKey(index)) { index++; }
        if (index >= 3) { return; }
        var tag = encode(plan); tag.putInt("schema", 3); tag.putString("hash", plan.layout().contentHash());
        tag.putString("dungeon", dungeon); tag.putString("difficulty", difficulty);
        new AtomicNbtStore(path(index)).save(tag);
        entries.put(index, header(tag));
    }
    public void consume(long seed) throws IOException {
        initialize();
        for (int index : new ArrayList<>(entries.keySet())) {
            if (entries.get(index).seed() == seed) { Files.deleteIfExists(path(index)); entries.remove(index); return; }
        }
    }
    public Plan take(ServerLevel level, DungeonContent.Snapshot snapshot, String dungeon, String difficulty) throws IOException {
        var plan = peek(level, snapshot, dungeon, difficulty);
        if (plan != null) { consume(plan.layout().seed()); }
        return plan;
    }
    public Plan peek(ServerLevel level, DungeonContent.Snapshot snapshot, String dungeon, String difficulty) throws IOException {
        if (count(snapshot.hash(), dungeon, difficulty) == 0) { return null; }
        for (int index : new ArrayList<>(entries.keySet())) {
            try {
                var tag = new AtomicNbtStore(path(index)).load();
                if (tag == null || !entries.get(index).equals(header(tag))) {
                    throw new IOException("blueprint identity changed after indexing");
                }
                return decode(level, snapshot, tag);
            } catch (IOException | RuntimeException error) {
                entries.remove(index);
                cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG ignoring invalid blueprint {}", path(index), error);
            }
        }
        return null;
    }
    private static CompoundTag encode(Plan plan) {
        var tag = new CompoundTag(); tag.putLong("seed", plan.layout().seed());
        var rooms = new ListTag();
        for (var room : plan.layout().rooms()) {
            var r = new CompoundTag(); r.putString("id", room.definitionId()); r.putInt("rotation", room.rotation());
            r.putInt("x", room.origin().x()); r.putInt("z", room.origin().z());
            var ports = new ListTag();
            for (var port : room.ports()) {
                var t = new CompoundTag(); t.putString("id", port.id()); t.putString("facing", port.facing().name());
                t.putIntArray("min", new int[]{port.min().x(), port.min().y(), port.min().z()});
                t.putIntArray("max", new int[]{port.max().x(), port.max().y(), port.max().z()}); ports.add(t);
            }
            r.put("ports", ports); rooms.add(r);
        }
        tag.put("rooms", rooms); var links = new ListTag();
        for (var link : plan.layout().links()) {
            var l = new CompoundTag(); l.putInt("a", link.a()); l.putInt("b", link.b()); l.putString("pa", link.portA());
            l.putString("pb", link.portB()); l.putBoolean("lock", link.bossLock()); l.putBoolean("portal", link.portal()); links.add(l);
        }
        tag.put("links", links);
        // Resolve last-write-wins once; air is retained for the full foreign-content inspection.
        var finalWrites = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<BlockState>();
        for (var write : plan.writes()) { finalWrites.put(write.position().asLong(), write.state()); }
        long[] positions = new long[finalWrites.size()]; int[] states = new int[finalWrites.size()];
        var palette = new LinkedHashMap<BlockState, Integer>(); int cursor = 0;
        var sections = new LinkedHashMap<Long, it.unimi.dsi.fastutil.longs.LongArrayList>();
        for (long key : finalWrites.keySet()) {
            var pos = BlockPos.of(key);
            long section = net.minecraft.core.SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            sections.computeIfAbsent(section, ignored -> new it.unimi.dsi.fastutil.longs.LongArrayList()).add(key);
        }
        for (var section : sections.values()) { for (long key : section) {
            positions[cursor] = key; states[cursor++] = palette.computeIfAbsent(finalWrites.get(key), ignored -> palette.size());
        } }
        var values = new ListTag(); palette.keySet().forEach(state -> values.add(NbtUtils.writeBlockState(state)));
        tag.put("palette", values); tag.putLongArray("positions", positions); tag.putIntArray("states", states); return tag;
    }
    private static Plan decode(ServerLevel level, DungeonContent.Snapshot snapshot, CompoundTag tag) {
        if (tag == null || (tag.getInt("schema") != 2 && tag.getInt("schema") != 3) || !snapshot.hash().equals(tag.getString("hash"))) { throw new IllegalArgumentException("stale blueprint"); }
        var rooms = new ArrayList<Layout.PlacedRoom>();
        for (var value : tag.getList("rooms", Tag.TAG_COMPOUND)) {
            var r = (CompoundTag) value; var def = Objects.requireNonNull(snapshot.rooms().get(r.getString("id")));
            int rotation = r.getInt("rotation");
            if (!def.rotations().contains(rotation)) { throw new IllegalArgumentException("invalid blueprint rotation"); }
            var ports = new ArrayList<Port>();
            for (var valuePort : r.getList("ports", Tag.TAG_COMPOUND)) {
                var t = (CompoundTag) valuePort; int[] min = t.getIntArray("min"), max = t.getIntArray("max");
                ports.add(new Port(t.getString("id"), new Point(min[0], min[1], min[2]), new Point(max[0], max[1], max[2]), Facing.valueOf(t.getString("facing")), def.shape().cellSize()));
            }
            rooms.add(new Layout.PlacedRoom(rooms.size(), def.id(), def.kind(), new Cell(r.getInt("x"), r.getInt("z")), rotation,
                    def.shape().rotate(rotation), ports));
        }
        var links = new ArrayList<Layout.Link>();
        for (var value : tag.getList("links", Tag.TAG_COMPOUND)) {
            var l = (CompoundTag) value; links.add(new Layout.Link(l.getInt("a"), l.getString("pa"), l.getInt("b"), l.getString("pb"), l.getBoolean("lock"), l.getBoolean("portal")));
        }
        var layout = new Layout(tag.getLong("seed"), snapshot.hash(), rooms, links); layout.validate(6);
        var palette = new ArrayList<BlockState>();
        for (var value : tag.getList("palette", Tag.TAG_COMPOUND)) { palette.add(NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), (CompoundTag) value)); }
        long[] positions = tag.getLongArray("positions"); int[] states = tag.getIntArray("states");
        if (positions.length == 0 || positions.length != states.length || positions.length > 4_000_000) { throw new IllegalArgumentException("invalid blueprint writes"); }
        var writes = new ArrayList<StructurePlacer.Write>(positions.length);
        boolean grouped = tag.getInt("schema") == 3;
        var sections = new HashSet<Long>(); var used = new BitSet(4096); long previousSection = Long.MIN_VALUE;
        for (int i = 0; i < positions.length; i++) {
            var pos = BlockPos.of(positions[i]);
            if (pos.getX() < 0 || pos.getX() >= 512 || pos.getZ() < 0 || pos.getZ() >= 512 || pos.getY() < 24 || pos.getY() > 112) { throw new IllegalArgumentException("blueprint outside slot"); }
            if (grouped) {
                long section = net.minecraft.core.SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
                if (section != previousSection) {
                    if (!sections.add(section)) { throw new IllegalArgumentException("repeated cached section"); }
                    previousSection = section; used.clear();
                }
                int local = ((pos.getX() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getY() & 15);
                if (used.get(local)) { throw new IllegalArgumentException("duplicate cached position"); } used.set(local);
            }
            writes.add(new StructurePlacer.Write(pos, palette.get(states[i])));
        }
        return new Plan(layout, List.copyOf(writes), grouped);
    }
}
