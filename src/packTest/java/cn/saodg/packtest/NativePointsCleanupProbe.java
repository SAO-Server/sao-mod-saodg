package cn.saodg.packtest;

import cn.saodg.api.PointsExperiencePort;
import cn.saodg.application.InstanceService;
import cn.saodg.application.PointsExperienceSettlement;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.integration.sao.SaoCoreApiBridge;
import cn.saodg.integration.sao.SaoPointsExperiencePort;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Actual sao-points owner, source entity, production cleaner and slot allocator in a fresh private world. */
final class NativePointsCleanupProbe {
    private int phase, ticks, wait, awards;
    private boolean done, failSave;
    private NativeOwnerProbe.Actor actor, reference;
    private InstanceService.RuntimeRun run;
    private ServerLevel world;
    private Entity orb;
    private ItemEntity foreign;
    private CompoundTag source, referenceGrowth;
    private BlockPos floor;
    private Path journal;
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final SaoPointsExperiencePort nativePort = new SaoPointsExperiencePort();
    private PlayerSaveBarrier saves;
    private PointsExperiencePort counting;

    NativePointsCleanupProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packPointsCleanupAcceptance") || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            require(++wait < 2000, "Points cleanup probe timed out in phase " + phase);
            if (phase == 0) {
                require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65")
                        && server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString().startsWith("points_cleanup_"), "Private fresh world required");
                require(runtime.runs().isEmpty() && nativePort.available(), "Fresh runtime and pinned sao-points required");
                actor = prepare(server, "dg_points_owner"); reference = prepare(server, "dg_points_ref");
                referenceGrowth = growth(nativePort.profile(reference.player()));
                require(nativePort.award(reference.player(), 12, UUID.randomUUID()), "Native reference award refused");
                referenceGrowth = growth(nativePort.profile(reference.player()));
                seed(server, runtime); phase = 1; wait = 0; return;
            }
            if (phase == 1) {
                if (orb == null) {
                    orb = world.getEntities((Entity) null, new net.minecraft.world.phys.AABB(floor).inflate(3)).stream()
                            .filter(e -> nativePort.source(e) != null).findFirst().orElse(null);
                    if (orb == null) { return; }
                }
                if (world.getEntity(orb.getUUID()) != orb || world.getEntity(foreign.getUUID()) != foreign) { return; }
                source = orb.saveWithoutId(new CompoundTag());
                var enemy = EntityType.ZOMBIE.create(world); require(enemy != null, "Missing vanilla control enemy");
                enemy.setPos(floor.getX() + 3, 66, floor.getZ() + 3); enemy.setNoAi(true);
                enemy.setNoGravity(true); run.record.phase = RunPhase.EXPLORING;
                runtime.registerEnemy(run, new RunRecord.ManagedEntity(enemy.getUUID(), UUID.randomUUID(), 0, "minecraft:zombie", false));
                require(runtime.addRegisteredEnemy(run, enemy), "Control enemy insertion rejected");
                run.record.phase = RunPhase.RETURNING; run.record.reason = "preflight_foreign_content";
                allocator(runtime).transition(run.record.slot, run.record.id, SlotAllocator.State.QUARANTINED); runtime.checkpoint();
                var recheck = InstanceService.class.getDeclaredMethod("reinspectLegacyPointsFailures"); recheck.setAccessible(true); recheck.invoke(runtime);
                require(runtime.slots().get(run.record.slot).state() == SlotAllocator.State.CLEANING, "Legacy placed instance must be queued for reinspection");
                actor.player().setGameMode(GameType.SPECTATOR); phase = 2; wait = 0; return;
            }
            if (phase == 2) {
                if (run.cleanupWait.isEmpty()) { return; }
                require(run.record.phase == RunPhase.CLEANING && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.CLEANING,
                        "Known pending source must wait instead of quarantine");
                require(!orb.isRemoved() && world.getBlockState(floor).is(Blocks.STONE), "Waiting must preserve source and terrain");
                int age = orb.saveWithoutId(new CompoundTag()).getInt("Age");
                if (!report.containsKey("held_age")) { report.put("held_age", age); wait = 0; return; }
                if (wait < 4) { return; }
                require(age == ((Number) report.get("held_age")).intValue(), "Vanilla dispatch must stop orb expiration while reserved");
                report.put("spectator_wait_preserves_source_and_blocks", true);
                actor.player().setGameMode(GameType.SURVIVAL); failSave = true; phase = 3; wait = 0; return;
            }
            if (phase == 3) {
                if (awards == 0) { return; }
                require(awards == 1 && growth(nativePort.profile(actor.player())).equals(referenceGrowth), "First in-memory native award differs from reference");
                require(!orb.isRemoved() && AssetGuard.owner(server, actor.player().getUUID()).equals(orb.getUUID()), "Unconfirmed save must preserve orb and lock");
                var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(actor.player().getUUID());
                require(!PointsExperienceSettlement.hasReceipt(nativePort.profileFromSave(disk), orb.getUUID()), "Fault must leave disk before the award");
                actor.player().getPersistentData().put("sao_points", nativePort.profileFromSave(disk));
                failSave = false; replace(runtime, "pointsExperience", new PointsExperienceSettlement(server, counting, runtime::healthy, saves, journal));
                report.put("unsaved_player_rollback_and_journal_reload", true); phase = 4; wait = 0; return;
            }
            if (phase == 4) {
                if (runtime.slots().get(run.record.slot).state() != SlotAllocator.State.QUARANTINED) { return; }
                require(run.record.reason.equals("cleanup_unrecognized_asset") && awards == 2, "Unknown item must still quarantine after exactly one recovered award");
                require(growth(nativePort.profile(actor.player())).equals(referenceGrowth), "Recovery must equal one native award, not two");
                require(!foreign.isRemoved() && foreign.getItem().getCount() == 3 && world.getBlockState(floor).is(Blocks.STONE), "Foreign item and terrain must remain intact");
                require(AssetGuard.owner(server, actor.player().getUUID()) == null && runtime.pointsExperience().settled(run.record.id), "Durable points completion must release its lock");
                report.put("unknown_item_blocks_cleanup_without_erasing", true);
                foreign.discard(); runtime.retryCleanup(actor.player().getUUID(), run.record.id, "probe_created_foreign_item_removed"); phase = 5; wait = 0; return;
            }
            if (phase == 5) {
                if (runtime.run(run.record.id) != null) { return; }
                require(runtime.slots().get(run.record.slot).state() == SlotAllocator.State.FREE && world.getBlockState(floor).isAir(), "Production cleanup must erase owned blocks and release the slot");
                var profile = nativePort.profile(actor.player()); profile.putLongArray("RewardReceipts", new long[0]); profile.putInt("RewardCursor", 0);
                actor.player().getPersistentData().put("sao_points", profile);
                var duplicate = orb.getType().create(world); require(duplicate != null, "Could not create replay source"); duplicate.load(source);
                require(world.addFreshEntity(duplicate), "Replay source publication rejected"); orb = duplicate;
                report.put("production_cleanup_and_slot_release", true); phase = 6; wait = 0; return;
            }
            if (phase == 6 && wait > 5) {
                require(orb.isRemoved() && awards == 2 && growth(nativePort.profile(actor.player())).equals(referenceGrowth), "Paid tombstone must retire replay even after native receipt rotation");
                report.put("paid_source_replay_after_receipt_ring_rotation", true);
                var disk = PlayerSaveBarrier.singlePlayerFiles(server); disk.save(actor.player());
                require(growth(nativePort.profileFromSave(disk.read(actor.player().getUUID()))).equals(referenceGrowth), "Final native growth must be durable");
                report.put("owner", actor.player().getUUID().toString()); report.put("run", run.record.id.toString()); report.put("source", orb.getUUID().toString());
                report.put("native_growth", referenceGrowth.toString()); report.put("native_award_attempts_including_rolled_back_memory", awards);
                finish(server, true);
            }
        } catch (Throwable error) {
            report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Points-Cleanup").error("SAODG_POINTS_CLEANUP_FAILED", error); finish(server, false);
        }
    }
    private NativeOwnerProbe.Actor prepare(MinecraftServer server, String name) throws Exception {
        var result = NativeOwnerProbe.prepareActor(server, name); var player = result.player();
        server.getPlayerList().placeNewPlayer(result.connection(), player); player.setGameMode(GameType.SURVIVAL); player.setInvulnerable(true);
        SaoCoreApiBridge.profileLevel(player);
        require(!nativePort.full(player), "Fresh native points profile must be below the cap");
        require(nativePort.eligible(player), "Native points profile not eligible"); return result;
    }
    private void seed(MinecraftServer server, InstanceService runtime) throws Exception {
        var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(4567, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        UUID id = UUID.randomUUID(); var lease = allocator(runtime).reserve(id, 1);
        var record = new RunRecord(id, lease.slot(), List.of(actor.player().getUUID()), layout, snapshot, definition, "trial");
        var tag = record.save(); var regions = new ListTag(); regions.add(tag.getList("regions", 10).getCompound(0).copy()); tag.put("regions", regions);
        record = RunRecord.load(tag); record.phase = RunPhase.RETURNING; record.vanillaEnemies = true;
        run = new InstanceService.RuntimeRun(record, null, null); map(runtime, "runs").put(id, run);
        allocator(runtime).transition(lease.slot(), id, SlotAllocator.State.QUARANTINED);
        world = server.getLevel(InstanceServiceDimension.KEY); require(world != null, "Missing dungeon level");
        var region = record.regions.get(0); floor = new BlockPos(record.slot * 1024 + region.cell().x() * region.stride() + 5, 65, region.cell().z() * region.stride() + 5);
        var chunk = new net.minecraft.world.level.ChunkPos(floor); world.setChunkForced(chunk.x, chunk.z, true);
        world.getChunkAt(floor); world.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        var orbId = new net.minecraft.resources.ResourceLocation("sao_core", "points_experience");
        var type = java.util.Objects.requireNonNull(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(orbId));
        var points = java.util.Objects.requireNonNull(type.create(world));
        var state = new CompoundTag();
        state.putInt("Points", 12);
        state.putUUID("Owner", actor.player().getUUID());
        points.load(state);
        points.setPos(floor.getX() + .5, 66, floor.getZ() + .5);
        require(nativePort.source(points) != null && world.addFreshEntity(points), "Native points fixture rejected");
        foreign = new ItemEntity(world, floor.getX() + 1.5, 66, floor.getZ() + .5, new ItemStack(Items.IRON_INGOT, 3));
        foreign.setNoGravity(true); foreign.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        require(world.addFreshEntity(foreign), "Foreign item control rejected");
        journal = server.getWorldPath(LevelResource.ROOT).resolve("data/points_cleanup_probe_" + UUID.randomUUID());
        var actualSaves = PlayerSaveBarrier.singlePlayerFiles(server);
        saves = new PlayerSaveBarrier() {
            public void save(ServerPlayer player) throws Exception {
                if (failSave && PointsExperienceSettlement.hasReceipt(nativePort.profile(player), orb.getUUID())) { return; }
                actualSaves.save(player);
            }
            public CompoundTag read(UUID player) throws Exception { return actualSaves.read(player); }
        };
        counting = new PointsExperiencePort() {
            public boolean available() { return nativePort.available(); }
            public Source source(Entity entity) { return nativePort.source(entity); }
            public CompoundTag profile(ServerPlayer player) { return nativePort.profile(player); }
            public CompoundTag profileFromSave(CompoundTag saved) { return nativePort.profileFromSave(saved); }
            public boolean eligible(ServerPlayer player) { return nativePort.eligible(player); }
            public boolean full(ServerPlayer player) { return nativePort.full(player); }
            public boolean award(ServerPlayer player, int amount, UUID source) { awards++; return nativePort.award(player, amount, source); }
        };
        replace(runtime, "pointsExperience", new PointsExperienceSettlement(server, counting, runtime::healthy, saves, journal));
    }
    private static CompoundTag growth(CompoundTag profile) {
        var copy = profile.copy(); copy.remove("RewardReceipts"); copy.remove("RewardCursor"); return copy;
    }
    @SuppressWarnings("unchecked") private static <K, V> Map<K, V> map(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<K, V>) field.get(owner);
    }
    private static SlotAllocator allocator(InstanceService runtime) throws Exception {
        var field = InstanceService.class.getDeclaredField("allocator"); field.setAccessible(true); return (SlotAllocator) field.get(runtime);
    }
    private static void replace(Object owner, String name, Object value) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); field.set(owner, value);
    }

    private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }
    private void finish(MinecraftServer server, boolean passed) {
        if (world != null && floor != null) { var chunk = new net.minecraft.world.level.ChunkPos(floor); world.setChunkForced(chunk.x, chunk.z, false); }
        done = true; report.put("passed", passed); report.put("phase", phase);
        for (var value : new NativeOwnerProbe.Actor[]{actor, reference}) {
            if (value != null) { try { server.getPlayerList().remove(value.player()); } finally { value.channel().finishAndReleaseAll(); } }
        }
        try { Files.writeString(Path.of("points-cleanup-probe-" + UUID.randomUUID() + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        catch (Exception error) { LoggerFactory.getLogger("SAODG-Points-Cleanup").error("Could not save points probe report", error); }
        server.halt(false);
    }
}
