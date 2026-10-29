package cn.saodg.packtest;

import cn.saodg.api.CompanionPort;
import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.integration.sao.SaoCompanions;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.SaodgConfig;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Explicit private two-process checkpoint: preserve an actual active native deployment, then recover it. */
final class NativePetRestartProbe {
    private static final UUID QUARANTINE = UUID.fromString("f99ebe03-0e35-4e73-822a-063b6b01c318");
    private final Map<String, Object> report = new LinkedHashMap<>();
    private NativeTrialProbe connections;
    private CompoundTag checkpoint, quarantine;
    private Object ledger;
    private Method pets;
    private CompanionPort.Binding binding;
    private int since;
    private boolean initialized, done;

    NativePetRestartProbe() {
        if (Boolean.getBoolean("saodg.packNativePetRestartRecovery")) {
            MinecraftForge.EVENT_BUS.addListener(this::started); MinecraftForge.EVENT_BUS.addListener(this::tick);
        }
    }
    private static String id() {
        String value = System.getProperty("saodg.packNativePetRestartId", "");
        require(value.matches("[a-z0-9-]{1,64}"), "Missing explicit restart experiment id"); return value;
    }
    private static void privateServer(MinecraftServer server) {
        require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65")
                && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER && !SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get()
                && !SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get() && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get()
                && !SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get() && server.isSameThread(), "Private restart scope or gates mismatch");
    }
    static void checkpoint(InstanceService runtime, NativeTrialProbe own, NativeTrialProbe other, Mob pet,
                           CompanionLease lease, Object ledger, CompoundTag row) throws Exception {
        var server = own.actors.get(0).player().server; privateServer(server);
        require(lease.state == CompanionLease.State.ACTIVE && row.getBoolean("Deployed")
                && runtime.ownerOf(pet).equals(own.run.record.id), "Checkpoint requires an actual active native deployment");
        var file = Path.of(id() + "-checkpoint.nbt"); var manifest = Path.of(id() + "-prepared.json");
        require(!Files.exists(file) && !Files.exists(manifest), "Restart checkpoint already exists; preserve prior evidence");
        var saved = new CompoundTag(); saved.putUUID("run", own.run.record.id); saved.putUUID("other_run", other.run.record.id);
        saved.put("lease", lease.save()); saved.put("pet_row", row.copy());
        var baselines = new CompoundTag(); var names = new CompoundTag(); var saves = PlayerSaveBarrier.nativeFiles(server);
        for (var team : java.util.List.of(own, other)) { for (var actor : team.actors) {
            saves.save(actor.player()); var disk = saves.read(actor.player().getUUID()); require(disk != null, "Player checkpoint save unconfirmed");
            baselines.put(actor.player().getUUID().toString(), disk.copy()); names.putString(actor.player().getUUID().toString(), actor.player().getGameProfile().getName());
        } }
        saved.put("players", baselines); saved.put("names", names);
        ((SavedData) ledger).setDirty(); runtime.checkpoint(); server.saveEverything(false, true, true);
        var rosterDisk = AtomicNbtStore.decode(Files.readAllBytes(server.getWorldPath(LevelResource.ROOT).resolve("data/sao_pet_roster.dat")));
        require(rosterDisk.getCompound("data").equals(((SavedData) ledger).save(new CompoundTag())), "Native active roster checkpoint unconfirmed");
        try (var output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) { NbtIo.writeCompressed(saved, output); }
        var result = Map.of("checkpoint", file.toString(), "sha256", sha(Files.readAllBytes(file)), "run", own.run.record.id.toString(),
                "other_run", other.run.record.id.toString(), "owner", lease.binding.owner().toString(), "pet", pet.getUUID().toString(), "expected_exit", 73,
                "scope", "flushed_active_native_deployment_then_explicit_halt_not_random_io_crash");
        Files.writeString(manifest, new GsonBuilder().setPrettyPrinting().create().toJson(result), StandardOpenOption.CREATE_NEW);
        System.out.println("SAODG_NATIVE_PET_RESTART_CHECKPOINT " + manifest); System.out.flush(); Runtime.getRuntime().halt(73);
    }

    private void started(ServerStartedEvent event) {
        if (done) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            privateServer(server); require(server.getPlayerList().getPlayerCount() == 0, "Recovery requires no unrelated players");
            var manifestFile = Path.of(id() + "-prepared.json"); byte[] manifestBytes = Files.readAllBytes(manifestFile);
            require(sha(manifestBytes).equals(System.getProperty("saodg.packNativePetRestartManifestSha256")), "Checkpoint manifest changed");
            var manifest = JsonParser.parseString(new String(manifestBytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            var checkpointFile = Path.of(id() + "-checkpoint.nbt"); var bytes = Files.readAllBytes(checkpointFile);
            require(bytes.length < 4 * 1024 * 1024 && sha(bytes).equals(manifest.get("sha256").getAsString()), "Checkpoint payload changed");
            checkpoint = AtomicNbtStore.decode(bytes); var lease = CompanionLease.load(checkpoint.getCompound("lease")); binding = lease.binding;
            require(runtime.healthy() && runtime.runs().stream().allMatch(run -> run.record.id.equals(QUARANTINE)
                    || run.record.id.equals(checkpoint.getUUID("run")) || run.record.id.equals(checkpoint.getUUID("other_run"))), "Unexpected recovery runs");
            var run = runtime.run(checkpoint.getUUID("run")); require(run != null, "Saved active companion run missing before reconciliation");
            var restored = run.record.companions.get(lease.id);
            require(restored != null && restored.state == CompanionLease.State.ACTIVE && restored.binding.equals(binding)
                    && (run.record.phase == cn.saodg.domain.run.RunPhase.RETURNING || run.record.phase == cn.saodg.domain.run.RunPhase.CLEANING)
                    && checkpoint.getCompound("pet_row").getUUID("Id").equals(binding.token().getUUID("record")),
                    "Unexpected restored deployment journal");
            require(run.record.id.equals(AssetGuard.owner(server, binding.owner())) && runtime.companions().pendingFor(binding.owner()) > 0,
                    "Recovered ACTIVE deployment lacks its asset fence before login/scan");
            report.put("active_lease_and_asset_fence_restored_before_login_or_scan", true);
            quarantine = runtime.run(QUARANTINE).record.save();
            var nativeLedger = Class.forName("cn.blockforge.generated.mod1cab0b39.PetLedger");
            ledger = nativeLedger.getMethod("get", MinecraftServer.class).invoke(null, server); pets = nativeLedger.getMethod("pets", UUID.class);
            var system = Class.forName("cn.blockforge.generated.mod1cab0b39.PetSystem");
            var saves = PlayerSaveBarrier.nativeFiles(server); connections = new NativeTrialProbe(false);
            var teams = NativeTrialProbe.class.getDeclaredField("teams"); teams.setAccessible(true);
            teams.set(connections, Class.forName("com.sao.saomenu.party.SAOTeamManager"));
            var names = checkpoint.getCompound("names"); var savedPlayers = checkpoint.getCompound("players");
            for (String key : savedPlayers.getAllKeys().stream().sorted().toList()) {
                UUID uuid = UUID.fromString(key); var before = saves.read(uuid);
                require(before != null && assets(before).equals(assets(savedPlayers.getCompound(key))), "Disk actor assets changed before recovery login");
                var actor = NativeOwnerProbe.prepareActor(server, uuid, names.getString(key)); connections.actors.add(actor);
                server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
                require(actor.player().level() == server.overworld() && runtime.runForPlayer(uuid) == null, "Production restart login did not return member outside");
                if (uuid.equals(binding.owner())) {
                    require(AssetGuard.frozen(actor.player()), "Owner became writable before the pending deployment was reconciled");
                    var beforeAttempt = ((SavedData) ledger).save(new CompoundTag()); system.getMethod("summon", ServerPlayer.class).invoke(null, actor.player());
                    require(beforeAttempt.equals(((SavedData) ledger).save(new CompoundTag())), "Frozen restart owner changed native roster by summoning");
                    report.put("native_summon_blocked_while_recovery_pending", true);
                }
            }
            report.put("actual_old_actor_logins_and_outside_returns", true); since = server.getTickCount(); initialized = true;
        } catch (Throwable error) { org.slf4j.LoggerFactory.getLogger("SAODG-Native-Pet-Restart").error("Native restart initialization failed", error); report.put("error", error.toString()); finish(server, false); }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (!initialized || done || event.phase != TickEvent.Phase.END) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            require(server.getTickCount() - since < 3600, "Native deployment restart recovery timed out"); connections.drivePlayers(server);
            require(runtime.run(QUARANTINE).record.save().equals(quarantine), "Protected quarantine changed during recovery");
            if (runtime.runs().stream().anyMatch(run -> !run.record.id.equals(QUARANTINE)) || runtime.pendingReturns() != 0) { return; }
            var owner = server.getPlayerList().getPlayer(binding.owner()); require(owner != null && !AssetGuard.frozen(owner), "Settled owner remained frozen");
            for (var world : server.getAllLevels()) { require(world.getEntity(binding.entity()) == null, "Old deployment body survived completed recovery"); }
            var rows = (ListTag) pets.invoke(ledger, binding.owner()); require(rows.size() == 1, "Recovery duplicated or lost the native pet record");
            var row = rows.getCompound(0); var original = checkpoint.getCompound("pet_row");
            require(!row.getBoolean("Deployed") && row.getUUID("Id").equals(original.getUUID("Id"))
                    && row.getInt("Kind") == original.getInt("Kind") && row.getInt("Level") == original.getInt("Level") && row.getInt("Xp") == original.getInt("Xp"), "Stored native pet identity or growth changed");
            report.put("old_body_gone_single_stored_record_and_owner_unfrozen", true);
            var system = Class.forName("cn.blockforge.generated.mod1cab0b39.PetSystem");
            system.getMethod("summon", ServerPlayer.class).invoke(null, owner);
            require(row.getBoolean("Deployed") && row.hasUUID("Entity") && !row.getUUID("Entity").equals(binding.entity()), "Legitimate post-recovery native summon failed");
            Entity next = owner.serverLevel().getEntity(row.getUUID("Entity")); require(next != null && runtime.ownerOf(next) == null, "New outside deployment inherited the retired instance");
            var beforeOldRetry = row.copy(); var adapter = new SaoCompanions(server);
            for (int attempt = 0; attempt < 10; attempt++) {
                require(adapter.recall(binding) == CompanionPort.Recall.CONFIRMED && row.equals(beforeOldRetry) && !next.isRemoved(), "Retired lease recalled or rewrote the newer native deployment");
            }
            report.put("new_native_deployment_survives_ten_old_lease_retries", true);
            system.getMethod("recall", ServerPlayer.class, int.class).invoke(null, owner, 0);
            require(next.isRemoved() && !row.getBoolean("Deployed"), "Final native storage failed");
            ((SavedData) ledger).setDirty(); server.overworld().getDataStorage().save();
            require(AtomicNbtStore.decode(Files.readAllBytes(server.getWorldPath(LevelResource.ROOT).resolve("data/sao_pet_roster.dat"))).getCompound("data")
                    .equals(((SavedData) ledger).save(new CompoundTag())), "Final native storage file unconfirmed");
            var saves = PlayerSaveBarrier.nativeFiles(server); var baselines = checkpoint.getCompound("players");
            for (var actor : connections.actors) { saves.save(actor.player()); require(assets(saves.read(actor.player().getUUID())).equals(assets(baselines.getCompound(actor.player().getUUID().toString()))), "Recovery changed actor inventory, wallet, XP or dungeon growth"); }
            report.put("actual_actor_files_and_native_roster_confirmed", true); report.put("scope", "flushed_active_native_pet_two_process_recovery_and_superseded_lease_not_random_io_crashes_or_all_pet_types");
            report.put("final_status", runtime.status()); finish(server, true);
        } catch (Throwable error) { org.slf4j.LoggerFactory.getLogger("SAODG-Native-Pet-Restart").error("Native restart recovery failed", error); report.put("error", error.toString()); finish(server, false); }
    }
    private void finish(MinecraftServer server, boolean passed) {
        if (done) { return; } done = true;
        if (connections != null) { connections.closeActors(server); report.put("connections", connections.report); passed &= !connections.report.containsKey("cleanup_error"); }
        report.put("passed", passed);
        try { Files.writeString(Path.of(id() + "-recovered.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW); }
        catch (Exception error) { throw new IllegalStateException("Could not preserve restart result", error); }
    }
    private static CompoundTag assets(CompoundTag file) {
        require(file != null, "Actual player save missing"); var result = new CompoundTag();
        result.put("inventory", file.getList("Inventory", Tag.TAG_COMPOUND).copy()); result.put("ender", file.getList("EnderItems", Tag.TAG_COMPOUND).copy());
        result.putInt("xp", file.getCompound("ForgeData").getCompound("SaoProgress").getInt("xp"));
        result.putInt("wallet", file.getCompound("KubeJSPersistentData").getCompound("PlayerPersisted").getInt("sao_kol_balance"));
        var own = file.getCompound("ForgeData").getCompound("PlayerPersisted").getCompound("saodg").copy(); own.remove("active_run"); own.remove("return_location"); result.put("growth", own); return result;
    }
    private static String sha(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
