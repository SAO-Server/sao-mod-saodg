package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.exploration.SecretProgress;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Data/rotation and unlisted-actor boundary only; not physical clues, real assists, client visibility or save-fault proof. */
@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SecretSceneGameTest {
    @GameTest(template = "empty")
    public static void currentRoomsKeepDistinctSecretAndPuzzleMarkersAndStandardObservationTargets(GameTestHelper helper) {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content();
        for (var room : snapshot.rooms().values()) {
            if (!Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.PUZZLE).contains(room.kind())) { continue; }
            helper.assertTrue(room.secrets().size() == room.secretScenes().size(), "Every authored secret must have an explicit scene: " + room.id());
            if (room.kind() == Layout.Kind.PUZZLE || room.kind() == Layout.Kind.ELITE) {
                helper.assertTrue(room.secretScenes().stream().allMatch(scene -> scene.kind() == SecretProgress.Kind.CACHE),
                        "Puzzle/elite secrets use direct discovery after inscriptions retire: " + room.id());
            }
            var markers = new ArrayList<Point>(room.secrets()); room.secretScenes().forEach(scene -> markers.add(scene.clue()));
            markers.addAll(room.controls()); markers.addAll(room.bossSeals());
            if (room.puzzleScene() != null) {
                markers.add(room.puzzleScene().clue()); markers.add(room.puzzleScene().reset());
                if (room.puzzleScene().emitter() != null) { markers.add(room.puzzleScene().emitter()); markers.add(room.puzzleScene().receiver()); }
                markers.addAll(room.puzzleScene().indicators()); markers.addAll(room.puzzleScene().terminals());
            }
            for (int rotation = 0; rotation < 4; rotation++) {
                var unique = new HashSet<Point>();
                for (var marker : markers) { unique.add(room.shape().rotatePoint(marker, rotation, room.shape().cellSize())); }
                helper.assertTrue(unique.size() == markers.size(), "Secret markers cannot collide with rotated room mechanisms");
            }
        }
        var standard = snapshot.dungeons().get("saodg:ruins_01").sequences().get("standard");
        long observations = standard.stream().filter(kind -> kind == Layout.Kind.PUZZLE || kind == Layout.Kind.ELITE).count();
        long secrets = standard.stream().filter(kind -> Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.PUZZLE).contains(kind)).count();
        helper.assertTrue(observations >= 2 && secrets >= 8 && secrets <= 12, "The standard definition must retain its exploration scale"); helper.succeed();
    }
    @GameTest(template = "empty")
    public static void aPlayerShapedObjectCannotReadOrCollectASecret(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var actor = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "secret_fixture"));
        var before = actor.getPersistentData().copy(); var target = new BlockPos(10, 2, 10);
        helper.assertTrue(!runtime.encounters().interact(actor, target), "The common physical endpoint must reject an unlisted actor");
        helper.assertTrue(runtime.encounters().secrets().focus(null, null, null, actor, target).isEmpty(), "No secret projection can come from a player-shaped object");
        boolean rejected = false;
        try { runtime.encounters().secrets().recall(actor); } catch (IllegalStateException expected) { rejected = true; }
        helper.assertTrue(rejected, "Unlisted actors cannot recall team clues");
        helper.assertTrue(actor.getPersistentData().equals(before), "Rejected discovery cannot create a private or shared proof"); helper.succeed();
    }
}
