package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.Point;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;

/** Content/projection boundary fixtures; full physical interaction, packets and rendering remain separate acceptance work. */
@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RoomInteractionGameTest {
    @GameTest(template = "empty")
    public static void generatedPuzzleScenesKeepDistinctMarkersAcrossRotations(GameTestHelper helper) {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content();
        var puzzles = snapshot.rooms().values().stream().filter(room -> room.kind() == cn.saodg.domain.layout.Layout.Kind.PUZZLE && !room.puzzle().equals("math")).toList();
        var activeTypes = puzzles.stream().map(cn.saodg.infrastructure.content.DungeonContent.Room::puzzle).collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(!activeTypes.isEmpty() && cn.saodg.domain.puzzle.PuzzleProgress.TYPES.containsAll(activeTypes),
                "Active puzzle rooms must use supported puzzle types: " + activeTypes);
        for (var room : puzzles) {
            var scene = room.puzzleScene();
            helper.assertTrue(scene != null, "Every block-control puzzle needs physical clue/reset markers");
            var markers = new ArrayList<Point>(room.controls()); markers.add(scene.clue()); markers.add(scene.reset());
            if (scene.emitter() != null) { markers.add(scene.emitter()); markers.add(scene.receiver()); }
            markers.addAll(scene.indicators()); markers.addAll(scene.terminals());
            for (int rotation : room.rotations()) {
                var rotated = new HashSet<Point>(); for (Point marker : markers) { rotated.add(room.shape().rotatePoint(marker, rotation, room.shape().cellSize())); }
                helper.assertTrue(rotated.size() == markers.size(), "All rotated physical controls must remain distinct");
            }
        }
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void forgedPersistentRunMarkerDoesNotExposeRoomStateOrAuthorizeReset(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var actor = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "room_fixture"));
        UUID run = runtime.runs().stream().findFirst().map(value -> value.record.id).orElse(UUID.randomUUID());
        CompoundTag own = new CompoundTag(); own.putUUID("active_run", run); CompoundTag persisted = new CompoundTag(); persisted.put("saodg", own);
        actor.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted); var before = actor.getPersistentData().copy();
        var rooms = runtime.encounters().roomInteraction();
        helper.assertTrue(rooms.view(actor).isEmpty(), "A player-shaped object and NBT marker do not grant a live room projection");
        boolean rejected = false; try { rooms.action(actor, run, 0, "reset:0:0"); } catch (IllegalStateException expected) { rejected = true; }
        helper.assertTrue(rejected && actor.getPersistentData().equals(before), "An unauthorized action cannot reveal clues or reset state"); helper.succeed();
    }
}
