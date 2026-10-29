package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.exploration.SecretProgress;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Explore the generated side rooms before the blood portal, using actual right-click packets. */
final class NativeExplorationProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private final Set<String> read = new HashSet<>(), lockedChecked = new HashSet<>();
    private List<Layout.PlacedRoom> rooms;
    private Set<Integer> foreignCompleted;
    private Set<String> foreignSecrets;
    private int roomIndex, entered, since, sequence, clicks, duplicates, inscriptions;
    private int soloSealInputs;
    private boolean sealResetChecked;
    private BlockPos duplicate;
    private Map<UUID, Integer> duplicateActions;
    private int duplicateSecrets;
    private boolean initialized, done;
    private final Map<Integer, Map<String, Object>> puzzles = new LinkedHashMap<>();
    boolean done() { return done; }

    boolean tick(InstanceService runtime, NativeTrialProbe team, NativeTrialProbe other) throws Exception {
        if (done) { return true; }
        var run = team.run; var owner = team.actors.get(0).player(); int tick = owner.server.getTickCount();
        require(run.record.phase == RunPhase.BOSS_READY, "Full exploration must precede the boss portal");
        if (!initialized) {
            initialized = true; since = tick; rooms = run.layout.rooms().stream().filter(room -> room.kind() != Layout.Kind.BOSS).toList();
            foreignCompleted = Set.copyOf(other.run.record.completed); foreignSecrets = Set.copyOf(other.run.record.secrets);
            enter(runtime, team, rooms.get(0)); entered = tick; return false;
        }
        require(tick - since < 2400, "Full native exploration timed out at " + rooms.get(roomIndex).definitionId());
        if (team.actors.stream().anyMatch(actor -> !runtime.canAct(actor.player().getUUID()))) { return false; }
        require(other.run.record.completed.equals(foreignCompleted) && other.run.record.secrets.equals(foreignSecrets), "Exploration modified foreign progress");
        var placed = rooms.get(roomIndex); var definition = run.snapshot.rooms().get(placed.definitionId());
        if (tick - entered < 10 || !run.record.discovered.contains(placed.index())) { return false; }
        if (duplicate != null) {
            click(runtime, team.actors.get(Math.min(1, team.actors.size() - 1)).player(), duplicate);
            require(run.record.secrets.size() == duplicateSecrets && run.record.actions.equals(duplicateActions), "Duplicate secret packet changed count or participation");
            duplicate = null; duplicates++; return false;
        }
        var state = runtime.encounters().rooms(run.record.id).get(placed.index());
        if (state != null && state.encounter != null && !run.record.completed.contains(placed.index())) {
            for (var managed : run.record.managed.values()) {
                var entity = owner.serverLevel().getEntity(managed.id());
                if (managed.room() == placed.index() && managed.required() && entity instanceof LivingEntity living && living.isAlive()) { team.hurt(runtime, living); return false; }
            }
            return false;
        }
        if (state != null && state.puzzle != null && !state.puzzle.completed()) {
            String clue = "puzzle:" + placed.index();
            if (!read.contains(clue)) {
                click(runtime, owner, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().clue())); read.add(clue); return false;
            }
            var puzzle = state.puzzle; int control;
            if (puzzle.type().equals("seals") && !puzzle.solo() && !sealResetChecked) {
                if (soloSealInputs < 3) {
                    click(runtime, owner, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(soloSealInputs++)));
                    require(!puzzle.completed() && !run.record.completed.contains(placed.index()), "A single member completed cooperative seals"); return false;
                }
                require(puzzle.distinctActors() == 1 && puzzle.progress() == 3, "Single-member seal control did not exercise all three physical buttons");
                owner.connection.handlePlayerCommand(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(owner, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
                try { click(runtime, owner, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().reset())); }
                finally { owner.connection.handlePlayerCommand(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(owner, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY)); }
                require(puzzle.progress() == 0 && puzzle.distinctActors() == 0 && !puzzle.completed(), "Physical crouch-reset did not clear the cooperative attempt");
                report.put("single_member_seals_rejected_and_physical_reset", true); sealResetChecked = true; return false;
            }
            if (puzzle.type().equals("light")) {
                control = 0; while (control < 3 && puzzle.mirrors().get(control) == (control == 2 ? 1 : 0)) { control++; }
                require(control < 3, "Light controls already match without puzzle completion");
            } else { control = puzzle.sequence().get(puzzle.progress()); }
            var actor = team.actors.get(puzzle.type().equals("seals") ? puzzle.progress() % team.actors.size() : 0).player();
            long revision = puzzle.revision(); click(runtime, actor, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(control)));
            require(puzzle.revision() > revision, "Physical puzzle packet did not advance its authoritative state");
            report.put("puzzle_type", puzzle.type()); return false;
        }
        if (state != null && state.puzzle != null) {
            puzzles.put(placed.index(), Map.of("type", state.puzzle.type(), "completed", state.puzzle.completed(),
                    "required_actors", state.puzzle.requiredActors(), "contributors", state.puzzle.contributors().size()));
            report.put("puzzles", puzzles);
            report.put("puzzle_required_actors", state.puzzle.requiredActors());
            report.put("puzzle_solo_mode", state.puzzle.solo());
            if (state.puzzle.type().equals("seals")) {
                report.put("puzzle_distinct_actors", state.puzzle.contributors().size());
                require(state.puzzle.contributors().size() >= state.puzzle.requiredActors(), "Seal completion did not use the required native members");
            }
        }
        for (int index = 0; index < definition.secrets().size(); index++) {
            String key = placed.index() + ":" + index; if (run.record.secrets.contains(key)) { continue; }
            int selected = index; var scene = definition.secretScenes().stream().filter(value -> value.index() == selected).findFirst().orElse(null);
            var at = StructurePlacer.world(run.record.slot, placed, definition, definition.secrets().get(index));
            if (scene != null && scene.kind() == SecretProgress.Kind.INSCRIPTION && !lockedChecked.contains(key)) {
                int before = run.record.secrets.size(); var actions = Map.copyOf(run.record.actions); click(runtime, team.actors.get(Math.min(1, team.actors.size() - 1)).player(), at);
                require(run.record.secrets.size() == before && run.record.actions.equals(actions), "Inscription cache was claimed without reading its clue");
                lockedChecked.add(key); return false;
            }
            if (scene != null && !read.contains(key)) {
                var actions = Map.copyOf(run.record.actions); click(runtime, owner, StructurePlacer.world(run.record.slot, placed, definition, scene.clue()));
                require(run.record.actions.equals(actions), "Clue-only reading granted participation"); read.add(key); return false;
            }
            int before = run.record.secrets.size(), oldReader = run.record.actions.getOrDefault(owner.getUUID(), 0);
            var finder = team.actors.get(Math.min(1, team.actors.size() - 1)).player(); int oldFinder = run.record.actions.getOrDefault(finder.getUUID(), 0); click(runtime, finder, at);
            require(run.record.secrets.contains(key) && run.record.secrets.size() == before + 1 && run.record.actions.getOrDefault(finder.getUUID(), 0) == oldFinder + 1, "Physical secret claim did not produce one shared fact and finder action");
            if (scene != null && scene.kind() == SecretProgress.Kind.INSCRIPTION) {
                require(run.record.actions.getOrDefault(owner.getUUID(), 0) == oldReader + 1, "Shared inscription decoder did not receive its one contribution"); inscriptions++;
            }
            duplicate = at; duplicateSecrets = run.record.secrets.size(); duplicateActions = Map.copyOf(run.record.actions); return false;
        }
        require(run.record.completed.contains(placed.index()), "Explored room did not complete: " + placed.definitionId());
        if (++roomIndex < rooms.size()) { soloSealInputs = 0; sealResetChecked = false; enter(runtime, team, rooms.get(roomIndex)); entered = tick; return false; }
        int total = rooms.stream().mapToInt(room -> run.snapshot.rooms().get(room.definitionId()).secrets().size()).sum();
        require(run.record.secrets.size() == total && duplicates == total && inscriptions > 0, "Full secrets, duplicate controls or inscription sharing missing");
        require(puzzles.size() == rooms.stream().filter(room -> room.kind() == Layout.Kind.PUZZLE).count()
                && puzzles.values().stream().allMatch(puzzle -> Boolean.TRUE.equals(puzzle.get("completed"))), "Not every generated puzzle was completed");
        report.put("all_exploration_rooms_completed", rooms.size()); report.put("all_secrets", total); report.put("duplicate_packets_unchanged", duplicates);
        report.put("inscription_decoders", inscriptions); report.put("shared_inscription_decoders", team.actors.size() > 1 ? inscriptions : 0);
        report.put("physical_use_item_on_packets", clicks); report.put("foreign_progress_unchanged", true);
        var blood = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow(); enter(runtime, team, blood);
        done = true; return true;
    }

    void settled(InstanceService runtime, NativeTrialProbe team) throws Exception {
        var result = runtime.prototypeResults().stream().filter(row -> row.getUUID("id").equals(team.run.record.id)).findFirst().orElseThrow();
        require(result.getInt("score") == 300 && result.getString("grade").equals("S+"), "Full native exploration did not archive 300/S+");
        report.put("saved_score", 300); report.put("saved_grade", "S+");
        report.put("scope", "native_generated_full_exploration_with_actual_use_packets_controlled_positions_and_damage_not_visual_clue_or_balance_acceptance");
        java.nio.file.Files.writeString(java.nio.file.Path.of("native-exploration-probe-" + team.run.record.id + ".json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW);
    }
    private void enter(InstanceService runtime, NativeTrialProbe team, Layout.PlacedRoom room) throws Exception {
        for (var actor : team.actors) { runtime.teleportToRoom(team.run, actor.player(), room.index()); runtime.encounters().authorizedSkillLocation(team.run, actor.player()); }
    }
    private void click(InstanceService runtime, ServerPlayer player, BlockPos at) {
        var run = runtime.runForPlayer(player.getUUID());
        for (var offset : new double[][] {{0, 0, 1.75}, {1.75, 0, 0}, {0, 0, -1.75}, {-1.75, 0, 0}, {0, 1, 0}}) {
            var point = new Vec3(at.getX() + .5 + offset[0], at.getY() + offset[1], at.getZ() + .5 + offset[2]);
            if (!ReturnLocation.safe(player.serverLevel(), point.x, point.y, point.z)) { continue; }
            player.setPos(point); runtime.encounters().authorizedSkillLocation(run, player);
            var direction = Vec3.atCenterOf(at).subtract(player.getEyePosition());
            player.setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z))); player.setXRot((float) -Math.toDegrees(Math.atan2(direction.y, Math.sqrt(direction.x * direction.x + direction.z * direction.z))));
            var hit = player.serverLevel().clip(new ClipContext(player.getEyePosition(), Vec3.atCenterOf(at), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || !((BlockHitResult) hit).getBlockPos().equals(at) || !runtime.encounters().roomInteraction().reachable(player, at)) { continue; }
            player.connection.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, (BlockHitResult) hit, sequence++)); clicks++; return;
        }
        throw new IllegalStateException("No safe visible physical interaction approach: " + at);
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
