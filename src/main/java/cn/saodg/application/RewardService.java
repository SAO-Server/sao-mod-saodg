package cn.saodg.application;

import cn.saodg.api.ConfirmedFactSink;
import cn.saodg.api.RewardTransactionPort;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.reward.*;
import cn.saodg.domain.score.Score;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

/** Fixed offers, durable intent, one asset owner, verified receipt, then durable acknowledgement. */
public final class RewardService {
    @FunctionalInterface public interface Barrier { void save() throws Exception; }
    public enum Status { APPLIED, ALREADY_APPLIED, RETRY, REJECTED, UNCONFIRMED, CONFLICT }
    public record Result(Status status, String reason) {}
    public record Evidence(long presentTicks, int actions) {}
    public record Completion(UUID runId, String dungeon, String difficulty, String contentHash, int score, long elapsed, Map<UUID, Evidence> members, int circuitBonuses, int mathBonuses, RewardTuning tuning, int eventExperience) {
        public Completion(UUID runId, String dungeon, String difficulty, String contentHash, int score, long elapsed, Map<UUID, Evidence> members, int circuitBonuses, int mathBonuses, RewardTuning tuning) {
            this(runId, dungeon, difficulty, contentHash, score, elapsed, members, circuitBonuses, mathBonuses, tuning, 0);
        }
        public Completion(UUID runId, String dungeon, String difficulty, String contentHash, int score, long elapsed, Map<UUID, Evidence> members, int circuitBonuses, int mathBonuses) {
            this(runId, dungeon, difficulty, contentHash, score, elapsed, members, circuitBonuses, mathBonuses, RewardTuning.DEFAULT);
        }
        public Completion(UUID runId, String dungeon, String difficulty, String contentHash, int score, long elapsed, Map<UUID, Evidence> members, int circuitBonuses) {
            this(runId, dungeon, difficulty, contentHash, score, elapsed, members, circuitBonuses, 0);
        }
        public Completion(UUID runId, String dungeon, String difficulty, String contentHash, int score, long elapsed, Map<UUID, Evidence> members) {
            this(runId, dungeon, difficulty, contentHash, score, elapsed, members, 0);
        }
        public Completion {
            members = Map.copyOf(members);
            if (eventExperience < 0 || eventExperience > 3800000 || runId == null || tuning == null || score < 0 || score > 300 || elapsed < 0 || members.isEmpty() || members.size() > 4
                    || circuitBonuses < 0 || circuitBonuses > 36 || mathBonuses < 0 || mathBonuses > 72) { throw new IllegalArgumentException("invalid completion snapshot"); }
        }
    }
    private final MinecraftServer server;
    private final CompoundTag state;
    private final Barrier barrier;
    private final BooleanSupplier healthy;
    private final java.util.function.Supplier<RewardTransactionPort> assetResolver;
    private final RandomGenerator random;
    private record EncodedOperation(RewardOperation source, CompoundTag tag) {}
    private record EncodedFact(ConfirmedFact source, CompoundTag tag) {}
    private final Map<UUID, EncodedOperation> encodedOperations = new HashMap<>();
    private final Map<UUID, EncodedFact> encodedFacts = new HashMap<>();
    private final Map<UUID, RewardOperation> operations = new LinkedHashMap<>();
    private final Map<UUID, List<UUID>> offersByPlayer = new HashMap<>();
    private final Map<UUID, Set<UUID>> pendingByPlayer = new HashMap<>();
    private final Map<UUID, ConfirmedFact> facts = new LinkedHashMap<>();
    private final Set<UUID> pendingFacts = new LinkedHashSet<>();
    private final Set<UUID> inFlight = new HashSet<>();
    private final Set<UUID> durableIntents = new HashSet<>();
    private final Set<UUID> durableFacts = new HashSet<>();
    private final Set<UUID> recoveredApplications = new HashSet<>();
    private ConfirmedFactSink sink;
    private BooleanSupplier sinkAvailable = () -> true;
    private final Map<UUID, Long> retryFactsAfter = new HashMap<>();
    private java.util.function.Function<UUID, Map<String, String>> factContext = ignored -> Map.of();

