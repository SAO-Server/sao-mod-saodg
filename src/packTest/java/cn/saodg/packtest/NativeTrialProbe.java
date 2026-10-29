package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.SentinelStages;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/** Real generated main-route cycle in the authorized private pack; never added to the runtime JAR. */
final class NativeTrialProbe {
    final List<NativeOwnerProbe.Actor> actors = new ArrayList<>();
    private final Map<UUID, Integer> lastPlayerTick = new HashMap<>(), initialXp = new HashMap<>();
    final Map<String, Object> report = new LinkedHashMap<>();
    InstanceService.RuntimeRun run;
    private Class<?> teams;
    private Boolean oldKeep;
    private int ticks, phase, phaseSince, attacker, drivenTicks, keepAliveReplies, teleportReplies;
    private boolean done, portalObserved;
    private Throwable failure;

    NativeTrialProbe() {
        this(true);
    }

    NativeTrialProbe(boolean registerServerTick) {
        if (registerServerTick) { MinecraftForge.EVENT_BUS.addListener(this::tick); }
        MinecraftForge.EVENT_BUS.addListener((TickEvent.PlayerTickEvent event) -> {
            if (!done && event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player
                    && actors.stream().anyMatch(actor -> actor.player() == player)) {
                lastPlayerTick.put(player.getUUID(), player.server.getTickCount());
            }
        });
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packNativeTrialAcceptance") || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            drivePlayers(server);
            if (phase == 0) { setup(server, runtime); return; }
            require(server.getTickCount() - phaseSince < (phase == 3 ? 3600 : 6000), "Native trial phase timed out: " + phase);
            if (phase == 3) {
                if (run != null && runtime.run(run.record.id) != null) { return; }
                require(runtime.runs().isEmpty() && runtime.pendingReturns() == 0
                        && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "Production cleanup incomplete");
                if (failure == null) { verifyReturned(server, runtime); }
                report.put("production_cleanup_complete", true); finish(server); return;
            }
            require(runtime.run(run.record.id) == run && run.record.reason.isEmpty(), "Run aborted: " + run.record.reason);
            if (run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY) { return; }
            if (phase == 1) {
                require(run.record.phase == RunPhase.EXPLORING && run.placer.ticketCount() > 0, "Actual generation/admission failed");
                for (var actor : actors) { require(runtime.runForPlayer(actor.player().getUUID()) == run
                        && actor.player().level().dimension().equals(InstanceServiceDimension.KEY), "Both native members must actually enter"); }
                report.put("actual_generation_and_entry", true); report.put("placement_remaining", run.placer.remaining());
                phase = 2;
            }
            if (server.getTickCount() % 5 != 0) { return; }
            if (run.record.phase == RunPhase.SETTLING) {
                require(portalObserved && run.rewardChest != null, "Boss completion must retain the reward scene");
                require(run.record.completed.contains(run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow().index()), "Boss not confirmed cleared");
                for (var actor : actors) {
                    require(runtime.rewards().offers(actor.player().getUUID()).stream().noneMatch(offer -> offer.runId().equals(run.record.id)), "Disabled success rewards must remain disabled");
                    require(runtime.resultSummaries(actor.player().getUUID(), 100).stream().map(value -> (net.minecraft.nbt.CompoundTag) value)
                            .anyMatch(value -> value.getUUID("id").equals(run.record.id) && value.getString("outcome").equals("COMPLETED")), "Missing own successful result");
                }
                report.put("boss_and_successful_history", true); report.put("success_rewards_disabled", true);
                beginCleanup(server, runtime); return;
            }
            if (run.record.phase == RunPhase.BOSS_ACTIVE) { boss(runtime); return; }
            require(run.record.phase == RunPhase.EXPLORING || run.record.phase == RunPhase.BOSS_READY, "Unexpected phase: " + run.record.phase);
            explore(runtime);
        } catch (Throwable error) {
            if (failure == null) { failure = error; report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Native-Trial").error("SAODG_NATIVE_TRIAL_FAILED", error); }
            try { if (phase != 3 && run != null && runtime.run(run.record.id) != null) { beginCleanup(server, runtime); }
                else { finish(server); } }
            catch (Throwable cleanup) { report.put("cleanup_error", cleanup.toString()); finish(server); }
        }
    }

    private void setup(MinecraftServer server, InstanceService runtime) throws Exception {
        require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
        require(server.getPlayerList().getPlayerCount() == 0 && runtime.healthy() && runtime.runs().isEmpty()
                && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "No players or occupied slots allowed");
        require(!SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get() && !SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get()
                && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && !SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get()
                && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER && SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get(), "Private disk gates/preset changed");
        require(runtime.nativeExperienceAvailable(), "Native XP owner unavailable");
        oldKeep = server.overworld().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        server.overworld().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        prepareTeam(server, runtime, "dg_trial_", 0);
    }

