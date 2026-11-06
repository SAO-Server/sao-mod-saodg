package cn.saodg.application;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.puzzle.PuzzleProgress;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Physical room context, public objectives and bounded puzzle/exit presentation. Never projects an answer or secret position. */
public final class RoomInteractionService {
    private record Scope(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, DungeonContent.Room definition, EncounterService.RoomRuntime room) {}
    private record Member(UUID run, UUID player) {}
    private record Waypoint(int room, int next, BlockPos door, long expires) {}
    private static final DustParticleOptions BEAM = new DustParticleOptions(new Vector3f(.25F, .75F, 1), .8F);
    private static final DustParticleOptions CONNECTED = new DustParticleOptions(new Vector3f(.25F, 1, .4F), .8F);
    private static final DustParticleOptions SHORT = new DustParticleOptions(new Vector3f(1, .12F, .08F), .8F);
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EncounterService encounters;
    private final Map<Member, Waypoint> waypoints = new HashMap<>();
    public RoomInteractionService(MinecraftServer server, InstanceService instances, EncounterService encounters) { this.server = server; this.instances = instances; this.encounters = encounters; }
    public void closed(UUID run) { waypoints.keySet().removeIf(key -> key.run().equals(run)); }
    private Scope scope(ServerPlayer player) {
        var run = instances.runForPlayer(player.getUUID());
        if (!server.isSameThread() || !instances.healthy() || server.getPlayerList().getPlayer(player.getUUID()) != player || run == null || run.layout == null || !run.record.phase.isCombatTimed()
                || !player.isAlive() || player.isSpectator() || player.hasDisconnected() || !player.level().dimension().equals(InstanceServiceDimension.KEY)
                || !run.record.members.contains(player.getUUID()) || run.record.eliminated.contains(player.getUUID()) || !encounters.legalPosition(run, player)) { return null; }
        var placed = encounters.roomAt(run, player.blockPosition());
        if (placed == null || !run.record.discovered.contains(placed.index())) { return null; }
        return new Scope(run, placed, run.snapshot.rooms().get(placed.definitionId()), encounters.rooms(run.record.id).get(placed.index()));
    }
    public boolean reachable(ServerPlayer player, BlockPos position) {
        if (player.distanceToSqr(position.getX() + .5, position.getY() + .5, position.getZ() + .5) > 36) { return false; }
        var hit = player.level().clip(new ClipContext(player.getEyePosition(), Vec3.atCenterOf(position), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(position);
    }
    private boolean near(ServerPlayer player, Scope scope, Point marker) { return marker == null || reachable(player, StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), marker)); }

