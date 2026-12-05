package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.reward.RewardPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Immutable, verified history chunks published by one atomic manifest replacement. */
public final class ShardedNbtStore {
    private static final String FORMAT = "saodg:sharded_state_v1";
    private static final Set<String> SECTIONS = Set.of("rewards", "outbox", "prototype_results", "run_reviews");
    private static final int CHUNK_SIZE = 256;
    private final AtomicNbtStore manifest;
    private final Path directory;
    private final Set<String> verified = new HashSet<>();

    public ShardedNbtStore(Path path) {
        manifest = new AtomicNbtStore(path);
        directory = path.resolveSibling("state-shards");
    }

    public CompoundTag load() throws IOException {
        var root = manifest.load();
        if (root == null || !FORMAT.equals(root.getString("format"))) { return root; }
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

    public void save(CompoundTag state) throws IOException {
        var core = state.copy(); var sections = new CompoundTag();
        for (String key : SECTIONS) {
            if (!core.contains(key)) { continue; }
            if (!core.contains(key, Tag.TAG_LIST)) { throw new IOException("invalid history section " + key); }
            var rows = (ListTag) core.get(key);
            if (!rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND) { throw new IOException("invalid history entries " + key); }
            var refs = new ListTag();
            for (int from = 0; from < rows.size(); from += CHUNK_SIZE) {
                var entries = new ListTag();
                for (int i = from; i < Math.min(rows.size(), from + CHUNK_SIZE); i++) { entries.add(rows.get(i).copy()); }
                var shard = new CompoundTag(); shard.put("entries", entries);
                String hash = hash(shard); writeShard(hash, shard); refs.add(StringTag.valueOf(hash));
            }
            sections.put(key, refs); core.remove(key);
        }
        var root = new CompoundTag(); root.putString("format", FORMAT); root.put("state", core); root.put("sections", sections);
        manifest.save(root);
    }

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
