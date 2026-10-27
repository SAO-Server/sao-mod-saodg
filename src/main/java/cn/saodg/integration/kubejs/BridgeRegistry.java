package cn.saodg.integration.kubejs;

import cn.saodg.api.*;
import cn.saodg.domain.reward.RewardOperation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.WeakHashMap;

/** Runtime services resolve the current registration, never a run's old JavaScript closure. */
public final class BridgeRegistry {
    private static final Map<MinecraftServer, State> STATES = new WeakHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong GENERATIONS = new java.util.concurrent.atomic.AtomicLong();
    static final class State {
        volatile long generation = GENERATIONS.incrementAndGet();
        volatile boolean reloading = true;
        volatile AdmissionPolicy admission;
        volatile RewardTransactionPort wallet;
        volatile ConfirmedFactSink facts;
        volatile QuestAudienceProvider audience;
    }
    private static synchronized State state(MinecraftServer server) { return STATES.computeIfAbsent(server, ignored -> new State()); }
    public static void beginReload(MinecraftServer server) {
        State state = state(server);
        synchronized (state) { state.reloading = true; state.generation = GENERATIONS.incrementAndGet(); state.admission = null; state.wallet = null; state.facts = null; state.audience = null; }
    }
    public static ScriptBridge bind(MinecraftServer server) { State state = state(server); return new ScriptBridge(server, state, state.generation); }
    public static synchronized void remove(MinecraftServer server) { STATES.remove(server); }
    public static Map<String, String> health(MinecraftServer server) {
        State state = state(server);
        return Map.of("generation", Long.toString(state.generation), "scripts", state.reloading ? "RELOADING_OR_NOT_BOUND" : "BOUND_UNVERIFIED",
                "admission", state.admission == null ? "UNAVAILABLE" : "BOUND_UNVERIFIED", "pack-wallet", state.wallet == null ? "UNAVAILABLE" : "BOUND_UNVERIFIED",
                "facts", state.facts == null ? "UNAVAILABLE" : "BOUND_UNVERIFIED", "quest-audience", state.audience == null ? "UNAVAILABLE" : "BOUND_UNVERIFIED");
    }
    public static String admission(MinecraftServer server, AdmissionPolicy.Request request, boolean required) {
        State state = state(server);
        synchronized (state) {
            if (state.reloading || state.admission == null) { return required ? "saodg.integration.scripts_not_ready" : ""; }
            String reason = state.admission.rejectReason(request);
            return reason == null ? "saodg.integration.admission_failed" : reason;
        }
    }
    public static boolean deliver(MinecraftServer server, cn.saodg.domain.reward.ConfirmedFact fact) throws Exception {
        State state = state(server);
        synchronized (state) { return !state.reloading && state.facts != null && state.facts.deliver(fact); }
    }
    public static boolean factsReady(MinecraftServer server) { State state = state(server); return !state.reloading && state.facts != null; }
    public static Map<String, String> factContext(MinecraftServer server, java.util.UUID player) {
        State state = state(server);
        synchronized (state) {
            if (state.reloading || state.audience == null) { return Map.of("ftb_audience", "unknown"); }
            try {
                String team = state.audience.team(player);
                if (team == null || team.isEmpty()) { return Map.of("ftb_audience", "unknown"); }
                return Map.of("ftb_team", java.util.UUID.fromString(team).toString(), "ftb_route", state.audience.route(), "ftb_audience", "frozen_at_completion");
            } catch (RuntimeException error) { return Map.of("ftb_audience", "unknown"); }
        }
    }
    public static RewardTransactionPort wallet(MinecraftServer server) {
        State state = state(server); var delegate = state.wallet; long generation = state.generation;
        if (state.reloading || delegate == null) { return null; }
        return new RewardTransactionPort() {
            private void current() {
                if (state.reloading || generation != state.generation || state.wallet != delegate) { throw new IllegalStateException("saodg.reward.adapter_unavailable"); }
            }
            @Override public String id() { synchronized (state) { current(); return delegate.id(); } }
            @Override public boolean supportsBoundMaterials() { synchronized (state) { current(); return delegate.supportsBoundMaterials(); } }
            @Override public Receipt receipt(ServerPlayer player, RewardOperation operation) { synchronized (state) { current(); return delegate.receipt(player, operation); } }
            @Override public boolean canReplayAbsentReceipt(ServerPlayer player, RewardOperation operation) throws Exception { synchronized (state) { current(); return delegate.canReplayAbsentReceipt(player, operation); } }
            @Override public Plan prepare(ServerPlayer player, RewardOperation operation) throws Exception {
                synchronized (state) { current(); var plan = delegate.prepare(player, operation); return () -> { synchronized (state) { current(); plan.apply(); } }; }
            }
            @Override public Confirmation saveAndConfirm(ServerPlayer player, RewardOperation operation) throws Exception { synchronized (state) { current(); return delegate.saveAndConfirm(player, operation); } }
        };
    }
    private BridgeRegistry() {}
}
