package cn.saodg.packtest;

import cn.saodg.application.EncounterService;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.EncounterProgress;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.puzzle.PuzzleProgress;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.DungeonWorldData;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.integration.sao.SaoExperiencePort;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/** Seed one active encounter, then use the real death checkpoint, XP service and cleanup without replacing their predicates. */
final class NativeExperiencePipelineProbe {
    private int ticks, phase, wait, count, killTick, amount, before, deaths;
    private boolean done, addedTicket, cancelDeath;
    private Throwable failure;
    private ServerLevel world;
    private ChunkPos ticket;
    private BlockPos position;
    private Layout layout;
    private Layout.PlacedRoom room;
    private InstanceService.RuntimeRun run;
    private NativeOwnerProbe.Actor actor;
    private final List<Zombie> enemies = new ArrayList<>();
    private LivingDeathEvent observed;
    private ListTag expectedInventory;
    private CompoundTag initialDungeon;
    private UUID pendingId;
    private final Map<String, Object> report = new LinkedHashMap<>();

    NativeExperiencePipelineProbe() {
        MinecraftForge.EVENT_BUS.addListener(this::tick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, LivingDeathEvent.class, event -> {
            if (phase != 2 || enemies.isEmpty() || event.getEntity() != enemies.get(0)) { return; }
            observed = event; deaths++; if (cancelDeath) { event.setCanceled(true); }
        });
    }
    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packNativeXpPipelineAcceptance") || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            if (phase == 0) {
                require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
                require(server.getPlayerList().getPlayerCount() == 0 && runtime.runs().isEmpty()
                        && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "No players, runs or occupied slots allowed");
                require(!SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get() && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get()
                        && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER, "Formal gates must remain closed");
                require(runtime.healthy() && runtime.nativeExperienceAvailable(), "Production journals unavailable");
                var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
                layout = new LayoutGenerator().generate(73921L, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
                room = layout.rooms().stream().filter(placed -> placed.kind() == Layout.Kind.COMBAT).findFirst().orElseThrow();
                count = snapshot.encounters().get(snapshot.rooms().get(room.definitionId()).encounter()).waves().get(0).count();
                require(count >= 2 && count <= 16, "Fixture requires a multi-enemy ordinary wave");
                world = Objects.requireNonNull(server.getLevel(InstanceServiceDimension.KEY));
                var cell = room.occupied().iterator().next();
                position = new BlockPos(cell.x() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + 24, 70,
                        cell.z() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + 24); ticket = new ChunkPos(position);
                addedTicket = !world.getForcedChunks().contains(ticket.toLong());
                if (addedTicket) { world.setChunkForced(ticket.x, ticket.z, true); }
                world.getChunk(ticket.x, ticket.z); report.put("stage", "publish_enemies"); phase = 1; return;
            }
            if (phase == 1) {
                if (++wait < 5) { return; } wait = 0;
                for (int index = 0; index < count; index++) {
                    var enemy = Objects.requireNonNull(EntityType.ZOMBIE.create(world));
                    enemy.setNoAi(true); enemy.setNoGravity(true); enemy.setPos(position.getX() + .5 + index * .1, position.getY(), position.getZ() + .5);
                    require(world.addFreshEntity(enemy), "Native enemy insertion rejected"); enemies.add(enemy);
                }
                phase = 2; return;
            }
            if (phase == 2) {
                if (enemies.stream().anyMatch(enemy -> world.getEntity(enemy.getUUID()) != enemy)) { require(++wait < 30, "Native enemies not published"); return; }
                seedAndKill(server, runtime); wait = 0; phase = 3; return;
            }
            if (phase == 3) {
                require(runtime.run(run.record.id) == run && run.record.phase == RunPhase.EXPLORING, "Fixture run left combat before verification");
                UUID id = run.record.nativeExperienceLinks.get(enemies.get(0).getUUID());
                if (id == null) { require(++wait < 20, "Normal next-tick death confirmation did not link XP"); return; }
                var menu = runtime.nativeExperience().claim(actor.player(), id);
                require(!menu.confirmed() && menu.reason().equals("saodg.reward.close_container") && xp(actor.player()) == before, "Open menu must keep the READY request unpaid");
                actor.player().containerMenu = actor.player().inventoryMenu; pendingId = id; phase = 5; return;
            }
            if (phase == 5) {
                verifyAndClaim(server, runtime, pendingId); beginCleanup(server, runtime); return;
            }
            if (phase == 4) {
                if (run != null && runtime.run(run.record.id) != null) { require(++wait < 2400, "Production cleanup did not complete"); return; }
                require(runtime.runs().isEmpty() && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "Cleanup did not release all slots");
                var state = state(server); require(state.getList("runs", Tag.TAG_COMPOUND).isEmpty() && state.getList("returns", Tag.TAG_COMPOUND).isEmpty(), "Durable cleanup still has run/return");
                report.put("production_cleanup_complete", true); finish(server, runtime);
            }
        } catch (Throwable error) {
            if (failure == null) { failure = error; report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Native-XP-Pipeline").error("SAODG_NATIVE_XP_PIPELINE_FAILED", error); }
            try {
                if (phase != 4 && run != null && runtime.run(run.record.id) != null) { beginCleanup(server, runtime); }
                else { finish(server, runtime); }
            } catch (Throwable cleanup) { report.put("cleanup_error", cleanup.toString()); finish(server, runtime); }
        }
    }
    private void seedAndKill(MinecraftServer server, InstanceService runtime) throws Exception {
        report.put("stage", "real_lethal_damage");
        actor = NativeOwnerProbe.prepareActor(server, "dg_xp_pipeline"); var player = actor.player();
        server.getPlayerList().placeNewPlayer(actor.connection(), player); player.setGameMode(GameType.SURVIVAL); player.setNoGravity(true);
        require(new SaoExperiencePort(PlayerSaveBarrier.singlePlayerFiles(server)).readiness(player).isEmpty(), "Native profile not ready");
        player.getInventory().clearContent(); var original = new ItemStack(Items.IRON_INGOT, 7);
        original.getOrCreateTag().putString("saodg_probe_marker", "xp-pipeline-preserved"); player.getInventory().setItem(0, original);
        initialDungeon = dungeon(player); before = xp(player); require(before == 0, "Fresh actor native XP must start at zero");
        expectedInventory = player.getInventory().save(new ListTag()).copy();
        var firstAttack = server.getAdvancements().getAdvancement(new net.minecraft.resources.ResourceLocation("slashblade:root"));
        var giftItem = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation("slashblade:proudsoul_tiny"));
        require(firstAttack != null && giftItem != null && !player.getAdvancements().getOrStartProgress(firstAttack).isDone(), "Native first-attack baseline changed");
        var gift = new ItemStack(giftItem).save(new CompoundTag()); gift.putByte("Slot", (byte) 1); expectedInventory.add(gift);
        var allocatorField = InstanceService.class.getDeclaredField("allocator"); allocatorField.setAccessible(true);
        var allocator = (SlotAllocator) allocatorField.get(runtime); var id = UUID.randomUUID(); var lease = allocator.reserve(id, 1);
        require(lease.slot() == 0, "Fixture position requires the first free slot");
        var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var record = new RunRecord(id, lease.slot(), List.of(player.getUUID()), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true; record.legacyKillObjectives = SaodgConfig.ALLOW_LEGACY_KILL_OBJECTIVES.get();
        record.nativeExperienceReserved = count; record.discovered.add(room.index()); record.completed.add(0);
        run = new InstanceService.RuntimeRun(record, layout, snapshot);
        map(runtime, "runs").put(id, run); map(runtime, "playerRuns").put(player.getUUID(), id);
        var destination = ReturnLocation.capture(player).save(); var back = new CompoundTag(); back.putUUID("id", player.getUUID()); back.putUUID("run", id); back.put("location", destination.copy());
        map(runtime, "returns").put(player.getUUID(), back);
        var own = initialDungeon.copy(); own.putUUID("active_run", id); own.put("return_location", destination.copy());
        var persisted = player.getPersistentData().getCompound("PlayerPersisted"); persisted.put("saodg", own); player.getPersistentData().put("PlayerPersisted", persisted);
        var encounterDefinition = snapshot.encounters().get(snapshot.rooms().get(room.definitionId()).encounter());
        var progress = new EncounterProgress(UUID.randomUUID(), encounterDefinition.waves().size());
        progress.beginWave(enemies.stream().map(Zombie::getUUID).collect(java.util.stream.Collectors.toSet()));
        var constructor = EncounterService.RoomRuntime.class.getDeclaredConstructor(EncounterProgress.class, PuzzleProgress.class, long.class); constructor.setAccessible(true);
        var encounter = constructor.newInstance(progress, null, (long) server.getTickCount());
        map(runtime.encounters(), "rooms").put(id, new HashMap<>(Map.of(room.index(), encounter)));
        runtime.encounters().entered(run);
        var keyClass = Class.forName("cn.saodg.application.EncounterService$MemberKey"); var keyConstructor = keyClass.getDeclaredConstructor(UUID.class, UUID.class); keyConstructor.setAccessible(true);
        map(runtime.encounters(), "lastRoom").put(keyConstructor.newInstance(id, player.getUUID()), room.index());
        for (var enemy : enemies) { runtime.registerEnemy(run, new RunRecord.ManagedEntity(enemy.getUUID(), progress.id(), room.index(), "minecraft:zombie", false)); }
        allocator.transition(lease.slot(), id, SlotAllocator.State.ACTIVE); runtime.checkpoint();
        var move = InstanceService.class.getDeclaredMethod("controlledTeleport", ServerPlayer.class, ServerLevel.class, double.class, double.class, double.class, float.class, float.class); move.setAccessible(true);
        move.invoke(runtime, player, world, position.getX() - .5, (double) position.getY(), position.getZ() + .5, 0f, 0f);
        report.put("run", id.toString()); report.put("actor", player.getUUID().toString()); report.put("enemy", enemies.get(0).getUUID().toString());
        report.put("damage_authorization", Map.of("operator", player.hasPermissions(2), "can_act", runtime.canAct(player.getUUID()),
                "can_damage", runtime.encounters().canDamage(player, enemies.get(0)), "player_legal", runtime.encounters().legalPosition(run, player),
                "enemy_legal", runtime.encounters().legalPosition(run, enemies.get(0)), "enemy_lookup", world.getEntity(enemies.get(0).getUUID()) == enemies.get(0),
                "downed", runtime.profiles().downed(player.getUUID()).toString(), "room", room.index(), "position", position.toShortString()));
        require(!player.hasPermissions(2) && runtime.canAct(player.getUUID()) && runtime.encounters().canDamage(player, enemies.get(0)), "Normal damage/member policies must allow the real hit");
        PlayerSaveBarrier.nativeFiles(server).save(player); player.containerMenu = ChestMenu.threeRows(93, player.getInventory());
        var target = enemies.get(0);
        amount = ((Number) Class.forName("cn.blockforge.generated.mod1cab0b39.ExternalKillXp").getMethod("amount", net.minecraft.world.entity.Mob.class).invoke(null, target)).intValue();
        require(amount == 13, "Pinned ordinary zombie XP changed");
        cancelDeath = true; target.invulnerableTime = 0; target.hurt(world.damageSources().playerAttack(player), 10000);
        require(deaths == 1 && observed != null && observed.isCanceled() && record.confirmedEnemyDeaths.isEmpty() && xp(player) == before, "Late cancellation must not confirm or pay");
        cancelDeath = false; target.setHealth(target.getMaxHealth()); target.invulnerableTime = 0; observed = null;
        target.hurt(world.damageSources().playerAttack(player), 10000); killTick = server.getTickCount();
        require(deaths == 2 && observed != null && !observed.isCanceled() && target.isDeadOrDying() && target.getHealth() <= 0
                && record.confirmedEnemyDeaths.isEmpty() && record.nativeExperienceLinks.isEmpty() && xp(player) == before, "Actual death must wait for production next-tick confirmation");
        require(player.getAdvancements().getOrStartProgress(firstAttack).isDone(), "Legitimate native first-attack advancement must remain effective");
        report.put("run", id.toString()); report.put("actor", player.getUUID().toString()); report.put("enemy", target.getUUID().toString());
        report.put("wave_enemy_count", count); report.put("room", room.index()); report.put("original_amount", amount); report.put("actual_death_events", deaths);
        report.put("late_cancelled_death", true); report.put("xp_before", before); report.put("kill_tick", killTick);
    }
    private void verifyAndClaim(MinecraftServer server, InstanceService runtime, UUID id) throws Exception {
        report.put("stage", "durable_death_and_claim"); var player = actor.player(); var service = runtime.nativeExperience(); var entry = service.entry(id);
        require(server.getTickCount() > killTick && entry != null && entry.state == NativeExperienceRecord.State.READY && entry.amount == amount
                && run.record.confirmedEnemyDeaths.equals(Set.of(enemies.get(0).getUUID())) && xp(player) == before, "Normal tick must confirm one death, create READY and preserve XP before claim");
        var state = state(server); CompoundTag persisted = state.getList("runs", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
                .filter(value -> value.getUUID("id").equals(run.record.id)).findFirst().orElseThrow();
        var diskRun = RunRecord.load(persisted);
        require(diskRun.confirmedEnemyDeaths.contains(entry.enemy) && id.equals(diskRun.nativeExperienceLinks.get(entry.enemy)), "Real shared checkpoint must contain the exact confirmed death and XP link");
        require(journal(server, id).state == NativeExperienceRecord.State.READY, "Actual native XP outbox must be durably READY");
        require(player.containerMenu == player.inventoryMenu, "Claim waits until the following tick after closing the menu");
        var result = service.claim(player, id); require(result.confirmed() && result.reason().equals("saodg.native_xp.applied_short") && xp(player) == before + amount, "Real production claim must apply exactly the native amount");
        require(service.entry(id).state == NativeExperienceRecord.State.CONFIRMED && journal(server, id).state == NativeExperienceRecord.State.CONFIRMED, "Production CONFIRMED must reach its real journal");
        var disk = PlayerSaveBarrier.nativeFiles(server).read(player.getUUID());
        require(disk != null && disk.getUUID("UUID").equals(player.getUUID()) && disk.getCompound("ForgeData").getCompound("SaoProgress").getInt("xp") == before + amount, "Actual native XP must be independently confirmed from the player file");
        for (int index = 0; index < 10; index++) {
            var duplicate = service.claim(player, id); require(duplicate.confirmed() && duplicate.reason().equals("saodg.native_xp.already") && xp(player) == before + amount, "Duplicate claim must not pay again");
        }
        require(player.getInventory().save(new ListTag()).equals(expectedInventory), "Only the original inventory plus one legitimate native first-attack gift may remain");
        var own = dungeon(player); own.remove("active_run"); own.remove("return_location"); own.remove("native_xp_receipts");
        require(own.equals(initialDungeon), "Native XP must not issue dungeon XP or material rewards");
        report.put("request", id.toString()); report.put("confirm_tick", server.getTickCount()); report.put("xp_after", xp(player));
        report.put("production_death_link", true); report.put("world_and_xp_journals_confirmed", true); report.put("player_file_xp_confirmed", true);
        report.put("duplicate_claims_already", 10); report.put("open_menu_rejected", true); report.put("inventory_and_dungeon_progress_preserved", true);
    }
    private void beginCleanup(MinecraftServer server, InstanceService runtime) throws Exception {
        report.put("cleanup_started", true); phase = 4; wait = 0;
        if (actor != null) { actor.player().containerMenu = actor.player().inventoryMenu; actor.player().setNoGravity(false); runtime.returnPlayer(actor.player()); }
        if (run != null && runtime.run(run.record.id) != null) { runtime.abort(run.record.id, "native_xp_pipeline_probe_finished"); }
    }
    private void finish(MinecraftServer server, InstanceService runtime) {
        if (done) { return; } done = true;
        try {
            if (run == null || runtime.run(run.record.id) == null) { enemies.forEach(enemy -> { if (!enemy.isRemoved()) { enemy.discard(); } }); }
            if (addedTicket && world != null) { world.setChunkForced(ticket.x, ticket.z, false); }
            if (actor != null && server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); }
        } catch (Throwable error) { report.put("cleanup_error", error.toString()); }
        finally { if (actor != null) { actor.channel().finishAndReleaseAll(); } }
        report.put("passed", failure == null && !report.containsKey("cleanup_error"));
        try {
            var path = Path.of("native-xp-pipeline-probe-" + UUID.randomUUID() + ".json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-XP-Pipeline").info("SAODG_NATIVE_XP_PIPELINE_RESULT {} {}", path, report);
        } catch (Exception error) { LoggerFactory.getLogger("SAODG-Native-XP-Pipeline").error("Private report write failed", error); }
    }
    private static CompoundTag state(MinecraftServer server) throws Exception {
        var state = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/state.nbt")).load(); DungeonWorldData.validate(state); return state;
    }
    private static NativeExperienceRecord journal(MinecraftServer server, UUID id) throws Exception {
        return NativeExperienceRecord.load(new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/native_xp").resolve(id.toString().substring(0, 2)).resolve(id + ".nbt")).load());
    }
    private static CompoundTag dungeon(ServerPlayer player) { return player.getPersistentData().getCompound("PlayerPersisted").getCompound("saodg").copy(); }
    private static int xp(ServerPlayer player) { return player.getPersistentData().getCompound("SaoProgress").getInt("xp"); }
    @SuppressWarnings("unchecked") private static Map<Object, Object> map(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<Object, Object>) field.get(owner);
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