    public RewardService(MinecraftServer server, CompoundTag state, Barrier barrier, BooleanSupplier healthy, RewardTransactionPort assets) throws IOException {
        this(server, state, barrier, healthy, assets, new SecureRandom());
    }
    public RewardService(MinecraftServer server, CompoundTag state, Barrier barrier, BooleanSupplier healthy, RewardTransactionPort assets, RandomGenerator random) throws IOException {
        this(server, state, barrier, healthy, () -> assets, random);
    }
    public RewardService(MinecraftServer server, CompoundTag state, Barrier barrier, BooleanSupplier healthy, java.util.function.Supplier<RewardTransactionPort> assets) throws IOException {
        this(server, state, barrier, healthy, assets, new SecureRandom());
    }
    public RewardService(MinecraftServer server, CompoundTag state, Barrier barrier, BooleanSupplier healthy, java.util.function.Supplier<RewardTransactionPort> assets, RandomGenerator random) throws IOException {
        this.server = server; this.state = state; this.barrier = barrier; this.healthy = healthy; this.assetResolver = assets; this.random = random;
        RewardCodec.requireList(state, "rewards"); RewardCodec.requireList(state, "outbox");
        Set<String> groups = new HashSet<>();
        for (Tag value : state.getList("rewards", Tag.TAG_COMPOUND)) {
            var operation = RewardCodec.operation((CompoundTag) value);
            if (operations.put(operation.id(), operation) != null || !groups.add(operation.runId() + ":" + operation.playerId() + ":" + operation.kind())) {
                throw new IOException("duplicate reward identity/group");
            }
            indexOffer(operation);
        }
        for (Tag value : state.getList("outbox", Tag.TAG_COMPOUND)) {
            var fact = RewardCodec.fact((CompoundTag) value);
            if (facts.put(fact.id(), fact) != null) { throw new IOException("duplicate outbox identity"); }
            if (!fact.acknowledged()) { pendingFacts.add(fact.id()); }
        }
        checkpointConfirmed();
        for (var operation : operations.values()) {
            if (operation.state() == RewardOperation.State.APPLIED_UNCONFIRMED) { recoveredApplications.add(operation.id()); }
            if (operation.state() == RewardOperation.State.APPLIED_UNCONFIRMED || operation.state() == RewardOperation.State.QUARANTINED) {
                AssetGuard.lock(server, operation.playerId(), operation.id());
            }
        }
    }
    public List<RewardOperation> offers(UUID player) {
        return offersByPlayer.getOrDefault(player, List.of()).stream().map(operations::get).toList();
    }
    public List<RewardOperation> hudOffers(UUID player, UUID currentRun) {
        return pendingByPlayer.getOrDefault(player, Set.of()).stream().map(operations::get)
                .filter(operation -> operation.state() != RewardOperation.State.CONFIRMED)
                .sorted(Comparator.comparing(operation -> !operation.runId().equals(currentRun))).limit(20).toList();
    }
    private void indexOffer(RewardOperation operation) {
        offersByPlayer.computeIfAbsent(operation.playerId(), ignored -> new ArrayList<>()).add(operation.id());
        if (operation.state() != RewardOperation.State.CONFIRMED) {
            pendingByPlayer.computeIfAbsent(operation.playerId(), ignored -> new LinkedHashSet<>()).add(operation.id());
        }
    }
    public RewardOperation operation(UUID id) { return operations.get(id); }
    public boolean hasActiveTransaction(UUID player) {
        return pendingByPlayer.getOrDefault(player, Set.of()).stream().map(operations::get)
                .anyMatch(operation -> operation.state() != RewardOperation.State.OFFERED && operation.state() != RewardOperation.State.CONFIRMED);
    }
    public boolean boundMaterialPortReady(String portId) {
        assertThread();
        try { var owner = assetResolver.get(); return owner != null && owner.id().equals(portId) && owner.supportsBoundMaterials(); }
        catch (RuntimeException error) { Saodg.LOGGER.debug("SAODG bound material port check failed for {}", portId, error); return false; }
    }
    public List<ConfirmedFact> facts() { return List.copyOf(facts.values()); }
    public void registerFactSink(ConfirmedFactSink sink) { assertThread(); this.sink = sink; }
    public void registerFactSink(ConfirmedFactSink sink, BooleanSupplier available) { assertThread(); this.sink = sink; this.sinkAvailable = available; }
    public void factContext(java.util.function.Function<UUID, Map<String, String>> provider) { assertThread(); factContext = provider; }