    /** Only visible state in the sender's actual room. No sequence/target mirror solution/undiscovered coordinates. */
    public CompoundTag view(ServerPlayer player) {
        var scope = scope(player); CompoundTag tag = new CompoundTag(); if (scope == null) { return tag; }
        var run = scope.run(); var placed = scope.placed(); var room = scope.room();
        tag.putInt("id", placed.index()); tag.putString("kind", placed.kind().name()); tag.putBoolean("can_act", instances.canAct(player.getUUID()));
        tag.putBoolean("completed", run.record.completed.contains(placed.index()));
        tag.putInt("secrets_total", scope.definition().secrets().size());
        tag.putInt("secrets_found", encounters.secrets().found(run, placed.index(), scope.definition().secrets().size()));
        var event = run.record.roomEvents.get(placed.index());
        if (placed.kind() == Layout.Kind.SAFE && encounters.roomEvents().rejection(player).isEmpty()) { event = cn.saodg.domain.exploration.RoomEvent.RELIC; }
        if (run.record.phase != RunPhase.BOSS_ACTIVE && run.record.interactiveEvents && event != null && event != cn.saodg.domain.exploration.RoomEvent.NONE && !run.record.completedEvents.contains(placed.index())) {
            tag.putBoolean("event_pending", true); tag.putString("event", event.name().toLowerCase(java.util.Locale.ROOT));
            tag.putBoolean("event_required", run.record.eventSettings.rules().get(event).required());
            String blocker = encounters.roomEvents().rejection(player);
            tag.putBoolean("event_available", blocker.isEmpty()); tag.putString("event_blocker", blocker);
        }
        String objective = "saodg.objective.explore";
        if (tag.getBoolean("completed")) { objective = "saodg.objective.completed"; }
        else if (placed.kind() == Layout.Kind.OUTPOST && room == null) { objective = "saodg.objective.outpost_locked"; }
        if (room != null && room.encounter != null) {
            var progress = room.encounter; tag.putInt("wave", progress.wave()); tag.putInt("waves", progress.totalWaves());
            tag.putInt("remaining", Math.max(0, progress.required().size() - progress.confirmed().size()));
            tag.putString("encounter_state", progress.state().name()); tag.putLong("prepare", Math.max(0, room.nextWave - server.getTickCount()));
            if (!tag.getBoolean("completed")) {
                boolean multiRound = placed.kind() == Layout.Kind.ELITE || placed.kind() == Layout.Kind.OUTPOST;
                objective = progress.state() == cn.saodg.domain.encounter.EncounterProgress.State.ACTIVE
                        ? multiRound ? "saodg.objective.combat" : "saodg.objective.starred"
                        : multiRound ? "saodg.objective.wave_wait" : "saodg.objective.fixed_wait";
            } else { objective = "saodg.objective.starred_clear"; }
        }
        if (room != null && room.puzzle != null) {
            var puzzle = room.puzzle; tag.putString("puzzle", puzzle.type()); tag.putLong("puzzle_revision", puzzle.revision());
            tag.putInt("progress", puzzle.progress()); tag.putBoolean("puzzle_completed", puzzle.completed()); tag.putBoolean("failure_recorded", puzzle.failureRecorded());
            tag.putBoolean("puzzle_failed", puzzle.shortCircuited());
            tag.putString("motor_status", puzzle.motorStatus(server.getTickCount()));
            tag.putBoolean("motor_started", puzzle.motorStarted()); tag.putBoolean("circuit_bonus_completed", puzzle.circuitBonusCompleted());
            tag.putBoolean("solo", puzzle.solo()); tag.putInt("required_actors", puzzle.requiredActors()); tag.putInt("actors", puzzle.distinctActors());
            tag.putLong("window", puzzle.remainingTicks(server.getTickCount())); tag.putIntArray("active", puzzle.activeControls().stream().mapToInt(Integer::intValue).toArray());
            tag.putIntArray("owned", java.util.stream.IntStream.range(0, 3).filter(control -> puzzle.ownedControl(control, player.getUUID())).toArray());
            if (puzzle.type().equals("light")) { tag.putIntArray("mirrors", puzzle.mirrors().stream().mapToInt(Integer::intValue).toArray()); }
            if (puzzle.statePuzzle()) {
                tag.putIntArray("controls", puzzle.controlValues().stream().mapToInt(Integer::intValue).toArray());
                tag.putIntArray("values", puzzle.displayValues().stream().mapToInt(Integer::intValue).toArray());
                tag.putIntArray("targets", puzzle.targetValues().stream().mapToInt(Integer::intValue).toArray());
            }
            var scene = scope.definition().puzzleScene();
            if (puzzle.type().equals("circuit")) {
                tag.putString("console_step", puzzle.contactorGuidance(server.getTickCount()));
                tag.putInt("console_next", puzzle.nextContactor(server.getTickCount()));
            }
            tag.putBoolean("hint_available", tag.getBoolean("can_act") && near(player, scope, scene == null ? null : scene.clue()));
            tag.putBoolean("reset_available", tag.getBoolean("can_act") && !puzzle.completed() && !puzzle.shortCircuited() && near(player, scope, scene == null ? null : scene.reset()));
            tag.putBoolean("motor_available", tag.getBoolean("can_act") && puzzle.canStartMotor() && near(player, scope, scene == null ? null : scene.reset()));
            objective = puzzle.shortCircuited() ? "saodg.objective.puzzle_failed" : puzzle.completed() ? "saodg.objective.completed" : "saodg.objective.puzzle";
            if (puzzle.type().equals("circuit") && puzzle.completed()) {
                objective = puzzle.shortCircuited() ? "saodg.ui.motor_failed" : puzzle.motorStatus(server.getTickCount()).replace("saodg.puzzle.", "saodg.ui.");
            }
        }
        var math = run.record.mathChallenges.get(placed.index());
        if (math != null) {
            objective = math.finished() ? "saodg.objective.completed" : math.completed() ? "saodg.math.objective_bonus" : "saodg.math.objective";
            tag.putString("puzzle", "math"); tag.putInt("progress", Math.min(3, math.question()));
            tag.putBoolean("puzzle_completed", math.completed()); tag.putInt("math_bonuses", math.bonuses());
        }
        if (room != null && room.boss != null) {
            objective = "saodg.objective.boss"; tag.putString("boss_phase", room.boss.nativeBoss ? "NATIVE" : room.boss.stages.phase().name());
            tag.putInt("boss_seals", room.boss.stages.seals().size());
            tag.putInt("guards", room.boss.adds == null ? 0 : Math.max(0, room.boss.adds.required().size() - room.boss.adds.confirmed().size()));
        }
        var path = exitPath(scope); tag.putBoolean("exit_available", tag.getBoolean("can_act") && !path.isEmpty());
        if (placed.kind() == Layout.Kind.OUTPOST && run.record.phase == RunPhase.BOSS_READY && run.record.completed.contains(placed.index())) { objective = "saodg.objective.boss_portal"; }
        if (run.record.interactiveEvents && event != null && event != cn.saodg.domain.exploration.RoomEvent.NONE
                && !run.record.completedEvents.contains(placed.index()) && run.record.eventSettings.rules().get(event).required()) {
            objective = event == cn.saodg.domain.exploration.RoomEvent.WHISPER ? "saodg.objective.event_secret" : "saodg.objective.event_boon";
        }
        tag.putString("objective", objective); tag.put("focus", focus(player, scope)); return tag;
    }
    private CompoundTag focus(ServerPlayer player, Scope scope) {
        var portal = portalFocus(player, scope); if (!portal.isEmpty()) { return portal; }
        CompoundTag tag = new CompoundTag(); var hit = player.level().clip(new ClipContext(player.getEyePosition(), player.getEyePosition().add(player.getViewVector(1).scale(6)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) { return tag; } BlockPos target = hit.getBlockPos();
        int door = encounters.routeDoor(scope.run(), scope.placed().index(), target);
        if (door >= 0) {
            tag.putString("label", scope.run().bloodRoute.canOpen(door, scope.run().record.availableKeyRooms(), scope.run().record.openedRouteDoors)
                    ? "saodg.route.can_open" : "saodg.route.need_key"); return tag;
        }
        var secret = encounters.secrets().focus(scope.run(), scope.placed(), scope.definition(), player, target);
        if (!secret.isEmpty()) { return secret; }
        var scene = scope.definition().puzzleScene();
        if (scene != null && target.equals(StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), scene.clue()))) { tag.putString("label", "saodg.focus.clue"); return tag; }
        if (scene != null && target.equals(StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), scene.reset()))) {
            tag.putString("label", scope.room() != null && scope.room().puzzle != null && scope.room().puzzle.type().equals("circuit") ? "saodg.guide.circuit.start" : "saodg.focus.reset"); return tag;
        }
        if (scope.room() != null && scope.room().puzzle != null) {
            for (int control = 0; control < 3; control++) {
                if (target.equals(StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), scope.definition().controls().get(control)))) {
                    tag.putString("label", scope.room().puzzle.type().equals("circuit")
                            ? "saodg.focus.circuit." + List.of("km1", "kmy", "kmd").get(control) : "saodg.focus.control");
                    tag.putInt("number", control + 1); return tag;
                }
            }
        }
        return tag;
    }
    private CompoundTag portalFocus(ServerPlayer player, Scope scope) {
        var tag = new CompoundTag();
        if (scope.run().record.phase != RunPhase.BOSS_READY || scope.placed().kind() != Layout.Kind.OUTPOST) { return tag; }
        // OUTLINE sees the non-colliding portal but still stops at the first opaque obstruction.
        var hit = player.level().clip(new ClipContext(player.getEyePosition(), player.getEyePosition().add(player.getViewVector(1).scale(6)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK && encounters.isBossPortal(scope.run(), hit.getBlockPos())) { tag.putString("label", "saodg.focus.boss_portal"); }
        return tag;
    }
    public void action(ServerPlayer player, UUID runId, long runRevision, String choice) throws IOException {
        var scope = scope(player);
        if (scope == null || !scope.run().record.id.equals(runId) || scope.run().record.revision != runRevision || !instances.canAct(player.getUUID())) { throw new IllegalStateException("saodg.ui.stale_context"); }
        String[] parts = choice.split(":", -1);
        if (parts.length != 3 || !java.util.Set.of("hint", "reset", "motor", "exit", "event").contains(parts[0]) || !parts[1].matches("[0-9]{1,2}") || !parts[2].matches("[0-9]{1,19}")) { throw new IllegalArgumentException("saodg.error.request"); }
        if (Integer.parseInt(parts[1]) != scope.placed().index()) { throw new IllegalStateException("saodg.ui.stale_context"); }
        if (parts[0].equals("event")) { encounters.roomEvents().interact(player); return; }
        if (parts[0].equals("exit")) { showExit(player, scope); return; }
        if (scope.room() == null || scope.room().puzzle == null || scope.run().record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var puzzle = scope.room().puzzle;
        if (puzzle.advance(server.getTickCount())) { encounters.refreshPuzzle(scope.run(), scope.placed().index()); }
        if (Long.parseLong(parts[2]) != puzzle.revision()) { throw new IllegalStateException("saodg.ui.puzzle_changed"); }
        var scene = scope.definition().puzzleScene();
        if (!near(player, scope, scene == null ? null : parts[0].equals("hint") ? scene.clue() : scene.reset())) { throw new IllegalStateException("saodg.ui.puzzle_approach"); }
        if (parts[0].equals("hint")) { encounters.hintPuzzle(player); }
        else if (parts[0].equals("motor")) { encounters.startMotor(player); }
        else { encounters.resetPuzzle(player); }
    }
    private List<Integer> exitPath(Scope scope) {
        if (scope.run().record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE) { return List.of(); }
        Map<Integer, Integer> parents = new HashMap<>(); var queue = new ArrayDeque<Integer>(); int start = scope.placed().index();
        parents.put(start, -1); queue.add(start);
        while (!queue.isEmpty()) {
            int current = queue.removeFirst(); if (current == 0) { break; }
            for (var link : scope.run().layout.links()) {
                if (link.portal() || link.a() != current && link.b() != current || encounters.isLinkLocked(scope.run(), link)) { continue; }
                int next = link.a() == current ? link.b() : link.a();
                if (!scope.run().record.discovered.contains(next) || parents.containsKey(next)) { continue; }
                parents.put(next, current); queue.addLast(next);
            }
        }
        if (!parents.containsKey(0)) { return List.of(); } var reversed = new ArrayList<Integer>();
        for (int cursor = 0; cursor >= 0; cursor = parents.get(cursor)) { reversed.add(cursor); }
        java.util.Collections.reverse(reversed); return List.copyOf(reversed);
    }
    private void showExit(ServerPlayer player, Scope scope) {
        var path = exitPath(scope); if (path.isEmpty()) { throw new IllegalStateException("saodg.ui.exit_blocked"); }
        if (path.size() == 1) { player.sendSystemMessage(Component.translatable("saodg.ui.exit_at_entrance")); return; }
        int next = path.get(1); var link = scope.run().layout.links().stream().filter(edge -> edge.a() == scope.placed().index() && edge.b() == next || edge.b() == scope.placed().index() && edge.a() == next).findFirst().orElseThrow();
        var port = cn.saodg.domain.layout.RoomGeometry.doorway(Layout.port(scope.placed(), link.a() == scope.placed().index() ? link.portA() : link.portB()), link.portal());
        BlockPos door = StructurePlacer.origin(scope.run().record.slot, scope.placed()).offset((port.min().x() + port.max().x()) / 2, port.min().y() + 1, (port.min().z() + port.max().z()) / 2);
        waypoints.put(new Member(scope.run().record.id, player.getUUID()), new Waypoint(scope.placed().index(), next, door, (long) server.getTickCount() + cn.saodg.platform.forge.SaodgConfig.WAYPOINT_DURATION_TICKS.get()));
        player.sendSystemMessage(Component.translatable("saodg.ui.exit_step", Component.translatable("saodg.direction." + port.facing().name().toLowerCase(java.util.Locale.ROOT)), next + 1));
    }
    public void tick(InstanceService.RuntimeRun run) {
        long now = server.getTickCount();
        for (var entry : new ArrayList<>(waypoints.entrySet())) {
            if (!entry.getKey().run().equals(run.record.id)) { continue; } var player = server.getPlayerList().getPlayer(entry.getKey().player()); var scope = player == null ? null : scope(player); var point = entry.getValue();
            if (scope == null || scope.placed().index() != point.room() || now >= point.expires() || run.record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE
                    || !encounters.canMoveBetween(run, point.room(), point.next())) { waypoints.remove(entry.getKey()); continue; }
            if (now % 5 == 0) { ((ServerLevel) player.level()).sendParticles(player, ParticleTypes.HAPPY_VILLAGER, true, point.door().getX() + .5, point.door().getY(), point.door().getZ() + .5, 3, .25, .6, .25, 0); }
        }
        if (now % 5 != 0 || run.record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE) { return; }
        if (now % 20 == 0 && run.record.phase == RunPhase.BOSS_READY) {
            for (UUID id : run.record.members) {
                var viewer = server.getPlayerList().getPlayer(id); var scope = viewer == null ? null : scope(viewer);
                if (scope != null && scope.run() == run && instances.canAct(id) && !portalFocus(viewer, scope).isEmpty()) {
                    viewer.displayClientMessage(Component.translatable("saodg.focus.boss_portal"), true);
                }
            }
        }
        for (var entry : encounters.rooms(run.record.id).entrySet()) {
            var puzzle = entry.getValue().puzzle; if (puzzle == null || !java.util.Set.of("light", "circuit").contains(puzzle.type())) { continue; }
            var placed = run.layout.rooms().get(entry.getKey()); var definition = run.snapshot.rooms().get(placed.definitionId()); if (definition.puzzleScene() == null) { continue; }
            for (UUID id : run.record.members) {
                var viewer = server.getPlayerList().getPlayer(id); var scope = viewer == null ? null : scope(viewer);
                if (scope != null && scope.run() == run && scope.placed().index() == placed.index()) {
                    if (puzzle.type().equals("light")) { beam(viewer, scope, puzzle); } else { wiring(viewer, scope, puzzle); }
                }
            }
        }
    }
    private void wiring(ServerPlayer viewer, Scope scope, PuzzleProgress puzzle) {
        var terminals = scope.definition().puzzleScene().terminals(); if (terminals.size() != 7) { return; }
        int emitted = 0;
        for (var bridge : cn.saodg.domain.puzzle.DeltaStarWiring.contactorBridges(puzzle.controlValues())) {
            Vec3 from = Vec3.atCenterOf(StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), terminals.get(bridge.from().ordinal()))).add(0, .65, 0);
            Vec3 to = Vec3.atCenterOf(StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), terminals.get(bridge.to().ordinal()))).add(0, .65, 0);
            int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) / .65));
            for (int step = 0; step <= samples && emitted < 96; step++, emitted++) {
                Vec3 p = from.lerp(to, step / (double) samples);
                ((ServerLevel) viewer.level()).sendParticles(viewer, puzzle.shortCircuited() ? SHORT : puzzle.motorStarted() ? puzzle.circuitBonusCompleted() ? CONNECTED : BEAM : puzzle.completed() ? CONNECTED : BEAM, false, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
        }
    }
    private void beam(ServerPlayer player, Scope scope, PuzzleProgress puzzle) {
        var trace = puzzle.beamTrace(); int emitted = 0;
        for (int i = 1; i < trace.points().size(); i++) {
            Vec3 from = beamPoint(scope, trace.points().get(i - 1)), to = beamPoint(scope, trace.points().get(i));
            int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) / .8));
            for (int step = 0; step < samples && emitted < 64; step++) {
                Vec3 point = from.lerp(to, step / (double) samples); var room = encounters.roomAt(scope.run(), BlockPos.containing(point));
                if (room == null || room.index() != scope.placed().index()) { continue; }
                ((ServerLevel) player.level()).sendParticles(player, trace.connected() ? CONNECTED : BEAM, false, point.x, point.y, point.z, 1, 0, 0, 0, 0); emitted++;
            }
        }
    }
    private Vec3 beamPoint(Scope scope, PuzzleProgress.BeamPoint point) {
        Point local;
        if (point.x() == -1 && point.z() == 2) { local = scope.definition().puzzleScene().emitter(); }
        else if (point.x() == 2 && point.z() == 2) { local = scope.definition().puzzleScene().receiver(); }
        else {
            Point a = scope.definition().controls().get(0), b = scope.definition().controls().get(1), c = scope.definition().controls().get(2);
            local = new Point(b.x() + point.x() * (c.x() - b.x()) / 2, b.y(), b.z() + point.z() * (a.z() - b.z()) / 2);
        }
        var world = StructurePlacer.world(scope.run().record.slot, scope.placed(), scope.definition(), local); return Vec3.atCenterOf(world).add(0, .65, 0);
    }
}
