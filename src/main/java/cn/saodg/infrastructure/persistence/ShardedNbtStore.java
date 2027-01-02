package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.reward.RewardPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** Immutable, verified history chunks published by one atomic manifest replacement. */
public final class ShardedNbtStore {
    private static final String FORMAT = "saodg:sharded_state_v1";
    private static final Set<String> SECTIONS = Set.of("rewards", "outbox", "prototype_results", "run_reviews", "received");
    private static final int CHUNK_SIZE = 256;
    private final AtomicNbtStore manifest;
    private final AtomicNbtStore previousManifest;
    private final Path directory;
    private final Set<String> verified = new HashSet<>();
    private final boolean immutableRows;
    private final Map<String, List<CachedChunk>> chunks = new HashMap<>();
    private long fingerprints;
    private CompoundTag published, previous;
    private boolean initialized;
    private boolean checkpointVerified;
    private final Set<String> reclaim = new LinkedHashSet<>();
    private record CachedChunk(List<Tag> rows, String hash) {
        boolean matches(ListTag current, int from, int end) {
            if (rows.size() != end - from) { return false; }
            for (int i = from; i < end; i++) {
                if (rows.get(i - from) != current.get(i)) { return false; }
            }
            return true;
        }
    }


    public ShardedNbtStore(Path path) { this(path, false); }

    /** Only use this when published history rows are replaced rather than mutated in place. */
    public ShardedNbtStore(Path path, boolean immutableRows) {
        this.immutableRows = immutableRows;
        manifest = new AtomicNbtStore(path);
        previousManifest = new AtomicNbtStore(path.resolveSibling(path.getFileName() + ".previous"));
        String name = path.getFileName().toString();
        directory = path.resolveSibling((name.endsWith(".nbt") ? name.substring(0, name.length() - 4) : name) + "-shards");
    }

    public CompoundTag load() throws IOException {
        initialize(); var root = published;
        if (root == null || !FORMAT.equals(root.getString("format"))) { return root == null ? null : root.copy(); }
        if (!root.getAllKeys().equals(Set.of("format", "state", "sections"))
                || !root.contains("state", Tag.TAG_COMPOUND) || !root.contains("sections", Tag.TAG_COMPOUND)) {
            throw new IOException("invalid sharded state manifest");
        }
        var state = root.getCompound("state").copy(); var sections = root.getCompound("sections");
        if (!SECTIONS.containsAll(sections.getAllKeys())) { throw new IOException("unknown sharded section"); }
        for (String key : sections.getAllKeys()) {
            if (state.contains(key) || !sections.contains(key, Tag.TAG_LIST)) { throw new IOException("invalid sharded section"); }
            var refs = (ListTag) sections.get(key);
            if (!refs.isEmpty() && refs.getElementType() != Tag.TAG_STRING) { throw new IOException("invalid shard references"); }
            var rows = new ListTag();
            for (Tag ref : refs) {
                String hash = ref.getAsString(); var shard = readShard(hash);
                var part = (ListTag) shard.get("entries");
                for (Tag value : part) { rows.add(value.copy()); }
            }
            state.put(key, rows);
        }
        return state;
    }

    /** Compare against the last verified manifest without retaining a second copy of the history. */
    boolean matchesPublished(CompoundTag state) {
        if (!immutableRows || !checkpointVerified || previous == null || !reclaim.isEmpty()) { return false; }
        var core = published.getCompound("state");
        var sections = published.getCompound("sections");
        // Rotate once after changing history so obsolete shards can be reclaimed.
        if (!sections.equals(previous.getCompound("sections")) || state.size() != core.size() + sections.size()) { return false; }
        for (String key : core.getAllKeys()) {
            if (!core.get(key).equals(state.get(key))) { return false; }
        }
        // History uses the same replace-only row contract as save(); any replacement forces a write.
        for (String key : sections.getAllKeys()) {
            var cached = chunks.get(key);
            if (cached == null || !(state.get(key) instanceof ListTag rows)
                    || cached.size() != (rows.size() + CHUNK_SIZE - 1) / CHUNK_SIZE) { return false; }
            for (int from = 0; from < rows.size(); from += CHUNK_SIZE) {
                if (!cached.get(from / CHUNK_SIZE).matches(rows, from, Math.min(rows.size(), from + CHUNK_SIZE))) { return false; }
            }
        }
        return manifest.isPresent() && previousManifest.isPresent();
    }