    void drivePlayers(MinecraftServer server) {
        for (var actor : actors) {
            var player = actor.player();
            if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
                player.getAbilities().invulnerable = true;
                replyKeepAlive(actor);
                if (lastPlayerTick.getOrDefault(player.getUUID(), -1) != server.getTickCount()) {
                    player.connection.tick(); drivenTicks++;
                    require(lastPlayerTick.getOrDefault(player.getUUID(), -1) == server.getTickCount(), "Missing native player tick");
                }
                replyKeepAlive(actor);
            }
        }
    }

    private void replyKeepAlive(NativeOwnerProbe.Actor actor) {
        actor.channel().runPendingTasks();
        Object packet;
        while ((packet = actor.channel().readOutbound()) != null) {
            try {
                if (packet instanceof ClientboundKeepAlivePacket keepAlive) {
                    actor.player().connection.handleKeepAlive(new ServerboundKeepAlivePacket(keepAlive.getId())); keepAliveReplies++;
                } else if (packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket position) {
                    actor.player().connection.handleAcceptTeleportPacket(new net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket(position.getId())); teleportReplies++;
                }
            } finally { io.netty.util.ReferenceCountUtil.release(packet); }
        }
    }

    void prepareTeam(MinecraftServer server, InstanceService runtime, String prefix, long seed) throws Exception {
        prepareTeam(server, runtime, prefix, seed, 2);
    }
    void prepareTeam(MinecraftServer server, InstanceService runtime, String prefix, long seed, int size) throws Exception {
        prepareTeam(server, runtime, prefix, seed, size, "trial");
    }
    void prepareTeam(MinecraftServer server, InstanceService runtime, String prefix, long seed, int size, String difficulty) throws Exception {
        require(size >= 1 && size <= 4, "Unsupported private party size");
        teams = Class.forName("com.sao.saomenu.party.SAOTeamManager");
        for (int i = 0; i < size; i++) {
            var actor = NativeOwnerProbe.prepareActor(server, prefix + i); actors.add(actor);
            server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
            initialXp.put(actor.player().getUUID(), xp(actor.player()));
            require(runtime.profiles().downed(actor.player().getUUID()).known() && !runtime.profiles().downed(actor.player().getUUID()).value(), "Native profile unavailable");
        }
        var owner = actors.get(0).player();
        require(actors.stream().allMatch(actor -> ReturnLocation.safe(server.overworld(), actor.player().getX(), actor.player().getY(), actor.player().getZ())), "Native login must provide safe original return points");
        for (int index = 1; index < size; index++) {
            var guest = actors.get(index).player();
            teams.getMethod("handleInvite", MinecraftServer.class, ServerPlayer.class, String.class).invoke(null, server, owner, guest.getGameProfile().getName());
            teams.getMethod("handleInviteResponse", MinecraftServer.class, ServerPlayer.class, boolean.class).invoke(null, server, guest, true);
        }
        var party = runtime.profiles().party(owner.getUUID());
        require(party.known() && new HashSet<>(party.value().onlineMembers()).equals(actors.stream().map(actor -> actor.player().getUUID()).collect(java.util.stream.Collectors.toSet())), "Native social party mismatch");
        report.put("party_size", size);
        report.put("native_party", party.value()); report.put("actors", actors.stream().map(actor -> actor.player().getUUID().toString()).toList());
        // Permit only this synchronous test admission. Restore before any server tick or external connection.
        // Do not save the Forge spec, enable success rewards, bypass asset checks or seed a runtime record.
        boolean previousEntry = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true);
        try {
            var lobby = runtime.createLobby(owner, difficulty);
            for (int index = 1; index < size; index++) { var guest = actors.get(index).player(); runtime.invite(owner, guest); runtime.joinLobby(guest, owner.getUUID()); }
            lobby = runtime.lobbyFor(owner.getUUID());
            for (var actor : actors) { runtime.confirm(actor.player(), lobby.revision()); }
            run = runtime.run(runtime.startLobby(owner, lobby.revision(), seed));
        } finally { SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(previousEntry); }
        require(run != null && !run.record.rewardsEnabled && run.record.members.size() == size, "Native party admission size mismatch");
        report.put("difficulty", difficulty);
        report.put("run", run.record.id.toString()); report.put("scope", "native_generated_party_main_route_high_damage_teleport_driver_not_remote_client_or_balance");
        phase = 1; phaseSince = server.getTickCount();
    }

    void explore(InstanceService runtime) throws Exception {
        if (actors.stream().anyMatch(actor -> !runtime.canAct(actor.player().getUUID()))) { return; }
        var player = actors.get(0).player(); var current = runtime.encounters().roomAt(run, player.blockPosition());
        require(current != null, "Leader outside generated room");
        for (var registration : run.record.managed.values()) {
            var entity = player.server.getLevel(InstanceServiceDimension.KEY).getEntity(registration.id());
            if (entity instanceof Mob mob) { mob.setNoAi(true); }
            if (registration.room() == current.index() && registration.required() && entity instanceof LivingEntity living && living.isAlive()) { hurt(runtime, living); return; }
        }
        if (!run.record.completed.contains(current.index())) { return; }
        var route = run.bloodRoute.rooms(); int step = route.indexOf(current.index()); require(step >= 0, "Leader left the main route");
        if (step == route.size() - 1) { portal(runtime, current); return; }
        int next = route.get(step + 1); var link = run.layout.links().stream().filter(edge -> edge.a() == current.index() && edge.b() == next || edge.b() == current.index() && edge.a() == next).findFirst().orElseThrow();
        if (runtime.encounters().isLinkLocked(run, link)) {
            var port = RoomGeometry.doorway(Layout.port(current, link.a() == current.index() ? link.portA() : link.portB()), false);
            var origin = StructurePlacer.origin(run.record.slot, current);
            var marker = origin.offset((port.min().x() + port.max().x()) / 2, port.min().y() + 1, (port.min().z() + port.max().z()) / 2);
            double x = marker.getX() + .5 - port.facing().dx * 2, y = origin.getY() + port.min().y(), z = marker.getZ() + .5 - port.facing().dz * 2;
            var level = player.server.getLevel(InstanceServiceDimension.KEY);
            require(ReturnLocation.safe(level, x, y, z), "No safe floor before the main gate");
            player.teleportTo(level, x, y, z, 0, 0);
            require(runtime.encounters().roomInteraction().reachable(player, marker) && runtime.encounters().interact(player, marker), "Actual main gate interaction rejected");
            require(!runtime.encounters().isLinkLocked(run, link), "Main gate did not spend its clear key");
        }
        for (var actor : actors) { runtime.teleportToRoom(run, actor.player(), next); }
    }

    private void portal(InstanceService runtime, Layout.PlacedRoom blood) throws Exception {
        require(run.record.phase == RunPhase.BOSS_READY && run.record.keys == 1, "Blood waves did not open the portal");
        var link = run.layout.links().stream().filter(Layout.Link::bossLock).findFirst().orElseThrow();
        var port = RoomGeometry.port(Layout.port(blood, link.a() == blood.index() ? link.portA() : link.portB()));
        var origin = StructurePlacer.origin(run.record.slot, blood).offset(-port.facing().dx, 0, -port.facing().dz);
        var marker = origin.offset((port.min().x() + port.max().x()) / 2, port.min().y(), (port.min().z() + port.max().z()) / 2);
        var player = actors.get(0).player();
        player.teleportTo(player.server.getLevel(InstanceServiceDimension.KEY), marker.getX() + .5, marker.getY(), marker.getZ() + .5, 0, 0);
        if (run.record.phase == RunPhase.BOSS_READY) { require(runtime.encounters().enterBossPortal(player, marker), "Actual portal contact rejected"); }
        require(run.record.phase == RunPhase.BOSS_ACTIVE && run.record.keys == 0, "Portal did not start boss");
        for (var actor : actors) { require(runtime.encounters().roomAt(run, actor.player().blockPosition()).kind() == Layout.Kind.BOSS, "Native party member did not transfer to separate arena"); }
        portalObserved = true; report.put("blood_and_party_portal", true);
    }

    void boss(InstanceService runtime) throws Exception {
        if (actors.stream().anyMatch(actor -> !runtime.canAct(actor.player().getUUID()))) { return; }
        var room = run.layout.rooms().stream().filter(placed -> placed.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var state = runtime.encounters().rooms(run.record.id).get(room.index()); if (state == null || state.boss == null) { return; }
        for (var registration : run.record.managed.values()) {
            var entity = actors.get(0).player().server.getLevel(InstanceServiceDimension.KEY).getEntity(registration.id());
            if (registration.room() == room.index() && !registration.boss() && registration.required() && entity instanceof LivingEntity living && living.isAlive()) { hurt(runtime, living); return; }
        }
        if (state.boss.stages.phase() == SentinelStages.Phase.SEALS) {
            var definition = run.snapshot.rooms().get(room.definitionId());
            for (int seal = 0; seal < 2; seal++) { if (!state.boss.stages.seals().contains(seal)) {
                click(runtime, actors.get(seal % actors.size()).player(), StructurePlacer.world(run.record.slot, room, definition, definition.bossSeals().get(seal))); return;
            } }
        } else {
            var entity = actors.get(0).player().server.getLevel(InstanceServiceDimension.KEY).getEntity(state.boss.entity);
            if (entity instanceof LivingEntity living && living.isAlive()) { hurt(runtime, living); }
        }
    }

    void hurt(InstanceService runtime, LivingEntity target) {
        var player = actors.get(attacker++ % actors.size()).player();
        if (!runtime.canAct(player.getUUID())) { return; }
        if (run.record.nativeEntities) {
            double yaw = Math.toRadians(target.getYRot());
            var behind = target.position().add(Math.sin(yaw) * 2.5, 0, -Math.cos(yaw) * 2.5);
            if (ReturnLocation.safe(player.serverLevel(), behind.x, behind.y, behind.z)) {
                player.setPos(behind); runtime.encounters().authorizedSkillLocation(run, player);
            }
        }
        target.invulnerableTime = 0; target.hurt(target.damageSources().playerAttack(player), 100000);
    }

    private void click(InstanceService runtime, ServerPlayer player, BlockPos marker) throws Exception {
        var level = player.server.getLevel(InstanceServiceDimension.KEY);
        for (double[] approach : new double[][] {{0, 0, 1.75}, {1.75, 0, 0}, {0, 0, -1.75}, {-1.75, 0, 0}, {0, 1, 0}}) {
            double x = marker.getX() + .5 + approach[0], y = marker.getY() + approach[1], z = marker.getZ() + .5 + approach[2];
            if (!ReturnLocation.safe(level, x, y, z)) { continue; }
            player.teleportTo(level, x, y, z, 0, 0);
            if (runtime.encounters().roomInteraction().reachable(player, marker)) { require(runtime.encounters().interact(player, marker), "Actual block interaction rejected"); return; }
        }
        throw new IllegalStateException("No safe visible approach: " + marker);
    }

    private void beginCleanup(MinecraftServer server, InstanceService runtime) throws Exception {
        if (failure != null) { runtime.abort(run.record.id, "native_trial_fixture_failure"); }
        else { for (var actor : actors) { runtime.leave(actor.player()); } }
        phase = 3; phaseSince = server.getTickCount();
    }

    void verifyReturned(MinecraftServer server, InstanceService runtime) {
        var amounts = new LinkedHashMap<String, Integer>(); int links = 0;
        for (var actor : actors) {
            var player = actor.player(); int earned = 0;
            for (UUID id : run.record.nativeExperienceLinks.values()) {
                var entry = runtime.nativeExperience().entry(id);
                require(entry != null && entry.state == NativeExperienceRecord.State.CONFIRMED, "Native XP was not confirmed by actual player-file save");
                if (entry.player.equals(player.getUUID())) { earned += entry.amount; links++; }
            }
            require(player.level() == server.overworld() && xp(player) == initialXp.get(player.getUUID()) + earned, "Native XP or original world return mismatch");
            require(runtime.nativeExperience().pending(player.getUUID()) == 0, "Native XP pending after cleanup");
            amounts.put(player.getUUID().toString(), earned);
        }
        require(links > 0, "No actual native XP death links observed");
        report.put("confirmed_native_xp_links", links); report.put("native_xp_earned", amounts);
        report.put("opened_main_gates", run.record.openedRouteDoors.size()); report.put("confirmed_deaths", run.record.confirmedEnemyDeaths.size());
        report.put("normal_return_and_native_xp", true);
    }

    private void finish(MinecraftServer server) {
        closeActors(server);
        report.put("passed", failure == null && !report.containsKey("cleanup_error"));
        try {
            var file = Path.of("native-trial-probe-" + UUID.randomUUID() + ".json");
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-Trial").info("SAODG_NATIVE_TRIAL_RESULT {} {}", file, report);
        } catch (Exception error) { LoggerFactory.getLogger("SAODG-Native-Trial").error("Private trial report write failed", error); }
    }

    void closeActors(MinecraftServer server) {
        if (done) { return; } done = true;
        for (var actor : actors) {
            try {
                var runtime = InstanceService.require(server);
                if (runtime.lobbyFor(actor.player().getUUID()) != null) { runtime.leave(actor.player()); }
                if (teams != null) { teams.getMethod("clearPending", UUID.class).invoke(null, actor.player().getUUID()); teams.getMethod("handleLeave", MinecraftServer.class, ServerPlayer.class).invoke(null, server, actor.player()); }
                if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); }
            } catch (Throwable error) { report.put("cleanup_error", error.toString()); }
            finally { actor.channel().finishAndReleaseAll(); }
        }
        if (oldKeep != null) { server.overworld().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, server); }
        report.put("embedded_connection_ticks", drivenTicks);
        report.put("embedded_keep_alive_replies", keepAliveReplies);
        report.put("embedded_teleport_acknowledgements", teleportReplies);
    }
    private static int xp(ServerPlayer player) { return player.getPersistentData().getCompound("SaoProgress").getInt("xp"); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