    /** Stage with a surrounding run-result checkpoint, or persist immediately for a standalone use case. */
    public void prepareCompletion(Completion completion, RewardProfile profile, boolean persist) throws Exception {
        assertThread();
        RewardTransactionPort owner = assetResolver.get();
        if (owner == null) { throw new IllegalStateException("saodg.reward.adapter_unavailable"); }
        prepareCompletionForPort(completion, profile, owner.id(), persist);
    }
    /** A running dungeon freezes its submitting port before entry; script reload cannot reroll or discard its offers. */
    public void prepareCompletionForPort(Completion completion, RewardProfile profile, String portId, boolean persist) throws Exception {
        assertThread();
        if (portId == null || !portId.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) { throw new IllegalArgumentException("invalid frozen reward owner"); }
        String identity = completion.runId() + "|" + completion.dungeon() + "|" + completion.difficulty() + "|"
                + completion.contentHash() + "|" + completion.score() + "|" + completion.elapsed() + "|" + profile.version() + "|"
                + completion.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
        // Preserve the fingerprint for historical clears without optional challenges.
        if (completion.circuitBonuses() > 0) { identity += "|circuit_bonuses=" + completion.circuitBonuses(); }
        if (completion.mathBonuses() > 0) { identity += "|math_bonuses=" + completion.mathBonuses(); }
        if (!completion.tuning().equals(RewardTuning.DEFAULT)) { identity += "|reward_tuning=" + completion.tuning().fingerprint(); }
        if (completion.eventExperience() > 0) { identity += "|event_xp=" + completion.eventExperience(); }
        String fingerprint = RewardPayload.sha256(identity + "|" + portId);
        String legacyFingerprint = RewardPayload.sha256(identity);
        var existing = facts.values().stream().filter(f -> f.runId().equals(completion.runId()) && f.type().equals("saodg:run_completed")).toList();
        if (!existing.isEmpty()) {
            if (existing.size() != completion.members().size() || existing.stream().anyMatch(f -> !fingerprint.equals(f.data().get("fingerprint"))
                    && !(portId.equals("saodg:native") && !f.data().containsKey("port") && legacyFingerprint.equals(f.data().get("fingerprint"))))) {
                throw new IllegalStateException("saodg.reward.conflict");
            }
            if (persist) { persist(); } return;
        }
        List<RewardOperation> planned = new ArrayList<>(); List<ConfirmedFact> plannedFacts = new ArrayList<>();
        for (var member : completion.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            boolean eligible = Score.eligible(member.getValue().presentTicks(), completion.elapsed(), member.getValue().actions());
            if (eligible) {
                RewardPayload base = profile.base(completion.difficulty(), completion.score(), random, member.getKey(), completion.circuitBonuses(), completion.mathBonuses(), completion.tuning());
                if (completion.eventExperience() > 0) { base = new RewardPayload(base.version(), base.choice(), base.items(), base.dungeonXp() + completion.eventExperience(), base.kolDelta()); }
                planned.add(new RewardOperation(UUID.randomUUID(), completion.runId(), member.getKey(), RewardOperation.Kind.BASE,
                        Map.of("base", base), RewardOperation.State.OFFERED, "", 0, portId));
                planned.add(new RewardOperation(UUID.randomUUID(), completion.runId(), member.getKey(), RewardOperation.Kind.CHEST,
                        profile.chests(completion.difficulty(), completion.score(), random, member.getKey()), RewardOperation.State.OFFERED, "", 0, portId));
            }
            Map<String, String> details = new LinkedHashMap<>(Map.of(
                    "fingerprint", fingerprint, "dungeon", completion.dungeon(), "difficulty", completion.difficulty(), "eligible", Boolean.toString(eligible),
                    "reward_version", profile.version(), "score", Integer.toString(completion.score()), "port", portId));
            for (var value : factContext.apply(member.getKey()).entrySet()) {
                if (Set.of("ftb_team", "ftb_route", "ftb_audience").contains(value.getKey())) { details.put(value.getKey(), value.getValue()); }
            }
            plannedFacts.add(new ConfirmedFact(UUID.randomUUID(), "saodg:run_completed", completion.runId(), member.getKey(), details, false, 0));
        }
        planned.forEach(o -> { operations.put(o.id(), o); indexOffer(o); });
        plannedFacts.forEach(f -> { facts.put(f.id(), f); pendingFacts.add(f.id()); });
        if (persist) { persist(); }
    }
    public void ensureRunCapacity(int newMembers, int activeReservedMembers) throws IOException {
        assertThread();
        long outstanding = pendingByPlayer.values().stream().mapToLong(Set::size).sum();
        if (!canReserve(outstanding, pendingFacts.size(), newMembers, activeReservedMembers, sink != null)) {
            throw new IOException("saodg.reward.history_capacity");
        }
    }
    static boolean canReserve(long outstanding, long pendingFacts, int newMembers, int activeReservedMembers, boolean hasSink) {
        if (outstanding < 0 || pendingFacts < 0 || newMembers < 0 || activeReservedMembers < 0) { return false; }
        long reserve = (long) newMembers + activeReservedMembers;
        return outstanding + reserve * 2 <= 10000
                && (!hasSink || pendingFacts + outstanding + reserve * 3 <= 10000);
    }

