package cn.saodg.integration.kubejs;

import cn.saodg.bootstrap.Saodg;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** Private registration states only. No live registration changes, asset writes or real-player authorization proof. */
@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExternalAssetFenceGameTest {
    private static ServerPlayer actor(GameTestHelper helper) {
        return new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(UUID.randomUUID(), "fence_fixture"));
    }
    private static void rejected(GameTestHelper helper, Runnable action, String reason) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalStateException expected) { rejected = reason.equals(expected.getMessage()); }
        helper.assertTrue(rejected, "Expected the external asset rejection " + reason);
    }
    @GameTest(template = "empty")
    public static void requiredUnboundUnknownBusyAndBrokenOwnersCannotPermitAssets(GameTestHelper helper) {
        var state = new BridgeRegistry.State(); var player = actor(helper);
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> true), "saodg.external_assets.unavailable");
        state.reloading = false; state.externalAssetsExpected = true;
        for (String answer : new String[] {"UNKNOWN", "clear", "", "BUSY"}) {
            state.externalAssets = ignored -> answer;
            rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> true), "BUSY".equals(answer) ? "saodg.external_assets.pending" : "saodg.external_assets.unavailable");
        }
        state.externalAssets = ignored -> null;
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> true), "saodg.external_assets.unavailable");
        state.externalAssets = ignored -> { throw new java.io.IOException("fixture read failed"); };
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> true), "saodg.external_assets.unavailable");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void reloadAndReplacementInvalidateChecksAndDoNotForgetExpectedOwner(GameTestHelper helper) {
        var state = new BridgeRegistry.State(); var player = actor(helper);
        var optional = BridgeRegistry.externalAssets(state, player, () -> false); optional.run();
        state.externalAssetsExpected = true; state.externalAssets = ignored -> "CLEAR"; state.reloading = false;
        rejected(helper, optional, "saodg.external_assets.unavailable");
        var checked = BridgeRegistry.externalAssets(state, player, () -> true); checked.run();
        state.externalAssets = ignored -> "CLEAR";
        rejected(helper, checked, "saodg.external_assets.unavailable");
        checked = BridgeRegistry.externalAssets(state, player, () -> true);
        state.beginReload();
        rejected(helper, checked, "saodg.external_assets.unavailable");
        helper.assertTrue(state.externalAssetsExpected, "Reload must retain the external owner requirement");
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> false), "saodg.external_assets.unavailable");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void walletRegistrationRequiresFenceEvenWhenOptionalConfigIsOff(GameTestHelper helper) {
        var state = new BridgeRegistry.State(); var player = actor(helper);
        var binding = new ScriptBridge(helper.getLevel().getServer(), state, state.generation);
        var files = new cn.saodg.infrastructure.persistence.PlayerSaveBarrier() {
            @Override public void save(ServerPlayer ignored) { throw new AssertionError("Registration cannot save assets"); }
            @Override public net.minecraft.nbt.CompoundTag read(UUID ignored) { throw new AssertionError("Registration cannot read a player file"); }
        };
        binding.wallet(new cn.saodg.platform.forge.NativeRewardTransactionPort(files) {
            @Override public String id() { return "saodg:fixture_wallet"; }
        });
        binding.finish();
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> false), "saodg.external_assets.unavailable");
        binding.externalAssets(ignored -> "CLEAR");
        var checked = BridgeRegistry.externalAssets(state, player, () -> false); checked.run();
        state.wallet = null;
        rejected(helper, checked, "saodg.external_assets.unavailable");
        state.beginReload();
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> false), "saodg.external_assets.unavailable");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void recursiveQueriesAndReloadInsideCallbackDoNotGainAuthority(GameTestHelper helper) {
        var state = new BridgeRegistry.State(); var player = actor(helper); state.reloading = false; state.externalAssetsExpected = true;
        boolean[] nestedBlocked = {false};
        state.externalAssets = ignored -> {
            try { BridgeRegistry.externalAssets(state, player, () -> true); }
            catch (IllegalStateException expected) { nestedBlocked[0] = true; }
            return "CLEAR";
        };
        BridgeRegistry.externalAssets(state, player, () -> true).run();
        helper.assertTrue(nestedBlocked[0] && !state.checkingAssets, "Nested financial queries must be rejected and the callback flag restored");
        state.externalAssets = ignored -> { state.beginReload(); return "CLEAR"; };
        rejected(helper, () -> BridgeRegistry.externalAssets(state, player, () -> true), "saodg.external_assets.unavailable");
        helper.assertTrue(!state.checkingAssets, "Reload inside the callback must not leak its recursion guard");
        helper.succeed();
    }
}
