package cn.saodg;

import cn.saodg.application.InstanceService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Long-running opt-in fixture; deliberately excluded from the default namespace list. */
@GameTestHolder("saodg_endurance")
@PrefixGameTestTemplate(false)
public final class EnduranceGameTest {
    @GameTest(template = "empty", batch = "endurance", timeoutTicks = 120000)
    public static void fiftyCompleteClaimsAndTwoFailuresReleaseResources(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var directory = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getParent();
        if (!directory.getFileName().toString().startsWith("gameTestServer-endurance-")
                || !InstanceService.require(server).runs().isEmpty()
                || !InstanceService.require(server).prototypeResults().isEmpty()
                || InstanceService.require(server).pendingReturns() != 0
                || InstanceService.require(server).slots().values().stream().anyMatch(lease ->
                        lease.state() != cn.saodg.domain.instance.SlotAllocator.State.FREE)) {
            throw new IllegalStateException("Endurance fixture requires a fresh dedicated gameTestServer-endurance-* directory");
        }
        CombatGameTest.endurance(helper);
    }
}