    public Result claim(ServerPlayer player, UUID operationId, String choice, long revision) {
        assertThread();
        RewardOperation original = operations.get(operationId);
        if (original == null || !original.playerId().equals(player.getUUID()) || player.server != server
                || server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive()) { return rejected("saodg.reward.not_owner"); }
        if (original.state() == RewardOperation.State.QUARANTINED) { return new Result(Status.CONFLICT, "saodg.reward.conflict"); }
        if (!healthy.getAsBoolean()) { return new Result(Status.RETRY, "saodg.reward.journal_unavailable"); }
        RewardTransactionPort assets;
        try {
            assets = assetResolver.get();
            if (assets == null || !original.transactionPort().equals(assets.id())) { return new Result(Status.RETRY, "saodg.reward.adapter_unavailable"); }
        } catch (RuntimeException error) {
            Saodg.LOGGER.warn("SAODG reward adapter resolution failed for operation {}", operationId, error);
            return new Result(Status.RETRY, "saodg.reward.adapter_unavailable");
        }
        if (AssetGuard.writing(player) || !inFlight.add(player.getUUID())) { return rejected("saodg.reward.busy"); }
        RewardOperation selected;
        try { selected = original.select(choice, revision); }
        catch (RuntimeException error) {
            Saodg.LOGGER.debug("SAODG reward selection conflict for operation {} choice {}", operationId, choice, error);
            inFlight.remove(player.getUUID()); return rejected("saodg.reward.selection_conflict");
        }
        UUID otherLock = AssetGuard.owner(server, player.getUUID());
        if (otherLock != null && !otherLock.equals(operationId)) { inFlight.remove(player.getUUID()); return rejected("saodg.reward.busy"); }
        boolean applied = false, observedReceipt = false, leaseTaken = false;
        try {
            var external = cn.saodg.integration.kubejs.BridgeRegistry.externalAssets(player);
            AssetGuard.lock(server, player.getUUID(), operationId); leaseTaken = true;
            var receipt = assets.receipt(player, selected);
            observedReceipt = receipt == RewardTransactionPort.Receipt.MATCH;
            if (receipt == null) { return new Result(Status.RETRY, "saodg.reward.adapter_unavailable"); }
            if (receipt == RewardTransactionPort.Receipt.CONFLICT) { return quarantine(player, selected); }
            if (receipt == RewardTransactionPort.Receipt.NONE && selected.payload().hasBoundMaterials() && !assets.supportsBoundMaterials()) { return new Result(Status.RETRY, "saodg.reward.binding_port_unavailable"); }
            if (selected.state() == RewardOperation.State.CONFIRMED) {
                if (receipt != RewardTransactionPort.Receipt.MATCH) { return quarantine(player, selected); }
                AssetGuard.unlock(server, player.getUUID(), operationId); return new Result(Status.ALREADY_APPLIED, "saodg.reward.already_applied");
            }
            if (receipt == RewardTransactionPort.Receipt.NONE && selected.state() == RewardOperation.State.APPLIED_UNCONFIRMED) {
                if (!recoveredApplications.contains(operationId) || !assets.canReplayAbsentReceipt(player, selected)) { return quarantine(player, selected); }
                selected = new RewardOperation(selected.id(), selected.runId(), selected.playerId(), selected.kind(), selected.choices(),
                        RewardOperation.State.INTENT, selected.selected(), Math.incrementExact(selected.revision()), selected.transactionPort());
                operations.put(operationId, selected);
            }
            RewardTransactionPort.Plan plan = null;
            if (receipt == RewardTransactionPort.Receipt.NONE) {
                try { plan = assets.prepare(player, selected); }
                catch (Exception error) {
                    Saodg.LOGGER.debug("SAODG reward preparation rejected for operation {}", operationId, error);
                    return rejected(reason(error, "saodg.reward.rejected"));
                }
                if (plan == null) { return rejected("saodg.reward.adapter_unavailable"); }
                if (player.isUsingItem()) { return rejected("saodg.reward.finish_item_use"); }
            }
            external.run();
            AssetGuard.lock(server, player.getUUID(), operationId);
            if (original.state() == RewardOperation.State.OFFERED || !durableIntents.contains(operationId)) {
                operations.put(operationId, selected);
                try { persist(); }
                catch (Exception error) {
                    AssetGuard.unlock(server, player.getUUID(), operationId);
                    Saodg.LOGGER.error("SAODG reward intent unconfirmed: {}", operationId, error);
                    return new Result(Status.RETRY, "saodg.reward.journal_unavailable");
                }
            }
            if (plan != null) {
                external.run();
                recoveredApplications.remove(operationId);
                selected = selected.advance(RewardOperation.State.APPLIED_UNCONFIRMED); operations.put(operationId, selected);
                plan.apply(); applied = true;
            }
            external.run();
            var confirmed = assets.saveAndConfirm(player, selected);
            if (confirmed == RewardTransactionPort.Confirmation.CONFLICT) { return quarantine(player, selected); }
            if (confirmed != RewardTransactionPort.Confirmation.CONFIRMED) { return new Result(Status.UNCONFIRMED, "saodg.reward.unconfirmed"); }
            external.run();
            RewardOperation previous = selected;
            boolean hasFact = facts.values().stream().anyMatch(f -> f.type().equals("saodg:reward_committed") && operationId.toString().equals(f.data().get("operation")));
            if (!hasFact) {
                ConfirmedFact fact = new ConfirmedFact(UUID.randomUUID(), "saodg:reward_committed", selected.runId(), selected.playerId(),
                        Map.of("operation", operationId.toString(), "hash", selected.payload().hash(), "choice", selected.selected(), "port", assets.id()), false, 0);
                facts.put(fact.id(), fact); pendingFacts.add(fact.id());
            }
            try { operations.put(operationId, selected.advance(RewardOperation.State.CONFIRMED)); persist(); }
            catch (Exception error) {
                operations.put(operationId, previous);
                Saodg.LOGGER.error("SAODG reward world acknowledgement unconfirmed: {}", operationId, error);
                return new Result(Status.UNCONFIRMED, "saodg.reward.unconfirmed");
            }
            var pending = pendingByPlayer.get(player.getUUID());
            if (pending != null && pending.remove(operationId) && pending.isEmpty()) { pendingByPlayer.remove(player.getUUID()); }
            AssetGuard.unlock(server, player.getUUID(), operationId); player.inventoryMenu.broadcastFullState();
            if (applied) { cn.saodg.platform.forge.DungeonSounds.personal(player, cn.saodg.platform.forge.DungeonSounds.Cue.REWARD_CLAIM); }
            return new Result(applied ? Status.APPLIED : Status.ALREADY_APPLIED, applied ? "saodg.reward.applied" : "saodg.reward.already_applied");
        } catch (Exception error) {
            if (error.getMessage() != null && error.getMessage().startsWith("saodg.external_assets.")) { return new Result(Status.RETRY, error.getMessage()); }
            Saodg.LOGGER.error("SAODG reward application pending confirmation: {}", operationId, error);
            return new Result(Status.UNCONFIRMED, "saodg.reward.unconfirmed");
        } finally {
            if (leaseTaken && !observedReceipt && !applied && operations.get(operationId).state() == RewardOperation.State.OFFERED) { AssetGuard.unlock(server, player.getUUID(), operationId); }
            inFlight.remove(player.getUUID());
        }
    }

