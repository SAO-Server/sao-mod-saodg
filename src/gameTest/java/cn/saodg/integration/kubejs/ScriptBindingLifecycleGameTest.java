package cn.saodg.integration.kubejs;

import cn.saodg.bootstrap.Saodg;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.concurrent.atomic.AtomicReference;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ScriptBindingLifecycleGameTest {
    @GameTest(template = "empty", batch = "bridge_lifecycle")
    public static void deferredColdBindingReloadAndRemovalRejectStaleAuthority(GameTestHelper helper) {
        var server = helper.getLevel().getServer(); var available = new AtomicReference<MinecraftServer>();
        var cold = BridgeRegistry.bindDeferred(available::get); long generation = cold.generation();
        try {
            rejected(helper, cold::finish); helper.assertTrue(cold.generation() == generation, "Cold metadata is stable before a server exists");
            available.set(server); cold.externalAssets(player -> "UNKNOWN"); cold.finish();
            helper.assertTrue(BridgeRegistry.health(server).get("scripts").equals("BOUND_UNVERIFIED"), "Cold bindings attach only when authoritative registration begins");
            var competing = BridgeRegistry.bindDeferred(() -> server); rejected(helper, competing::finish);
            helper.assertTrue(BridgeRegistry.health(server).get("generation").equals(Long.toString(generation)), "A pending facade cannot replace an already registered asset owner");
            BridgeRegistry.beginReload(server); rejected(helper, cold::finish);
            var next = BridgeRegistry.bind(server); next.finish();
            helper.assertTrue(next.generation() > generation, "Reload gets a fresh epoch without renewing the old facade");
            BridgeRegistry.remove(server); rejected(helper, next::finish);
            var abandoned = BridgeRegistry.bindDeferred(() -> server); abandoned.invalidateBinding(); rejected(helper, abandoned::finish);
            helper.succeed();
        } finally { BridgeRegistry.remove(server); }
    }
    private static void rejected(GameTestHelper helper, Runnable call) {
        boolean rejected = false; try { call.run(); } catch (IllegalStateException expected) { rejected = "saodg.integration.stale_binding".equals(expected.getMessage()); }
        helper.assertTrue(rejected, "A stale, unavailable or competing facade must not gain registration authority");
    }
}
