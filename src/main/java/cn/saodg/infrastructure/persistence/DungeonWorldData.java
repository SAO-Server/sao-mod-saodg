package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.UUID;

/** SavedData is a mirror; the verified journal is authoritative for critical transitions. */
public final class DungeonWorldData extends SavedData {
    public static final int SCHEMA = 5;
    private final ShardedNbtStore barrier;
    private CompoundTag state;
    private boolean healthy = true;

    public DungeonWorldData(MinecraftServer server) throws IOException {
        this(server.getWorldPath(LevelResource.ROOT).resolve("data"));
        server.overworld().getDataStorage().set("saodg_runtime", this);
    }

    DungeonWorldData(Path dataDirectory) throws IOException {
        barrier = new ShardedNbtStore(dataDirectory.resolve("saodg/state.nbt"), true);
        state = barrier.load();
        if (state == null) {
            if (java.nio.file.Files.exists(dataDirectory.resolve("saodg_runtime.dat"))
                    || java.nio.file.Files.exists(dataDirectory.resolve("saodg/state.nbt.tmp"))
                    || java.nio.file.Files.exists(dataDirectory.resolve("saodg/state.nbt.previous"))
                    || java.nio.file.Files.exists(dataDirectory.resolve("saodg/state-shards"))
                    || java.nio.file.Files.exists(dataDirectory.resolve("saodg/native_xp"))
                    || java.nio.file.Files.exists(dataDirectory.resolve("saodg/item_returns"))) {
                throw new IOException("authoritative journal missing while mirror/temporary/asset data exists; original files preserved");
            }
            state = new CompoundTag();
            state.putInt("schema_version", SCHEMA);
            state.putLong("revision", 0);
            for (String key : new String[] {"runs", "returns", "rewards", "slots", "outbox"}) { state.put(key, new ListTag()); }
            checkpoint();
        } else {
            validate(state);
            if (state.getInt("schema_version") == 1) {
                if (java.nio.file.Files.exists(dataDirectory.resolve("saodg/native_xp"))) {
                    throw new IOException("legacy world header with native XP files; restore a consistent backup cohort");
                }
                for (String section : new String[] {"runs", "prototype_results"}) {
                    for (Tag value : state.getList(section, Tag.TAG_COMPOUND)) {
                        var record = (CompoundTag) value;
                        if (record.contains("native_xp_reserved") || record.getList("managed_entities", Tag.TAG_COMPOUND).stream().anyMatch(entry -> ((CompoundTag) entry).contains("native_xp"))) {
                            throw new IOException("legacy world header contains newer native XP links; source preserved");
                        }
                    }
                }
                // The next verified runtime checkpoint upgrades the authoritative file before any XP outbox is created.
                state.putInt("schema_version", SCHEMA);
            }
            // Per-region stride defaults to 48 for old instances; only newly generated manifests use 49.
            state.putInt("schema_version", SCHEMA);
        }
    }

    public CompoundTag state() { return state; }
    public boolean healthy() { return healthy; }

    /** Only the timer may skip a write. Explicit barriers always advance the durable revision. */
    public boolean periodicCheckpoint() throws IOException {
        if (healthy && idle() && barrier.matchesPublished(state)) { return false; }
        checkpoint();
        return true;
    }

    private boolean idle() {
        if (!(state.get("runs") instanceof ListTag runs) || !runs.isEmpty()
                || !(state.get("returns") instanceof ListTag returns) || !returns.isEmpty()
                || !(state.get("slots") instanceof ListTag slots) || slots.size() != 4) { return false; }
        for (Tag value : slots) {
            if (!(value instanceof CompoundTag slot) || !"FREE".equals(slot.getString("state")) || slot.contains("run")) { return false; }
        }
        return true;
    }

    public void checkpoint() throws IOException {
        if (!healthy) { throw new IOException("journal is frozen after an unconfirmed write; restart/recover required"); }
        state.putLong("revision", Math.incrementExact(state.getLong("revision")));
        try {
            barrier.save(state);
            setDirty();
        } catch (IOException | RuntimeException error) {
            healthy = false;
            throw error;
        }
    }

