package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.integration.sao.SaoRescueHooks;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/** Disposable native actors, real player ticks and production rescue proof confirmation; no runtime admission bypass. */
final class NativeRescueProbe {
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final List<NativeOwnerProbe.Actor> actors = new ArrayList<>();
    private final List<InstanceService.RuntimeRun> runs = new ArrayList<>();
    private final List<ChunkPos> tickets = new ArrayList<>();
    private final Map<UUID, ListTag> inventories = new HashMap<>();
    private final Map<UUID, Integer> coins = new HashMap<>(), experience = new HashMap<>();
    private final Map<UUID, Integer> lastPlayerTick = new HashMap<>(), playerTicks = new HashMap<>();
    private int drivenConnectionTicks;
    private Class<?> social, teams, nativeData;
    private ServerLevel world;
    private Method tickDowned;
    private boolean done;
    private Throwable failure;
    private int ticks, phase, waited, began, resumed, restored;
    NativeRescueProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); MinecraftForge.EVENT_BUS.addListener(this::playerTick); }

    private void playerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player
                && actors.stream().anyMatch(actor -> actor.player() == player)) {
            lastPlayerTick.put(player.getUUID(), player.server.getTickCount());
            playerTicks.merge(player.getUUID(), 1, Integer::sum);
        }
    }

    /** Embedded channels have no socket listener to tick their play handler. Drive that normal
     * handler once per real server tick only when a natural player tick has not already occurred. */
    private void tickEmbeddedPlayers(MinecraftServer server) {
        for (var actor : actors) {
            var player = actor.player(); int before = playerTicks.getOrDefault(player.getUUID(), 0);
            if (lastPlayerTick.getOrDefault(player.getUUID(), -1) != server.getTickCount()) {
                player.connection.tick(); drivenConnectionTicks++;
                require(playerTicks.getOrDefault(player.getUUID(), 0) == before + 1, "Normal play handler must emit exactly one native player tick");
            }
        }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packNativeRescueAcceptance") || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            if (phase >= 1 && phase <= 6) { tickEmbeddedPlayers(server); }
            if (phase == 0) { setup(server, runtime); phase = 1; return; }
            if (phase == 1) { if (++waited < 10) { return; } begin(server, runtime); phase = 2; return; }
            if (phase >= 2 && phase <= 5) {
                require(runs.stream().allMatch(run -> runtime.run(run.record.id) == run && run.record.phase == RunPhase.EXPLORING
                        && run.record.deaths == 0 && run.record.eliminated.isEmpty()), "Downed/rescue must not count as death or end either run");
                var victim = actors.get(0).player(); var helper = actors.get(1).player(); var data = data(victim);
                int elapsed = server.getTickCount() - began;
                require(elapsed < 160, "Native player ticks did not finish rescue in the expected window");
                if (phase == 2) {
                    require(downed(victim), "Rescue completed before its native hold duration");
                    if (data.getInt("rescue") < 20) { return; }
                    require(data.getInt("rescue") == 20 && elapsed == 20, "Native rescue progress must advance once per actual server tick");
                    report.put("first_hold_ticks", elapsed); helper.setShiftKeyDown(false); phase = 3; return;
                }
                if (phase == 3) {
                    require(downed(victim) && data.getInt("rescue") == 0, "Releasing crouch must reset native rescue progress");
                    require(!hasProof(runs.get(0).record, helper.getUUID(), "rescue:" + victim.getUUID()), "Interrupted rescue must not grant participation");
                    report.put("interruption_tick", server.getTickCount()); helper.setShiftKeyDown(true); resumed = server.getTickCount(); phase = 4; return;
                }
                if (phase == 4) {
                    if (downed(victim)) { return; }
                    int held = server.getTickCount() - resumed;
                    require(held == 60 && victim.isAlive() && victim.getHealth() >= 6, "Successful rescue must use 60 real ticks and native health restoration");
                    restored = server.getTickCount(); report.put("successful_hold_ticks", held); report.put("rescued_health", victim.getHealth());
                    require(runs.get(0).record.deaths == 0 && !runs.get(0).record.confirmedPlayerDeaths.contains(victim.getUUID()), "Rescue must not become a confirmed death");
                    phase = 5; return;
                }
                if (server.getTickCount() <= restored + 1) { return; }
                var proof = "rescue:" + victim.getUUID(); var run = runs.get(0);
                require(hasProof(run.record, helper.getUUID(), proof)
                        && run.record.actions.getOrDefault(helper.getUUID(), 0) == 1, "Production next-tick confirmation must record exactly one rescue action");
                int count = run.record.actions.get(helper.getUUID());
                for (int i = 0; i < 10; i++) { runtime.encounters().candidateRescue(helper, victim); }
                report.put("rescue_proof", proof); report.put("action_count", count); phase = 6; return;
            }
            if (phase == 6) {
                if (++waited < 13) { return; }
                var helper = actors.get(1).player();
                require(runs.get(0).record.actions.getOrDefault(helper.getUUID(), 0) == 1, "Repeated notifications must not duplicate rescue contribution");
                for (int i = 0; i < actors.size(); i++) {
                    var player = actors.get(i).player();
                    require(player.getInventory().save(new ListTag()).equals(inventories.get(player.getUUID())) && xp(player) == experience.get(player.getUUID()), "Rescue must preserve inventory and native XP");
                    require(coins(player) == coins.get(player.getUUID()) + (i == 1 ? 1 : 0), "Only native rescuer receives the owner's one coin");
                    PlayerSaveBarrier.nativeFiles(server).save(player);
                }
                report.put("native_rescue_hook", SaoRescueHooks.health(server)); report.put("native_coin_delta", 1);
                report.put("embedded_connection_ticks", drivenConnectionTicks); report.put("native_player_ticks", new LinkedHashMap<>(playerTicks));
                report.put("inventory_and_xp_preserved", true); cleanup(runtime); return;
            }
            if (phase == 7) {
                require(++waited < 2400, "Production cleanup did not finish");
                if (runs.stream().anyMatch(run -> runtime.run(run.record.id) != null)) { return; }
                require(runtime.runs().isEmpty() && runtime.pendingReturns() == 0 && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "Both runs must clean up and release slots/returns");
                report.put("production_cleanup_complete", true); finish(server);
            }
        } catch (Throwable error) {
            if (failure == null) { failure = error; report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Native-Rescue").error("SAODG_NATIVE_RESCUE_FAILED", error); }
            try { if (phase != 7 && !runs.isEmpty()) { cleanup(runtime); } else { finish(server); } }
            catch (Throwable cleanup) { report.put("cleanup_error", cleanup.toString()); finish(server); }
        }
    }

    private void setup(MinecraftServer server, InstanceService runtime) throws Exception {
        require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
        require(server.getPlayerList().getPlayerCount() == 0 && runtime.runs().isEmpty() && runtime.healthy()
                && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "No real players, runs or occupied slots allowed");
        require(!SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get() && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER, "Formal gates must remain closed");
        social = Class.forName("cn.blockforge.generated.mod1cab0b39.SocialSystem"); nativeData = Class.forName("cn.blockforge.generated.mod1cab0b39.PlayerData");
        teams = Class.forName("com.sao.saomenu.party.SAOTeamManager");
        tickDowned = social.getDeclaredMethod("tickDowned", ServerPlayer.class, CompoundTag.class); tickDowned.setAccessible(true);
        world = Objects.requireNonNull(server.getLevel(InstanceServiceDimension.KEY));
        for (int i = 0; i < 3; i++) {
            var actor = NativeOwnerProbe.prepareActor(server, "dg_rescue_" + i); actors.add(actor); var player = actor.player();
            server.getPlayerList().placeNewPlayer(actor.connection(), player); player.setGameMode(GameType.SURVIVAL); player.setNoGravity(true);
            player.getInventory().clearContent(); var item = new ItemStack(Items.IRON_INGOT, 7); item.getOrCreateTag().putString("rescue_probe", player.getUUID().toString()); player.getInventory().setItem(0, item);
            inventories.put(player.getUUID(), player.getInventory().save(new ListTag()).copy()); coins.put(player.getUUID(), coins(player)); experience.put(player.getUUID(), xp(player));
        }
        for (int i = 1; i < 3; i++) {
            teams.getMethod("handleInvite", MinecraftServer.class, ServerPlayer.class, String.class).invoke(null, server, actors.get(0).player(), actors.get(i).player().getGameProfile().getName());
            teams.getMethod("handleInviteResponse", MinecraftServer.class, ServerPlayer.class, boolean.class).invoke(null, server, actors.get(i).player(), true);
        }
        seed(runtime, List.of(actors.get(0).player(), actors.get(1).player()), 81201);
        seed(runtime, List.of(actors.get(2).player()), 81202);
        runtime.checkpoint(); report.put("actors", actors.stream().map(actor -> actor.player().getUUID().toString()).toList());
        report.put("runs", runs.stream().map(run -> run.record.id.toString()).toList());
    }

    private void seed(InstanceService runtime, List<ServerPlayer> players, long seed) throws Exception {
        var allocatorField = InstanceService.class.getDeclaredField("allocator"); allocatorField.setAccessible(true); var allocator = (SlotAllocator) allocatorField.get(runtime);
        var id = UUID.randomUUID(); var lease = allocator.reserve(id, 2); var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(seed, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(id, lease.slot(), players.stream().map(ServerPlayer::getUUID).toList(), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true; record.discovered.add(0); record.completed.add(0);
        var run = new InstanceService.RuntimeRun(record, layout, snapshot); runs.add(run); map(runtime, "runs").put(id, run);
        var cell = layout.rooms().get(0).origin();
        var position = new BlockPos(lease.slot() * 1024 + cell.x() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + 24,
                70, cell.z() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + 24); var chunk = new ChunkPos(position);
        if (!world.getForcedChunks().contains(chunk.toLong())) { world.setChunkForced(chunk.x, chunk.z, true); tickets.add(chunk); }
        world.getChunk(chunk.x, chunk.z);
        for (int x = -3; x <= 3; x++) { for (int z = -3; z <= 3; z++) { world.setBlock(position.offset(x, -1, z), Blocks.STONE_BRICKS.defaultBlockState(), 2); } }
        for (int i = 0; i < players.size(); i++) {
            var player = players.get(i); map(runtime, "playerRuns").put(player.getUUID(), id); var back = ReturnLocation.capture(player).save();
            var marker = new CompoundTag(); marker.putUUID("id", player.getUUID()); marker.putUUID("run", id); marker.put("location", back.copy()); map(runtime, "returns").put(player.getUUID(), marker);
            var persisted = player.getPersistentData().getCompound("PlayerPersisted"); var own = persisted.getCompound("saodg"); own.putUUID("active_run", id); own.put("return_location", back.copy()); persisted.put("saodg", own); player.getPersistentData().put("PlayerPersisted", persisted);
            move(runtime, player, position.getX() + .5 + i, 70, position.getZ() + .5);
        }
        allocator.transition(lease.slot(), id, SlotAllocator.State.ACTIVE); runtime.encounters().entered(run);
    }

    private void begin(MinecraftServer server, InstanceService runtime) throws Exception {
        var victim = actors.get(0).player(); var helper = actors.get(1).player(); var foreign = actors.get(2).player();
        require(runtime.profiles().party(victim.getUUID()).value().onlineMembers().size() == 3, "All actors must share the real native social team");
        require(Boolean.TRUE.equals(social.getMethod("tryDown", ServerPlayer.class, net.minecraft.world.damagesource.DamageSource.class).invoke(null, victim, victim.damageSources().generic())), "Native tryDown rejected");
        require(downed(victim) && victim.isAlive() && !runtime.canAct(victim.getUUID()) && runtime.canAct(helper.getUUID()), "Downed body remains alive but cannot act");
        var home = foreign.position(); helper.setShiftKeyDown(false); foreign.setShiftKeyDown(true);
        move(runtime, foreign, victim.getX() - 1, victim.getY(), victim.getZ());
        require(!cn.saodg.api.SaodgApi.canSupport(foreign, victim), "Same social team must not authorize a foreign run body");
        tickDowned.invoke(null, victim, data(victim));
        require(data(victim).getInt("rescue") == 0 && data(victim).getString("rescuer").isEmpty() && downed(victim), "Actual native candidate loop must reject the only crouching foreign-run helper");
        move(runtime, foreign, home.x, home.y, home.z); foreign.setShiftKeyDown(false);
        require(cn.saodg.api.SaodgApi.canSupport(helper, victim), "The real same-run helper must retain native rescue permission");
        report.put("foreign_native_candidate_rejected", true); report.put("negative_control_handler_calls", 1);
        helper.setShiftKeyDown(true); began = server.getTickCount(); waited = 0;
    }

    private void cleanup(InstanceService runtime) throws Exception {
        phase = 7; waited = 0;
        for (var actor : actors) { actor.player().setShiftKeyDown(false); runtime.returnPlayer(actor.player()); actor.player().setNoGravity(false); }
        for (var run : runs) { if (runtime.run(run.record.id) != null) { runtime.abort(run.record.id, "native_rescue_probe_finished"); } }
    }
    private void finish(MinecraftServer server) {
        if (done) { return; } done = true;
        for (int i = actors.size() - 1; i >= 0; i--) {
            var actor = actors.get(i);
            try {
                if (teams != null) { teams.getMethod("clearPending", UUID.class).invoke(null, actor.player().getUUID()); teams.getMethod("handleLeave", MinecraftServer.class, ServerPlayer.class).invoke(null, server, actor.player()); }
                if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); }
            } catch (Throwable error) { report.put("cleanup_error", error.toString()); }
            finally { actor.channel().finishAndReleaseAll(); }
        }
        if (world != null) { tickets.forEach(chunk -> world.setChunkForced(chunk.x, chunk.z, false)); }
        report.put("passed", failure == null && !report.containsKey("cleanup_error"));
        try {
            var path = Path.of("native-rescue-probe-" + UUID.randomUUID() + ".json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-Rescue").info("SAODG_NATIVE_RESCUE_RESULT {} {}", path, report);
        } catch (Exception error) { LoggerFactory.getLogger("SAODG-Native-Rescue").error("Private report write failed", error); }
    }
    private CompoundTag data(ServerPlayer player) throws Exception { return (CompoundTag) nativeData.getMethod("get", Player.class).invoke(null, player); }
    private boolean downed(ServerPlayer player) throws Exception { return Boolean.TRUE.equals(social.getMethod("downed", Player.class).invoke(null, player)); }
    private int coins(ServerPlayer player) throws Exception { return (Integer) social.getMethod("coins", Player.class).invoke(null, player); }
    private int xp(ServerPlayer player) { return player.getPersistentData().getCompound("SaoProgress").getInt("xp"); }
    private boolean hasProof(RunRecord record, UUID actor, String proof) {
        for (var value : record.save().getList("members", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var member = (CompoundTag) value;
            if (member.getUUID("id").equals(actor)) { return member.getList("action_proofs", net.minecraft.nbt.Tag.TAG_STRING).stream().anyMatch(tag -> tag.getAsString().equals(proof)); }
        }
        return false;
    }
    private void move(InstanceService runtime, ServerPlayer player, double x, double y, double z) throws Exception {
        var method = InstanceService.class.getDeclaredMethod("controlledTeleport", ServerPlayer.class, ServerLevel.class, double.class, double.class, double.class, float.class, float.class); method.setAccessible(true);
        method.invoke(runtime, player, world, x, y, z, 0f, 0f);
    }
    @SuppressWarnings("unchecked") private static Map<Object, Object> map(Object owner, String name) throws Exception { var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<Object, Object>) field.get(owner); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