    public void save(CompoundTag state) throws IOException {
        checkpointVerified = false;
        initialize();
        var core = new CompoundTag(); var sections = new CompoundTag();
        for (String key : state.getAllKeys()) {
            if (!SECTIONS.contains(key)) { core.put(key, state.get(key).copy()); }
        }
        for (String key : SECTIONS) {
            if (!state.contains(key)) { continue; }
            if (!state.contains(key, Tag.TAG_LIST)) { throw new IOException("invalid history section " + key); }
            var rows = (ListTag) state.get(key);
            if (!rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND) { throw new IOException("invalid history entries " + key); }
            var refs = new ListTag(); var next = new ArrayList<CachedChunk>();
            var previous = chunks.getOrDefault(key, List.of());
            for (int from = 0; from < rows.size(); from += CHUNK_SIZE) {
                int end = Math.min(rows.size(), from + CHUNK_SIZE); int index = from / CHUNK_SIZE;
                CachedChunk cached = immutableRows && index < previous.size() ? previous.get(index) : null;
                if (cached == null || !cached.matches(rows, from, end)) {
                    var entries = new ListTag(); var identities = new ArrayList<Tag>();
                    for (int i = from; i < end; i++) { identities.add(rows.get(i)); entries.add(rows.get(i).copy()); }
                    var shard = new CompoundTag(); shard.put("entries", entries);
                    fingerprints++; String hash = hash(shard); writeShard(hash, shard);
                    cached = new CachedChunk(List.copyOf(identities), hash);
                }
                refs.add(StringTag.valueOf(cached.hash())); next.add(cached);
            }
            if (immutableRows) { chunks.put(key, next); }
            sections.put(key, refs);
        }
        var root = new CompoundTag(); root.putString("format", FORMAT); root.put("state", core); root.put("sections", sections);
        // The previous generation is durable before publication; unreferenced chunks are never
        // removed until both current and previous manifests are known to be durable.
        if (published != null) { previousManifest.save(published); }
        manifest.save(root);
        var obsolete = previous; previous = published; published = root;
        var candidates = references(obsolete);
        candidates.removeAll(references(published)); candidates.removeAll(references(previous));
        reclaim.addAll(candidates);
        reclaimUnreferenced();
        checkpointVerified = true;
    }

    private void initialize() throws IOException {
        if (initialized) { return; }
        published = manifest.load(); previous = previousManifest.load();
        // A corrupt previous manifest is retained, not silently overwritten.
        references(previous); initialized = true;
    }

    private Set<String> references(CompoundTag root) throws IOException {
        var result = new HashSet<String>();
        if (root == null || !FORMAT.equals(root.getString("format"))) { return result; }
        if (!root.getAllKeys().equals(Set.of("format", "state", "sections")) || !root.contains("state", Tag.TAG_COMPOUND)
                || !root.contains("sections", Tag.TAG_COMPOUND)) { throw new IOException("invalid sharded state manifest"); }
        var sections = root.getCompound("sections");
        if (!SECTIONS.containsAll(sections.getAllKeys())) { throw new IOException("unknown sharded section"); }
        for (String key : sections.getAllKeys()) {
            if (!sections.contains(key, Tag.TAG_LIST)) { throw new IOException("invalid shard references"); }
            var refs = (ListTag) sections.get(key);
            if (!refs.isEmpty() && refs.getElementType() != Tag.TAG_STRING) { throw new IOException("invalid shard references"); }
            for (Tag ref : refs) { String hash = ref.getAsString(); shardPath(hash); result.add(hash); }
        }
        return result;
    }

    private void reclaimUnreferenced() {
        try {
            var protectedHashes = references(published); protectedHashes.addAll(references(previous));
            reclaim.removeAll(protectedHashes);
            var iterator = reclaim.iterator(); int budget = 16;
            while (iterator.hasNext() && budget-- > 0) {
                String hash = iterator.next();
                Path path = shardPath(hash);
                if (!Files.isSymbolicLink(directory) && !Files.isSymbolicLink(path)) { Files.deleteIfExists(path); }
                verified.remove(hash); iterator.remove();
            }
        } catch (IOException | SecurityException error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG state shard reclaim skipped on cleanup error", error);
        }
    }

    long fingerprintCount() { return fingerprints; }

    private CompoundTag readShard(String hash) throws IOException {
        Path path = shardPath(hash);
        if (Files.isSymbolicLink(directory) || Files.isSymbolicLink(path) || !Files.isRegularFile(path)) { throw new IOException("missing or unsafe state shard"); }
        var shard = new AtomicNbtStore(path).load();
        if (shard == null || !shard.getAllKeys().equals(Set.of("entries")) || !shard.contains("entries", Tag.TAG_LIST)) { throw new IOException("invalid state shard"); }
        var entries = (ListTag) shard.get("entries");
        if (entries.isEmpty() || entries.size() > CHUNK_SIZE || entries.getElementType() != Tag.TAG_COMPOUND || !hash.equals(hash(shard))) { throw new IOException("corrupt state shard"); }
        verified.add(hash); return shard;
    }

    private void writeShard(String hash, CompoundTag shard) throws IOException {
        Path path = shardPath(hash);
        if (Files.isSymbolicLink(directory) || Files.isSymbolicLink(path)) { throw new IOException("unsafe state shard path"); }
        if (verified.contains(hash)) { return; }
        if (Files.exists(path)) {
            if (!shard.equals(readShard(hash))) { throw new IOException("conflicting state shard"); }
        } else {
            new AtomicNbtStore(path).save(shard); verified.add(hash);
        }
    }
    private Path shardPath(String hash) throws IOException {
        if (!hash.matches("[0-9a-f]{64}")) { throw new IOException("invalid state shard identity"); }
        return directory.resolve(hash + ".nbt");
    }
    private static String hash(CompoundTag shard) { return RewardPayload.sha256(RewardCodec.canonical(shard)); }
}