    @Override
    public CompoundTag save(CompoundTag destination) {
        // SavedData is only an existence/revision mirror; the sharded journal remains authoritative.
        destination.putInt("schema_version", state.getInt("schema_version"));
        destination.putLong("revision", state.getLong("revision"));
        destination.putBoolean("authoritative_journal", true);
        return destination;
    }

    public static void validate(CompoundTag state) throws IOException {
        RunReviewCodec.validateLedger(state);
        if (!state.contains("schema_version", Tag.TAG_INT) || state.getInt("schema_version") < 1 || state.getInt("schema_version") > SCHEMA
                || !state.contains("revision", Tag.TAG_LONG) || state.getLong("revision") < 0) {
            throw new IOException("unknown/corrupt SAODG journal schema; original preserved");
        }
        if (state.contains("last_dimension_number") && (!state.contains("last_dimension_number", Tag.TAG_LONG)
                || state.getLong("last_dimension_number") < 0)) {
            throw new IOException("invalid SAODG dimension sequence");
        }
        for (String key : new String[] {"runs", "returns", "rewards", "slots", "outbox"}) {
            if (!state.contains(key, Tag.TAG_LIST)) { throw new IOException("missing journal section: " + key); }
            ListTag raw = (ListTag) state.get(key);
            if (!raw.isEmpty() && raw.getElementType() != Tag.TAG_COMPOUND) { throw new IOException("invalid journal section type: " + key); }
            ListTag entries = state.getList(key, Tag.TAG_COMPOUND);
            if (!key.equals("rewards") && !key.equals("outbox") && entries.size() > 10000) { throw new IOException("journal section capacity exceeded: " + key); }
            HashSet<UUID> ids = new HashSet<>();
            if (!key.equals("slots")) {
                for (Tag value : entries) {
                    CompoundTag entry = (CompoundTag) value;
                    if (!entry.hasUUID("id") || !ids.add(entry.getUUID("id"))) {
                        throw new IOException("missing/duplicate journal identity: " + key);
                    }
                }
            }
            if (key.equals("slots")) {
                if (!entries.isEmpty() && entries.size() != 4) { throw new IOException("incomplete slot table"); }
                HashSet<Integer> slotIds = new HashSet<>();
                for (Tag value : entries) {
                    CompoundTag entry = (CompoundTag) value;
                    if (!entry.contains("slot", Tag.TAG_INT) || entry.getInt("slot") < 0 || entry.getInt("slot") >= 4
                            || !slotIds.add(entry.getInt("slot")) || !entry.contains("state", Tag.TAG_STRING)) {
                        throw new IOException("invalid or duplicate slot record");
                    }
                }
            }
        }
        if (state.contains("prototype_results")) {
            if (!state.contains("prototype_results", Tag.TAG_LIST)) { throw new IOException("invalid prototype result ledger"); }
            ListTag results = (ListTag) state.get("prototype_results");
            if (!results.isEmpty() && results.getElementType() != Tag.TAG_COMPOUND) {
                throw new IOException("invalid prototype result list type/capacity");
            }
            HashSet<UUID> resultIds = new HashSet<>();
            for (Tag value : results) {
                CompoundTag result = (CompoundTag) value;
                if (!result.hasUUID("id") || !resultIds.add(result.getUUID("id")) || result.getInt("score") < 0
                        || result.getInt("score") > 300 || !result.getString("result_type").equals("prototype_completed")
                        || !(result.getString("reward_status").equals("NOT_IMPLEMENTED")
                        || (result.getBoolean("rewards_enabled") && result.getString("reward_status").equals("OFFERS_PREPARED")))) {
                    throw new IOException("corrupt prototype result record preserved");
                }
            }
            for (Tag value : state.getList("run_reviews", Tag.TAG_COMPOUND)) {
                if (resultIds.contains(((CompoundTag) value).getUUID("id"))) { throw new IOException("run cannot have both completion and non-success review"); }
            }
        }
    }
}
