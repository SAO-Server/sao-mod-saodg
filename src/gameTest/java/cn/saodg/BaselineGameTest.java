package cn.saodg;

import cn.saodg.application.CompatibilityService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.SaodgNetwork;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.NetworkRegistry;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BaselineGameTest {
    @GameTest(template = "empty")
    public static void formalPresetRemainsClosedWithoutVerifiedAdapters(GameTestHelper helper) {
        var blockers = CompatibilityService.admissionBlockers(SaodgConfig.Preset.SAO_SERVER);
        helper.assertTrue(blockers.contains("saodg.status.blocker.engine")
                        && blockers.contains("saodg.status.blocker.sao_downed")
                        && blockers.contains("saodg.status.blocker.pack_wallet")
                        && blockers.contains("saodg.status.blocker.death_assets"),
                "Formal preset must require verified gameplay and asset adapters");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void serverLoadsAndRegistersCommands(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        helper.assertTrue(server.isSameThread(), "Tests must run on the server thread");
        var root = server.getCommands().getDispatcher().getRoot().getChild("saodg");
        helper.assertTrue(root != null && root.getChild("admin").getChild("status") != null,
                "SAODG commands must be registered on a dedicated server");
        var source = server.createCommandSourceStack();
        helper.assertTrue(!root.getChild("admin").canUse(source.withPermission(0)),
                "Ordinary players must not access admin commands");
        helper.assertTrue(root.getChild("admin").canUse(source.withPermission(2)),
                "Permission level 2 must access admin commands");
        helper.assertTrue(server.getCommands().performPrefixedCommand(source, "saodg admin status") == 1,
                "Admin status must execute successfully");
        helper.assertTrue(SaodgConfig.MAX_PLAYERS.get() >= 1 && SaodgConfig.MAX_PLAYERS.get() <= 4,
                "Server config must be loaded");
        helper.assertTrue(!CompatibilityService.admissionBlockers().isEmpty(),
                "Incomplete engine must never allow admission");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void protocolRejectsMissingOrIncompatiblePeers(GameTestHelper helper) {
        int current = Integer.parseInt(SaodgNetwork.PROTOCOL_VERSION);
        helper.assertTrue(SaodgNetwork.accepts(Integer.toString(current)), "Current protocol must be accepted");
        for (int old = 1; old < current; old++) { helper.assertTrue(!SaodgNetwork.accepts(Integer.toString(old)), "Old clients must be rejected: " + old); }
        helper.assertTrue(!SaodgNetwork.accepts(Integer.toString(current + 1)), "Future clients must be rejected");
        helper.assertTrue(!SaodgNetwork.accepts(NetworkRegistry.ABSENT.version()), "Missing mod must be rejected");
        helper.assertTrue(!SaodgNetwork.accepts(NetworkRegistry.ACCEPTVANILLA), "Vanilla must be rejected");
        helper.succeed();
    }
}
