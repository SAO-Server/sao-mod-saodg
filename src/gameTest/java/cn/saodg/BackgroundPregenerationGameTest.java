package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraftforge.gametest.*;

@GameTestHolder("saodg_pregen")
@PrefixGameTestTemplate(false)
public final class BackgroundPregenerationGameTest {
    @GameTest(template = "empty", batch = "background_pregeneration", timeoutTicks = 6000)
    public static void spareIsJournaledClaimedAcceleratedAndReplenished(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var runtime = InstanceService.require(server);
        helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(true, server);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        // GameTestServer reports isDedicatedServer() == false; this fixture opts in explicitly.
        boolean previousSingleplayer = SaodgConfig.SINGLEPLAYER_BACKGROUND_PREGENERATION.get();
        boolean previousBackground = SaodgConfig.BACKGROUND_PREGENERATION.get();
        int previousBgBudget = SaodgConfig.BACKGROUND_BLOCK_BUDGET.get();
        int previousBlockBudget = SaodgConfig.BLOCK_BUDGET.get();
        int previousCleanupBudget = SaodgConfig.CLEANUP_BLOCK_BUDGET.get();
        boolean previousUnrestricted = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        boolean previousRewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        SaodgConfig.SINGLEPLAYER_BACKGROUND_PREGENERATION.set(true);
        SaodgConfig.BACKGROUND_PREGENERATION.set(true);
        SaodgConfig.BACKGROUND_BLOCK_BUDGET.set(1);
        SaodgConfig.BLOCK_BUDGET.set(8192);
        SaodgConfig.CLEANUP_BLOCK_BUDGET.set(8192);
        SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true);
        SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
        var field = InstanceService.class.getDeclaredField("preparedPlans"); field.setAccessible(true);
        var cache = (cn.saodg.platform.forge.PreparedPlanCache) field.get(runtime);
        var selected = new InstanceService.RuntimeRun[1];
        helper.startSequence().thenWaitUntil(() -> {
            selected[0] = runtime.runs().stream().filter(r -> r.record.background).findFirst().orElse(null);
            helper.assertTrue(selected[0] != null, "A single spare should be scheduled without a lobby");
        }).thenExecute(() -> {
            try {
                var spare = selected[0];
                helper.assertTrue(spare.record.members.isEmpty() && !spare.record.rewardsEnabled, "Spare has no players or rewards");
                helper.assertTrue(RunRecord.load(spare.record.save()).background, "Restart journal preserves empty-roster ownership");
                var ordinary = spare.record.save(); ordinary.putBoolean("background", false);
                boolean rejected = false;
                try { RunRecord.load(ordinary); } catch (Exception expected) { rejected = true; }
                helper.assertTrue(rejected, "Ordinary runs must still reject empty rosters");
                helper.assertTrue(runtime.startEnvironmentBlocker().isEmpty(), "Spare reservation must not block admission");
                var lobby = runtime.createLobby(actor.player(), spare.record.difficulty); runtime.confirm(actor.player(), lobby.revision(), true);
                var id = runtime.startLobby(actor.player(), lobby.revision());
                selected[0] = runtime.run(id);
                helper.assertTrue(id.equals(spare.record.id) && selected[0].placer == spare.placer && !selected[0].record.background,
                        "Partial spare transfers its slot and placement cursor to the actual roster");
                SaodgConfig.BACKGROUND_PREGENERATION.set(false);
            } catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenWaitUntil(() -> helper.assertTrue(selected[0].earlyAdmitted && selected[0].record.phase == RunPhase.GENERATING,
                "All players enter the sealed initial room before the rest is placed"))
        .thenExecute(() -> {
            helper.assertTrue(selected[0].placer.remaining() > 0 && actor.player().level().dimension().equals(selected[0].record.dimensionKey())
                    && !runtime.canAct(actor.player().getUUID()), "Waiting player cannot act while unfinished rooms remain");
            helper.assertTrue(selected[0].record.elapsed == 0, "Run timer does not start during entrance waiting");
            var entrance = selected[0].layout.rooms().get(0);
            var port = cn.saodg.domain.layout.RoomGeometry.port(entrance.ports().get(0));
            var gate = cn.saodg.platform.forge.StructurePlacer.origin(selected[0].record.slot, entrance).offset(port.min().x(), port.min().y(), port.min().z());
            helper.assertTrue(actor.player().level().getBlockState(gate).is(net.minecraft.world.level.block.Blocks.BARRIER), "Initial room gate stays physically sealed during generation");
            float before = actor.player().getHealth(); actor.player().hurt(actor.player().damageSources().generic(), 1);
            helper.assertTrue(actor.player().getHealth() == before, "Waiting inside the initial room is protected from damage");
        }).thenWaitUntil(() -> helper.assertTrue(selected[0].record.phase == RunPhase.EXPLORING,
                "Foreground budget completes a spare that was generated at one block per tick"))
        .thenExecute(() -> {
            try {
                var entrance = selected[0].layout.rooms().get(0); var port = cn.saodg.domain.layout.RoomGeometry.port(entrance.ports().get(0));
                var gate = cn.saodg.platform.forge.StructurePlacer.origin(selected[0].record.slot, entrance).offset(port.min().x(), port.min().y(), port.min().z());
                helper.assertTrue(!actor.player().level().getBlockState(gate).is(net.minecraft.world.level.block.Blocks.BARRIER), "Temporary gate opens only after placement completes");
                runtime.abort(selected[0].record.id, "test_cleanup"); }
            catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenWaitUntil(() -> helper.assertTrue(runtime.run(selected[0].record.id) == null, "Claimed instance must safely release its slot"))
        .thenExecute(() -> { SaodgConfig.BACKGROUND_BLOCK_BUDGET.set(8192); SaodgConfig.BACKGROUND_PREGENERATION.set(true); })
        .thenWaitUntil(() -> {
            selected[0] = runtime.runs().stream().filter(r -> r.record.background && r.record.phase == RunPhase.READY).findFirst().orElse(null);
            helper.assertTrue(selected[0] != null, "Consumed spare is replenished and can finish without admitting players");
        }).thenWaitUntil(() -> {
            try { helper.assertTrue(cache.count(runtime.content().hash(), "saodg:ruins_01", selected[0].record.difficulty) == 3
                    && runtime.runs().stream().filter(r -> r.record.background).count() == 1, "Three persisted plans but exactly one physical standby"); }
            catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenExecute(() -> {
            try {
                var spare = selected[0];
                var lobby = runtime.createLobby(actor.player(), spare.record.difficulty); runtime.confirm(actor.player(), lobby.revision(), true);
                var id = runtime.startLobby(actor.player(), lobby.revision()); selected[0] = runtime.run(id);
                helper.assertTrue(id.equals(spare.record.id) && selected[0].record.phase == RunPhase.READY, "Completed spare bypasses placement");
                SaodgConfig.BACKGROUND_PREGENERATION.set(false);
                helper.assertTrue(SaodgConfig.DIFFICULTIES.stream().map(d -> SaodgConfig.DIFFICULTY.get(d).requiredFloor().getDefault()).toList()
                        .equals(java.util.List.of(0, 5, 10, 15)), "Default admission floors are 0/5/10/15");
            } catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenWaitUntil(() -> helper.assertTrue(selected[0].record.phase == RunPhase.EXPLORING, "Ready spare enters through normal arrival checks"))
        .thenExecute(() -> {
            try { runtime.abort(selected[0].record.id, "test_cleanup"); }
            catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenWaitUntil(() -> helper.assertTrue(runtime.run(selected[0].record.id) == null, "Ready spare also cleans safely"))
        .thenExecute(() -> {
            SaodgConfig.SINGLEPLAYER_BACKGROUND_PREGENERATION.set(previousSingleplayer);
            SaodgConfig.BACKGROUND_PREGENERATION.set(previousBackground);
            SaodgConfig.BACKGROUND_BLOCK_BUDGET.set(previousBgBudget);
            SaodgConfig.BLOCK_BUDGET.set(previousBlockBudget);
            SaodgConfig.CLEANUP_BLOCK_BUDGET.set(previousCleanupBudget);
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(previousUnrestricted);
            SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(previousRewards);
            server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
        })
        .thenSucceed();
    }
}
