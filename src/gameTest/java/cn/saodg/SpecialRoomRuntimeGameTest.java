package cn.saodg;

import cn.saodg.application.InstanceService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("saodg_special_runtime")
@PrefixGameTestTemplate(false)
public final class SpecialRoomRuntimeGameTest {
    @GameTest(template = "empty", batch = "special_room_runtime", timeoutTicks = 18000)
    public static void allElevenNewBuildingsPlaceWalkSpawnAndCleanEveryDeclaredRotation(GameTestHelper helper) {
        var rooms = InstanceService.require(helper.getLevel().getServer()).content().rooms();
        var included = rooms.values().stream().filter(room -> room.identity() != null
                && (room.identity().source().startsWith("special_rooms_20261031/") || room.identity().source().equals("sao_spawn_oath_1x1_20261031/refined_02")))
                .map(cn.saodg.infrastructure.content.DungeonContent.Room::id).collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(included.size() == 11, "All eight replacements and three new puzzle rooms must participate");
        RoomTraversalGameTest.traverse(helper, room -> included.contains(room.id()));
    }
}
