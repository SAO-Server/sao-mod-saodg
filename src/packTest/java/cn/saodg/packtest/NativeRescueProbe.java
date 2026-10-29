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
    private final boolean reconnect = Boolean.getBoolean("saodg.packNativeRescueReconnectAcceptance");
    private final boolean edges = reconnect || Boolean.getBoolean("saodg.packNativeRescueEdgesAcceptance");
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
    private Boolean oldKeepInventory;
    private long watchdogBeforeLogout;
    private int offlineBegan, frozenCountdown, frozenPlayerTicks;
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
            var player = actor.player();
            if (server.getPlayerList().getPlayer(player.getUUID()) != player) { continue; }
            int before = playerTicks.getOrDefault(player.getUUID(), 0);
            if (lastPlayerTick.getOrDefault(player.getUUID(), -1) != server.getTickCount()) {
                player.connection.tick(); drivenConnectionTicks++;
                require(playerTicks.getOrDefault(player.getUUID(), 0) == before + 1, "Normal play handler must emit exactly one native player tick");
            }
        }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !(edges || Boolean.getBoolean("saodg.packNativeRescueAcceptance")) || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            if (phase >= 1 && phase <= 6 || phase >= 10 && phase <= 20 || phase >= 30 && phase <= 37) { tickEmbeddedPlayers(server); }
            if (phase >= 30) { tickReconnect(server, runtime); return; }
            if (phase >= 10) { tickEdges(server, runtime); return; }
            if (phase == 0) { setup(server, runtime); phase = 1; return; }
            if (phase == 1) {
                if (++waited < (edges ? 65 : 10)) { return; }
                if (reconnect) { down(actors.get(0).player(), server); phase = 30; }
                else if (edges) { beginEdges(server, runtime); } else { begin(server, runtime); phase = 2; }
                return;
            }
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
        report.put("mode", reconnect ? "reconnect" : edges ? "edges" : "timing");
        if (reconnect) { require(SaodgConfig.RECONNECT_WINDOW_TICKS.get() > 500, "Native reconnect case requires the existing long reconnect window"); }
        if (edges) {
            oldKeepInventory = world.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
            world.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(true, server);
        }
        for (int i = 0; i < (edges ? 4 : 3); i++) {
            var actor = NativeOwnerProbe.prepareActor(server, "dg_rescue_" + i); actors.add(actor); var player = actor.player();
            server.getPlayerList().placeNewPlayer(actor.connection(), player); player.setGameMode(GameType.SURVIVAL); player.setNoGravity(true);
            player.getInventory().clearContent(); var item = new ItemStack(Items.IRON_INGOT, 7); item.getOrCreateTag().putString("rescue_probe", player.getUUID().toString()); player.getInventory().setItem(0, item);
            inventories.put(player.getUUID(), player.getInventory().save(new ListTag()).copy()); coins.put(player.getUUID(), coins(player)); experience.put(player.getUUID(), xp(player));
        }
        for (int i = 1; i < actors.size(); i++) {
            teams.getMethod("handleInvite", MinecraftServer.class, ServerPlayer.class, String.class).invoke(null, server, actors.get(0).player(), actors.get(i).player().getGameProfile().getName());
            teams.getMethod("handleInviteResponse", MinecraftServer.class, ServerPlayer.class, boolean.class).invoke(null, server, actors.get(i).player(), true);
        }
        if (edges) { seed(runtime, actors.stream().map(NativeOwnerProbe.Actor::player).toList(), 81203); }
        else {
            seed(runtime, List.of(actors.get(0).player(), actors.get(1).player()), 81201);
            seed(runtime, List.of(actors.get(2).player()), 81202);
        }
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
                70, cell.z() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + 24);
        if (reconnect) {
            var entry = layout.rooms().get(0); var room = snapshot.rooms().get(entry.definitionId());
            position = cn.saodg.platform.forge.StructurePlacer.world(lease.slot(), entry, room, room.arrival());
        }
        var chunk = new ChunkPos(position);
        if (!world.getForcedChunks().contains(chunk.toLong())) { world.setChunkForced(chunk.x, chunk.z, true); tickets.add(chunk); }
        world.getChunk(chunk.x, chunk.z);
        for (int x = -3; x <= 3; x++) { for (int z = -3; z <= 3; z++) { world.setBlock(position.offset(x, -1, z), Blocks.STONE_BRICKS.defaultBlockState(), 2); } }
        for (int i = 0; i < players.size(); i++) {
            var player = players.get(i); map(runtime, "playerRuns").put(player.getUUID(), id); var back = ReturnLocation.capture(player).save();
            var marker = new CompoundTag(); marker.putUUID("id", player.getUUID()); marker.putUUID("run", id); marker.put("location", back.copy()); map(runtime, "returns").put(player.getUUID(), marker);
            var persisted = player.getPersistentData().getCompound("PlayerPersisted"); var own = persisted.getCompound("saodg"); own.putUUID("active_run", id); own.put("return_location", back.copy()); persisted.put("saodg", own); player.getPersistentData().put("PlayerPersisted", persisted);
            move(runtime, player, position.getX() + .5 + i, position.getY(), position.getZ() + .5);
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
        if (edges) {
            for (int i = 0; i < actors.size(); i++) {
                var actor = actors.get(i);
                if (reconnect && actor.player().server.getPlayerList().getPlayer(actor.player().getUUID()) != actor.player()) {
                    reconnectActor(i, actor.player().server); actor = actors.get(i);
                }
                if (!actor.player().isAlive()) {
                    var player = actor.player().server.getPlayerList().respawn(actor.player(), false);
                    player.connection.player = player;
                    actors.set(i, new NativeOwnerProbe.Actor(player, actor.channel(), actor.connection()));
                }
            }
        }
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
        if (oldKeepInventory != null) { world.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(oldKeepInventory, server); }
        report.put("passed", failure == null && !report.containsKey("cleanup_error"));
        try {
            var path = Path.of("native-rescue-probe-" + UUID.randomUUID() + ".json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-Rescue").info("SAODG_NATIVE_RESCUE_RESULT {} {}", path, report);
        } catch (Exception error) { LoggerFactory.getLogger("SAODG-Native-Rescue").error("Private report write failed", error); }
    }
    private void beginEdges(MinecraftServer server, InstanceService runtime) throws Exception {
        var victim = actors.get(0).player();
        require(((net.minecraftforge.common.ForgeConfigSpec.BooleanValue) Class.forName("cn.blockforge.generated.mod1cab0b39.SaoConfig").getField("CRYSTALS").get(null)).get(), "Native crystals must be enabled for this case");
        var item = (net.minecraft.world.item.Item) Class.forName("cn.blockforge.generated.mod1cab0b39.GeneratedMod").getMethod("item", String.class).invoke(null, "revival_crystal");
        victim.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(item));
        victim.invulnerableTime = 0; boolean accepted = victim.hurt(victim.damageSources().generic(), 100000);
        report.put("crystal_native_state", Map.of("hurt_returned", accepted, "health", victim.getHealth(), "alive", victim.isAlive(),
                "downed", downed(victim), "remaining_items", victim.getOffhandItem().getCount()));
        require(victim.isAlive() && victim.getHealth() == 10 && !downed(victim) && victim.getOffhandItem().isEmpty(), "Actual lethal damage must consume one native revival crystal, restore 10 health and avoid downed state");
        report.put("native_crystal_consumed", 1); report.put("crystal_health", victim.getHealth());
        began = server.getTickCount(); phase = 10;
    }
    private void down(ServerPlayer player, MinecraftServer server) throws Exception {
        require(Boolean.TRUE.equals(social.getMethod("tryDown", ServerPlayer.class, net.minecraft.world.damagesource.DamageSource.class)
                .invoke(null, player, player.damageSources().generic())), "Native tryDown rejected edge setup");
        require(data(player).getInt("downed") == 200 && player.isAlive(), "Native downed window must start at its real 200 ticks");
        began = server.getTickCount();
    }
    private void tickEdges(MinecraftServer server, InstanceService runtime) throws Exception {
        var victim = actors.get(0).player(); var helper = actors.get(1).player(); var replacement = actors.get(2).player(); var run = runs.get(0);
        require(runtime.run(run.record.id) == run && run.record.phase == RunPhase.EXPLORING, "Living helpers must keep the edge-test run active");
        if (phase <= 16) { require(run.record.deaths == 0 && run.record.eliminated.isEmpty(), "Crystal and all rescues must avoid confirmed deaths"); }
        switch (phase) {
            case 10 -> {
                if (server.getTickCount() - began < 2) { return; }
                require(run.record.actions.isEmpty(), "A consumed self-revival crystal is not a teammate rescue proof");
                victim.removeAllEffects(); down(victim, server); phase = 11;
            }
            case 11 -> {
                require(victim.isAlive() && downed(victim), "Unassisted countdown must stay downed before final rescue");
                if (data(victim).getInt("downed") > 60) { return; }
                require(data(victim).getInt("downed") == 60 && server.getTickCount() - began == 140, "Schedule rescue at exactly the last 60 native ticks");
                helper.setShiftKeyDown(true); resumed = server.getTickCount(); phase = 12;
            }
            case 12 -> {
                int held = server.getTickCount() - resumed;
                require(held <= 60 && victim.isAlive(), "The final-tick successful rescue must not fall through into native timeout damage");
                if (downed(victim)) { return; }
                require(held == 60 && victim.getHealth() >= 6, "Rescue must finish at original countdown zero, without shortening its hold");
                report.put("final_tick_rescue_elapsed", server.getTickCount() - began); report.put("final_tick_rescue_hold", held);
                report.put("final_tick_hook", SaoRescueHooks.health(server)); helper.setShiftKeyDown(false); restored = server.getTickCount(); phase = 13;
            }
            case 13 -> {
                if (server.getTickCount() - restored < 2) { return; }
                require(run.record.actions.getOrDefault(helper.getUUID(), 0) == 1, "Final-tick rescue must confirm exactly once");
                down(victim, server); helper.setShiftKeyDown(true); resumed = server.getTickCount(); phase = 14;
            }
            case 14 -> {
                if (server.getTickCount() - resumed < 20) { return; }
                require(downed(victim) && data(victim).getInt("rescue") == 20, "First rescuer needs exactly 20 real ticks before handover");
                helper.setShiftKeyDown(false); replacement.setShiftKeyDown(true); resumed = server.getTickCount(); phase = 15;
            }
            case 15 -> {
                int held = server.getTickCount() - resumed;
                if (held == 1) {
                    require(data(victim).getInt("rescue") == 1 && data(victim).getString("rescuer").equals(replacement.getUUID().toString()), "Changing rescuer must reset to one, without inheriting the prior 20 ticks");
                    report.put("handover_reset", 1);
                }
                require(held <= 60 && victim.isAlive(), "Replacement rescuer must finish within its own 60 ticks");
                if (downed(victim)) { return; }
                require(held == 60, "Replacement rescuer must hold all 60 real ticks");
                replacement.setShiftKeyDown(false); report.put("replacement_hold_ticks", held); restored = server.getTickCount(); phase = 16;
            }
            case 16 -> {
                if (server.getTickCount() - restored < 2) { return; }
                require(run.record.actions.getOrDefault(helper.getUUID(), 0) == 1 && run.record.actions.getOrDefault(replacement.getUUID(), 0) == 1,
                        "Interrupted helper must get no extra proof; successful replacement receives its own proof");
                down(victim, server); phase = 17;
            }
            case 17 -> {
                int elapsed = server.getTickCount() - began; require(elapsed <= 200, "Native timeout damage did not finish on time");
                if (victim.isAlive()) { require(downed(victim), "Unrescued body must remain downed until native final death"); return; }
                require(elapsed == 200 && !downed(victim), "Unassisted native final death must occur exactly at countdown zero");
                report.put("native_final_death_ticks", elapsed); report.put("native_final_death_hook", SaoRescueHooks.health(server)); restored = server.getTickCount(); phase = 18;
            }
            case 18 -> {
                if (server.getTickCount() - restored < 2) { return; }
                require(run.record.deaths == 1 && run.record.confirmedPlayerDeaths.equals(Set.of(victim.getUUID())) && run.record.eliminated.contains(victim.getUUID()), "Only the actual native timeout must confirm one final player death");
                var administrative = actors.get(3).player(); administrative.invulnerableTime = 0;
                administrative.hurt(administrative.damageSources().genericKill(), Float.MAX_VALUE);
                require(!administrative.isAlive(), "Negative control must actually die from ordinary administrative generic_kill");
                restored = server.getTickCount(); phase = 19;
            }
            case 19 -> {
                if (server.getTickCount() - restored < 2) { return; }
                require(run.record.deaths == 1 && !run.record.confirmedPlayerDeaths.contains(actors.get(3).player().getUUID()), "Generic-kill outside the native timeout call must retain the old administrative exclusion");
                report.put("confirmed_deaths", run.record.deaths); report.put("administrative_kill_excluded", true);
                for (int i : new int[] {0, 3}) {
                    var actor = actors.get(i); var player = server.getPlayerList().respawn(actor.player(), false); player.connection.player = player;
                    actors.set(i, new NativeOwnerProbe.Actor(player, actor.channel(), actor.connection()));
                }
                restored = server.getTickCount(); phase = 20;
            }
            case 20 -> {
                if (server.getTickCount() - restored < 3) { return; }
                report.put("respawn_projection", Map.of("dimension", victim.level().dimension().location().toString(),
                        "owns_run", runtime.runForPlayer(victim.getUUID()) != null, "eliminated", run.record.eliminated.contains(victim.getUUID()),
                        "read_only_review", runtime.viewingRunForPlayer(victim.getUUID()) == run));
                require(runtime.runForPlayer(victim.getUUID()) == null && !victim.level().dimension().equals(InstanceServiceDimension.KEY)
                        && run.record.eliminated.contains(victim.getUUID()) && runtime.viewingRunForPlayer(victim.getUUID()) == run,
                        "Confirmed-dead respawn must return outside, lose active instance membership and retain only the casualty review");
                for (int i = 0; i < actors.size(); i++) {
                    var player = actors.get(i).player();
                    require(player.getInventory().save(new ListTag()).equals(inventories.get(player.getUUID())) && xp(player) == experience.get(player.getUUID()), "All crystals/rescues/deaths/respawns must preserve the declared inventory and native XP baseline");
                    require(coins(player) == coins.get(player.getUUID()) + (i == 1 || i == 2 ? 1 : 0), "Only the two successful native rescuers may receive one coin each");
                    PlayerSaveBarrier.nativeFiles(server).save(player);
                }
                report.put("respawn_return_and_assets", true); report.put("embedded_connection_ticks", drivenConnectionTicks);
                cleanup(runtime);
            }
            default -> throw new IllegalStateException("Unknown native rescue edge phase " + phase);
        }
    }
    private void disconnectActor(int index, MinecraftServer server) {
        var actor = actors.get(index);
        require(server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player(), "Only the current fixture body may log out");
        server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
    }
    private void reconnectActor(int index, MinecraftServer server) throws Exception {
        var old = actors.get(index);
        require(server.getPlayerList().getPlayer(old.player().getUUID()) == null, "A duplicate fixture login is forbidden");
        var actor = NativeOwnerProbe.prepareActor(server, old.player().getUUID(), old.player().getGameProfile().getName());
        actors.set(index, actor); server.getPlayerList().placeNewPlayer(actor.connection(), actor.player()); actor.player().setNoGravity(true);
        require(actor.player() != old.player() && cn.saodg.api.SaodgApi.runId(old.player()) == null,
                "The disconnected body must never inherit the new body's managed identity");
    }
    /** Real native player data, real PlayerList logout/login and production reconnect/confirmation.
     * Only the initial exploring run and safe entry platform are seeded; admission and map generation are out of scope. */
    private void tickReconnect(MinecraftServer server, InstanceService runtime) throws Exception {
        var victim = actors.get(0).player(); var helper = actors.get(1).player(); var run = runs.get(0); var id = victim.getUUID();
        require(runtime.run(run.record.id) == run && run.record.phase == RunPhase.EXPLORING, "Online helpers must keep the reconnect run active");
        if (phase <= 33) { require(run.record.deaths == 0 && run.record.eliminated.isEmpty(), "A disconnected downed member or rescued member is not a confirmed death"); }
        switch (phase) {
            case 30 -> {
                if (server.getTickCount() - began < 10) { return; }
                require(downed(victim) && run.downedSince.containsKey(id), "Production must observe the actual native downed state before logout");
                watchdogBeforeLogout = run.downedSince.get(id); frozenCountdown = data(victim).getInt("downed");
                frozenPlayerTicks = playerTicks.get(id); offlineBegan = server.getTickCount(); disconnectActor(0, server);
                require(run.disconnectedSince.containsKey(id), "Real logout must record the production watchdog pause");
                report.put("countdown_at_logout", frozenCountdown); phase = 31;
            }
            case 31 -> {
                require(server.getPlayerList().getPlayer(id) == null && playerTicks.get(id) == frozenPlayerTicks
                        && data(victim).getInt("downed") == frozenCountdown, "An offline body must receive no player ticks or native countdown updates");
                int offline = server.getTickCount() - offlineBegan;
                if (offline < 420) { return; }
                require(offline == 420, "Reconnect must use 420 actual server ticks beyond the old watchdog deadline");
                reconnectActor(0, server); victim = actors.get(0).player();
                require(downed(victim) && data(victim).getInt("downed") == frozenCountdown && victim.isAlive(), "Actual login must load the saved native downed countdown without resetting it");
                long shifted = run.downedSince.get(id) - watchdogBeforeLogout;
                require(shifted == offline && !run.disconnectedSince.containsKey(id), "Watchdog must preserve prior online age and exclude exactly the offline interval");
                require(cn.saodg.api.SaodgApi.runId(victim).equals(run.record.id) && !runtime.canAct(id)
                        && cn.saodg.api.SaodgApi.canSupport(helper, victim), "The new downed body must regain this instance and native rescue permission only");
                report.put("offline_ticks", offline); report.put("watchdog_shift", shifted);
                report.put("countdown_after_login", data(victim).getInt("downed"));
                helper.setShiftKeyDown(true); resumed = server.getTickCount(); phase = 32;
            }
            case 32 -> {
                int held = server.getTickCount() - resumed;
                require(held <= 60 && victim.isAlive(), "Reconnected downed body must survive the normal native rescue hold");
                if (downed(victim)) { return; }
                require(held == 60 && victim.getHealth() >= 6, "Reconnected native rescue must require 60 fresh real ticks");
                helper.setShiftKeyDown(false); restored = server.getTickCount(); report.put("reconnect_rescue_ticks", held); phase = 33;
            }
            case 33 -> {
                if (server.getTickCount() - restored < 2) { return; }
                require(run.record.actions.getOrDefault(helper.getUUID(), 0) == 1 && hasProof(run.record, helper.getUUID(), "rescue:" + id),
                        "Production must confirm the reconnected rescue once");
                for (int i = 0; i < 10; i++) { runtime.encounters().candidateRescue(helper, victim); }
                down(victim, server); phase = 34;
            }
            case 34 -> {
                int elapsed = server.getTickCount() - began; require(elapsed <= 200, "Second native down must finish at its real deadline");
                if (victim.isAlive()) { require(downed(victim), "Unrescued member must stay downed until actual final death"); return; }
                require(elapsed == 200 && !downed(victim), "Native timeout after reconnect must cause actual final death at 200 ticks");
                report.put("final_death_ticks", elapsed); restored = server.getTickCount(); phase = 35;
            }
            case 35 -> {
                if (server.getTickCount() - restored < 2) { return; }
                require(run.record.deaths == 1 && run.record.confirmedPlayerDeaths.equals(Set.of(id)) && run.record.eliminated.contains(id)
                        && run.record.actions.getOrDefault(helper.getUUID(), 0) == 1, "Rescue duplicates must not add credit; only actual final death counts once");
                var actor = actors.get(0); var player = server.getPlayerList().respawn(victim, false); player.connection.player = player;
                actors.set(0, new NativeOwnerProbe.Actor(player, actor.channel(), actor.connection())); restored = server.getTickCount(); phase = 36;
            }
            case 36 -> {
                if (server.getTickCount() - restored < 3) { return; }
                require(runtime.runForPlayer(id) == null && !victim.level().dimension().equals(InstanceServiceDimension.KEY), "Final-dead respawn must return outside before reconnect");
                disconnectActor(0, server); reconnectActor(0, server); restored = server.getTickCount(); phase = 37;
            }
            case 37 -> {
                if (server.getTickCount() - restored < 3) { return; }
                require(run.record.deaths == 1 && run.record.eliminated.contains(id) && runtime.runForPlayer(id) == null
                        && cn.saodg.api.SaodgApi.runId(victim) == null && runtime.viewingRunForPlayer(id) == run
                        && !victim.level().dimension().equals(InstanceServiceDimension.KEY), "Actual eliminated-member login must retain only the casualty review, without re-entering combat");
                for (int i = 0; i < actors.size(); i++) {
                    var player = actors.get(i).player();
                    require(player.getInventory().save(new ListTag()).equals(inventories.get(player.getUUID())) && xp(player) == experience.get(player.getUUID()), "Both actual logins, rescue, final death and respawn must preserve inventory and native XP");
                    require(coins(player) == coins.get(player.getUUID()) + (i == 1 ? 1 : 0), "Only the native rescuer may receive its one owner coin");
                    PlayerSaveBarrier.nativeFiles(server).save(player);
                }
                report.put("confirmed_deaths", run.record.deaths); report.put("rescue_actions", run.record.actions.get(helper.getUUID()));
                report.put("eliminated_reconnect_read_only", true); report.put("inventory_and_xp_preserved", true);
                report.put("native_coin_delta", 1); report.put("embedded_connection_ticks", drivenConnectionTicks);
                report.put("native_rescue_hook", SaoRescueHooks.health(server)); cleanup(runtime);
            }
            default -> throw new IllegalStateException("Unknown native reconnect phase " + phase);
        }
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
