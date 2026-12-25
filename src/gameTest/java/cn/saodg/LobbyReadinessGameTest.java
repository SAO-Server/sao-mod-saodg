package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.network.ClientAction;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.gametest.*;

@GameTestHolder("saodg_lobby")
@PrefixGameTestTemplate(false)
public final class LobbyReadinessGameTest {
    @GameTest(template = "empty", batch = "unready", timeoutTicks = 200)
    public static void cancelIsPersonalRevokesLossConsentAndCannotBeReplayed(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var owner = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var guest = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(4, 2, 2)));
        var keep = helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean beforeKeep = keep.get(), beforeFloors = SaodgConfig.REQUIRE_SAO_FLOORS.get();
        boolean beforeEnabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get(), beforeUnrestricted = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        try {
            keep.set(false, server); SaodgConfig.REQUIRE_SAO_FLOORS.set(false);
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(false);
            runtime.createLobby(owner.player(), "trial"); runtime.invite(owner.player(), guest.player());
            var lobby = runtime.joinLobby(guest.player(), owner.player().getUUID());
            runtime.confirm(owner.player(), lobby.revision(), true); runtime.confirm(guest.player(), lobby.revision(), true);
            var cancel = new ClientAction(ClientAction.Kind.UNREADY, lobby.id(), lobby.revision(), 1, "");
            runtime.ui().action(guest.player(), cancel);
            var waiting = runtime.lobbyFor(owner.player().getUUID());
            helper.assertTrue(waiting.ready().equals(java.util.Set.of(owner.player().getUUID()))
                    && waiting.members().equals(lobby.members()) && waiting.revision() == lobby.revision(), "Cancel preserves roster/configuration and the other member's readiness");
            helper.assertTrue(!runtime.deathRiskConfirmed(guest.player(), waiting) && runtime.deathRiskConfirmed(owner.player(), waiting), "Only the canceling player's loss consent is revoked");
            try { runtime.startLobby(owner.player(), waiting.revision()); throw new AssertionError("Unready party started"); }
            catch (IllegalStateException expected) { helper.assertTrue("saodg.party.waiting_ready".equals(expected.getMessage()), "Start must specifically reject the unready member"); }
            try { runtime.confirm(guest.player(), waiting.revision()); throw new AssertionError("Loss consent reused"); }
            catch (IllegalStateException expected) { helper.assertTrue("saodg.ui.death_risk_required".equals(expected.getMessage()), "Ready again needs explicit loss confirmation"); }
            runtime.confirm(guest.player(), waiting.revision(), true);
            runtime.ui().action(guest.player(), cancel);
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).ready().size() == 2, "An old cancellation packet cannot undo a later confirmation");
            var forged = new net.minecraft.server.level.ServerPlayer(server, helper.getLevel(), guest.player().getGameProfile());
            try { runtime.unconfirm(forged, waiting.revision()); throw new AssertionError("Forged player accepted"); }
            catch (SecurityException expected) { /* Real online object required. */ }
            helper.assertTrue(server.getCommands().performPrefixedCommand(guest.player().createCommandSourceStack(), "saodg party unready") == 1, "Non-operator party command succeeds");
            helper.assertTrue(runtime.lobbyFor(guest.player().getUUID()).ready().size() == 1, "Command withdraws only the issuer");
            runtime.unconfirm(guest.player(), waiting.revision());
            var changed = runtime.configure(owner.player(), "standard");
            try { runtime.unconfirm(guest.player(), waiting.revision()); throw new AssertionError("Stale revision accepted"); }
            catch (IllegalStateException expected) { helper.assertTrue("saodg.ui.stale_context".equals(expected.getMessage()), "Stale withdrawal is rejected"); }
            helper.assertTrue(changed.equals(runtime.lobbyFor(owner.player().getUUID())), "Rejected requests leave current configuration intact");
            helper.succeed();
        } finally {
            if (runtime.lobbyFor(owner.player().getUUID()) != null) { runtime.leave(owner.player()); }
            keep.set(beforeKeep, server); SaodgConfig.REQUIRE_SAO_FLOORS.set(beforeFloors);
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(beforeEnabled); SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(beforeUnrestricted);
            server.getPlayerList().remove(owner.player()); owner.channel().finishAndReleaseAll();
            server.getPlayerList().remove(guest.player()); guest.channel().finishAndReleaseAll();
        }
    }
}
