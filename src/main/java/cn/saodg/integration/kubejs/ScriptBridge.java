package cn.saodg.integration.kubejs;

import cn.saodg.api.*;
import cn.saodg.application.InstanceService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/** Rhino-visible facade; query results are copies and never expose runtime maps or inventories. */
public final class ScriptBridge {
    public static final int API_VERSION = 1;
    private MinecraftServer server;
    private final java.util.function.Supplier<MinecraftServer> deferredServer;
    private final BridgeRegistry.State state;
    private final long generation;
    private final java.util.Set<String> warned = new java.util.HashSet<>();
    ScriptBridge(MinecraftServer server, BridgeRegistry.State state, long generation) { this(server, state, generation, null); }
    ScriptBridge(MinecraftServer server, BridgeRegistry.State state, long generation, java.util.function.Supplier<MinecraftServer> deferredServer) { this.server = server; this.state = state; this.generation = generation; this.deferredServer = deferredServer; }
    void invalidateBinding() { synchronized (state) { state.beginReload(); } }
    private void current() {
        if (server == null) {
            var available = deferredServer == null ? null : deferredServer.get();
            if (available == null || !available.isSameThread() || state.generation != generation) { throw new IllegalStateException("saodg.integration.stale_binding"); }
            BridgeRegistry.attachDeferred(available, state); server = available;
        }
        if (!server.isSameThread() || state.generation != generation) { throw new IllegalStateException("saodg.integration.stale_binding"); }
    }
    public int apiVersion() { return API_VERSION; }
    public long generation() { return generation; }
    public void admission(AdmissionPolicy policy) { synchronized (state) { current(); state.admission = policy; } }
    public void externalAssets(ExternalAssetFence fence) {
        synchronized (state) { current(); state.externalAssets = java.util.Objects.requireNonNull(fence); state.externalAssetsExpected = true; }
    }
    /** A wallet-only declaration still cannot hide known market code, journals or this player's retained receipts. */
    public boolean legacyWalletOnlyScope(Object value) {
        current(); var entity = entity(value);
        return entity instanceof net.minecraft.server.level.ServerPlayer player && player.server == server
                && server.getPlayerList().getPlayer(player.getUUID()) == player
                && LegacyWalletAssetScope.available(net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get())
                && !ExternalAssetHistory.required(player);
    }
    public void wallet(RewardTransactionPort port) {
        current();
        if (port == null || port.id() == null || !port.id().matches("[a-z0-9_.-]+:[a-z0-9_/.-]+") || port.id().equals("saodg:native")) {
            throw new IllegalArgumentException("wallet adapter must have its own stable id");
        }
        synchronized (state) { current(); state.wallet = port; state.externalAssetsExpected = true; }
    }
    public RewardTransactionPort walletAccess(String id, java.util.function.ToLongFunction<net.minecraft.server.level.ServerPlayer> balance,
            java.util.function.LongSupplier maximum, PackWalletTransactionPort.Writer writer,
            java.util.function.ToLongFunction<CompoundTag> diskBalance, java.util.function.Consumer<net.minecraft.server.level.ServerPlayer> save) {
        current();
        var nativeFiles = cn.saodg.infrastructure.persistence.PlayerSaveBarrier.nativeFiles(server);
        var barrier = new cn.saodg.infrastructure.persistence.PlayerSaveBarrier() {
            @Override public void save(net.minecraft.server.level.ServerPlayer player) { current(); save.accept(player); }
            @Override public CompoundTag read(UUID player) throws Exception { current(); return nativeFiles.read(player); }
        };
        RewardTransactionPort port = new PackWalletTransactionPort(barrier, new PackWalletTransactionPort.WalletAccess() {
            @Override public String id() { current(); return id; }
            @Override public long balance(net.minecraft.server.level.ServerPlayer player) { current(); return balance.applyAsLong(player); }
            @Override public long maximum() { current(); return maximum.getAsLong(); }
            @Override public long diskBalance(CompoundTag file) { current(); return diskBalance.applyAsLong(file); }
            @Override public void apply(net.minecraft.server.level.ServerPlayer player, java.util.List<net.minecraft.world.item.ItemStack> main, CompoundTag dungeon, long before, long after) throws Exception {
                // Rhino cannot reflect on JDK 17's package-private ImmutableCollections$ListN implementation.
                current(); writer.apply(player, new java.util.ArrayList<>(main), dungeon, before, after);
            }
        });
        wallet(port); return port;
    }
    public void facts(ConfirmedFactSink receiver) { synchronized (state) { current(); state.facts = receiver; } }
    public void questAudience(QuestAudienceProvider provider) { synchronized (state) { current(); state.audience = provider; } }
    public cn.saodg.integration.ftb.FtbQuestReceiver connectFtb(String json) {
        current();
        try {
            var receiver = cn.saodg.integration.ftb.FtbQuestReceiver.create(server, json, this::current);
            if (receiver != null) { questAudience(receiver); facts(receiver); }
            return receiver;
        } catch (Exception | LinkageError error) {
            if (warned.add(String.valueOf(error.getMessage()))) { cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG FTB receiver remains unavailable", error); }
            return null;
        }
    }
    public void finish() { synchronized (state) { current(); state.reloading = false; } }
    public boolean isManaged(Object value) { current(); Entity entity = entity(value); return entity != null && SaodgApi.isManaged(entity); }
    public boolean countsForLegacyKills(Object value) { current(); Entity entity = entity(value); return entity == null || SaodgApi.countsForLegacyKills(entity); }
    public boolean isBoundMaterial(Object value) { current(); var stack = item(value); return stack != null && SaodgApi.isBoundMaterial(stack); }
    public boolean mayUseBoundMaterial(Object source, Object value) {
        current(); var actor = entity(source); var stack = item(value);
        return actor instanceof net.minecraft.server.level.ServerPlayer player && stack != null && SaodgApi.mayUseBoundMaterial(player, stack);
    }
    public boolean canSupport(Object source, Object target) {
        current(); Entity from = entity(source), to = entity(target); return from != null && to != null && SaodgApi.canSupport(from, to);
    }
    public boolean canHarm(Object source, Object target) {
        current(); Entity from = entity(source), to = entity(target); return from != null && to != null && SaodgApi.canHarm(from, to);
    }
    public boolean canCast(Object source) { current(); Entity from = entity(source); return from != null && SaodgApi.canCast(from); }
    public CompoundTag profile(String uuid) {
        current(); var service = InstanceService.find(server);
        if (service == null) { CompoundTag result = new CompoundTag(); result.putString("status", "NOT_READY"); return result; }
        return service.profiles().profileTag(UUID.fromString(uuid));
    }
    public CompoundTag party(String uuid) {
        current(); CompoundTag tag = new CompoundTag(); var service = InstanceService.find(server);
        if (service == null) { tag.putString("status", "NOT_READY"); return tag; }
        var result = service.profiles().party(UUID.fromString(uuid)); tag.putString("status", result.status().name());
        if (result.known()) {
            tag.putString("social_id", result.value().socialId()); tag.putBoolean("leader_known", false); tag.putInt("unresolved_members", result.value().unresolvedMembers());
            var members = new net.minecraft.nbt.ListTag(); result.value().onlineMembers().forEach(id -> members.add(net.minecraft.nbt.StringTag.valueOf(id.toString()))); tag.put("online_members", members);
        }
        return tag;
    }
    public CompoundTag member(String uuid) {
        current(); CompoundTag tag = new CompoundTag(); var service = InstanceService.find(server);
        var run = service == null ? null : service.runForPlayer(UUID.fromString(uuid));
        if (run == null) { tag.putString("status", "NONE"); return tag; }
        tag.putString("status", run.record.phase.name()); tag.putUUID("run", run.record.id); tag.putLong("revision", run.record.revision);
        tag.putBoolean("eliminated", run.record.eliminated.contains(UUID.fromString(uuid))); tag.putBoolean("legacy_kill_objectives", run.record.legacyKillObjectives); return tag;
    }
    public void open(String uuid) {
        current(); var player = server.getPlayerList().getPlayer(UUID.fromString(uuid));
        if (player != null) { InstanceService.require(server).ui().open(player); }
    }
    private static Entity entity(Object value) {
        if (value instanceof Entity entity) { return entity; }
        if (value == null) { return null; }
        try { Object result = value.getClass().getMethod("getMinecraftEntity").invoke(value); return result instanceof Entity entity ? entity : null; }
        catch (ReflectiveOperationException error) { return null; }
    }
    private static net.minecraft.world.item.ItemStack item(Object value) {
        if (value instanceof net.minecraft.world.item.ItemStack stack) { return stack; }
        if (value == null) { return null; }
        for (String method : new String[] {"getItemStack", "getMinecraftItemStack"}) {
            try { Object result = value.getClass().getMethod(method).invoke(value); if (result instanceof net.minecraft.world.item.ItemStack stack) { return stack; } }
            catch (ReflectiveOperationException ignored) {}
        }
        return null;
    }
}