    private Result quarantine(ServerPlayer player, RewardOperation operation) {
        AssetGuard.lock(server, player.getUUID(), operation.id());
        operations.put(operation.id(), operation.advance(RewardOperation.State.QUARANTINED));
        if (operation.state() == RewardOperation.State.CONFIRMED) {
            // Reinsert at the original position if a previously confirmed receipt now conflicts.
            UUID member = operation.playerId();
            Set<UUID> pending = new LinkedHashSet<>();
            for (UUID id : offersByPlayer.get(member)) {
                if (operations.get(id).state() != RewardOperation.State.CONFIRMED) { pending.add(id); }
            }
            pendingByPlayer.put(member, pending);
        }
        try { persist(); } catch (Exception error) { Saodg.LOGGER.error("SAODG conflicting reward frozen: {}", operation.id(), error); }
        return new Result(Status.CONFLICT, "saodg.reward.conflict");
    }
    public void reconcile(ServerPlayer player) {
        assertThread();
        for (UUID id : List.copyOf(pendingByPlayer.getOrDefault(player.getUUID(), Set.of()))) {
            RewardOperation operation = operations.get(id);
            if (operation.state() != RewardOperation.State.OFFERED && operation.state() != RewardOperation.State.CONFIRMED
                    && operation.state() != RewardOperation.State.QUARANTINED) { claim(player, operation.id(), operation.selected(), operation.revision()); }
        }
    }
    public void tick() {
        if (server.getTickCount() % 100 != 0 || !healthy.getAsBoolean()) { return; }
        for (var player : server.getPlayerList().getPlayers()) {
            if (AssetGuard.owner(server, player.getUUID()) != null) { reconcile(player); }
        }
        deliverPendingFacts();
    }
    public void deliverPendingFacts() {
        assertThread();
        if (sink == null || !sinkAvailable.getAsBoolean() || !healthy.getAsBoolean()) { return; }
        int limit = 8;
        for (UUID id : List.copyOf(pendingFacts)) {
            ConfirmedFact fact = facts.get(id);
            if (limit == 0) { break; }
            if (!durableFacts.contains(fact.id()) || retryFactsAfter.getOrDefault(fact.id(), 0L) > server.getTickCount()) { continue; }
            limit--;
            try {
                boolean ack = sink.deliver(fact); facts.put(fact.id(), fact.attempted(ack)); persist();
                if (ack) { pendingFacts.remove(fact.id()); retryFactsAfter.remove(fact.id()); }
                else { retryFactsAfter.put(fact.id(), server.getTickCount() + Math.min(6000L, 100L << Math.min(6, fact.attempts()))); }
            } catch (Exception error) {
                facts.put(fact.id(), fact.attempted(false)); retryFactsAfter.put(fact.id(), server.getTickCount() + Math.min(6000L, 100L << Math.min(6, fact.attempts())));
                Saodg.LOGGER.warn("SAODG outbox delivery remains pending: {}", fact.id(), error);
            }
        }
    }
    public void writeLedger() {
        ListTag saved = new ListTag(); operations.values().forEach(o -> {
            var encoded = encodedOperations.get(o.id());
            if (encoded == null || encoded.source() != o) { encoded = new EncodedOperation(o, RewardCodec.operation(o)); encodedOperations.put(o.id(), encoded); }
            saved.add(encoded.tag());
        }); state.put("rewards", saved);
        ListTag outbox = new ListTag(); facts.values().forEach(f -> {
            var encoded = encodedFacts.get(f.id());
            if (encoded == null || encoded.source() != f) { encoded = new EncodedFact(f, RewardCodec.fact(f)); encodedFacts.put(f.id(), encoded); }
            outbox.add(encoded.tag());
        }); state.put("outbox", outbox);
    }
    public void checkpointConfirmed() {
        operations.values().stream().filter(o -> o.state() != RewardOperation.State.OFFERED).forEach(o -> durableIntents.add(o.id()));
        durableFacts.addAll(facts.keySet());
    }
    private void persist() throws Exception { writeLedger(); barrier.save(); checkpointConfirmed(); }
    private void assertThread() { if (!server.isSameThread()) { throw new IllegalStateException("reward service is server-thread only"); } }
    private static String reason(Exception error, String fallback) { return error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : fallback; }
    private static Result rejected(String reason) { return new Result(Status.REJECTED, reason); }
}
