package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.application.RewardService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.reward.RewardProfile;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder("saodg_circuit")
@PrefixGameTestTemplate(false)
public final class CircuitMotorGameTest {
    @GameTest(template = "empty", batch = "circuit_motor_success", timeoutTicks = 8000)
    public static void yClearsBeforeOptionalMotorAndDeltaSealsOnlyOneBonus(GameTestHelper helper) throws Exception {
        motor(helper, false);
    }

    @GameTest(template = "empty", batch = "circuit_motor_failure", timeoutTicks = 8000)
    public static void stoppingMotorKeepsSolvedScoreAndContributorCredit(GameTestHelper helper) throws Exception {
        motor(helper, true);
    }

    private static void motor(GameTestHelper helper, boolean failMotor) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server);
        var snapshot = service.content(); var dungeon = snapshot.dungeons().get("saodg:ruins_01");
        if (snapshot.pool(dungeon).stream().noneMatch(t -> snapshot.rooms().get(t.id()).puzzle().equals("circuit"))) {
            helper.succeed(); return;
        }
        long seed = -1;
        for (long candidate = 0; candidate < 1000; candidate++) {
            var layout = new LayoutGenerator().generate(candidate, snapshot.hash(), dungeon.sequences().get("trial"), snapshot.pool(dungeon));
            if (layout.rooms().stream().anyMatch(room -> snapshot.rooms().get(room.definitionId()).puzzle().equals("circuit"))) { seed = candidate; break; }
        }
        helper.assertTrue(seed >= 0, "Actual room pool contains a circuit room");
        boolean enabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get(), rewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        var keepInventory = helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
        boolean previousKeep = keepInventory.get(); keepInventory.set(true, server);
        int timeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(12000);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2))); var player = actor.player();
        var lobby = service.createLobby(player, "trial"); service.confirm(player, lobby.revision());
        UUID id = service.startLobby(player, service.lobbyFor(player.getUUID()).revision(), seed);
        int[] stage = {0}, clicks = {0}, solvedScore = {0}; long[] revision = {0}, finishAt = {0};
        Runnable restore = () -> {
            keepInventory.set(previousKeep, server);
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(enabled); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(rewards); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(timeout);
            server.getPlayerList().remove(player); actor.channel().close();
        };
        helper.onEachTick(() -> {
            if (server.getTickCount() % 5 != 0) { return; }
            try {
                var run = service.run(id);
                if (stage[0] == 6) {
                    if (run == null) { restore.run(); helper.succeed(); }
                    return;
                }
                helper.assertTrue(run != null && run.record.phase != RunPhase.ABORTED, "Optional challenge must not abort the dungeon");
                if (run.record.phase != RunPhase.EXPLORING) { return; }
                var placed = run.layout.rooms().stream().filter(room -> run.snapshot.rooms().get(room.definitionId()).puzzle().equals("circuit")).findFirst().orElseThrow();
                var definition = run.snapshot.rooms().get(placed.definitionId());
                if (stage[0] == 0) {
                    service.teleportToRoom(run, player, placed.index()); service.encounters().authorizedSkillLocation(run, player);
                    player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(200); player.setHealth(200);
                    stage[0] = 1; return;
                }
                var room = service.encounters().rooms(id).get(placed.index()); if (room == null) { return; }
                var puzzle = room.puzzle;
                var console = StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().reset());
                if (stage[0] == 1) {
                    int control = clicks[0] == 0 ? 2 : 1;
                    CombatGameTest.click(service, run, player, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(control)));
                    if (++clicks[0] < 2) { return; }
                    helper.assertTrue(puzzle.completed() && run.record.completed.contains(placed.index()) && !puzzle.motorStarted()
                            && run.record.circuitBonuses.isEmpty() && !run.record.failedPuzzles.contains(placed.index()), "Y must clear without starting the optional motor or granting bonus");
                    solvedScore[0] = service.encounters().score(run).exploration(); revision[0] = puzzle.revision();
                    var guide = service.encounters().roomInteraction().view(player);
                    helper.assertTrue(guide.getString("console_step").equals("saodg.guide.circuit.optional"), "Cleared room explicitly offers optional start rather than requiring more work");
                    stage[0] = 2; return;
                }
                if (stage[0] == 2) {
                    boolean rejected = false;
                    try { service.encounters().startMotor(player); } catch (IllegalStateException expected) { rejected = true; }
                    helper.assertTrue(rejected && puzzle.revision() == revision[0], "Motor intent cannot bypass console reach");
                    CombatGameTest.click(service, run, player, console);
                    helper.assertTrue(puzzle.motorStarted() && puzzle.completed(), "Physical console starts the optional motor after Y");
                    var view = service.encounters().roomInteraction().view(player);
                    helper.assertTrue(view.getBoolean("motor_started") && !view.getBoolean("motor_available") && view.getBoolean("completed"), "Public UI preserves clear state during motor challenge");
                    helper.assertTrue(view.getString("objective").equals("saodg.ui.motor_accelerating")
                            && view.getString("console_step").equals("saodg.puzzle.motor_accelerating"), "HUD and menu objective agree with the authoritative acceleration stage");
                    rejected = false;
                    try { service.encounters().roomInteraction().action(player, id, run.record.revision, "motor:" + placed.index() + ":" + revision[0]); }
                    catch (IllegalStateException expected) { rejected = true; }
                    helper.assertTrue(rejected, "Stale motor intent cannot restart the motor");
                    // Immediate delta and early star opening are both rejected by the actual controls.
                    clicks[0] = 0; finishAt[0] = server.getTickCount(); stage[0] = 3; return;
                }
                if (stage[0] == 3) {
                    long elapsed = server.getTickCount() - finishAt[0];
                    if (!failMotor && elapsed < 100) {
                        CombatGameTest.click(service, run, player, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(elapsed < 50 ? 2 : 1)));
                        helper.assertTrue(puzzle.controlValues().equals(List.of(1, 1, 0)) && !puzzle.shortCircuited(), "Early commands are interlocked without a hazard"); return;
                    }
                    int control = failMotor ? 0 : clicks[0] == 0 ? 1 : 2;
                    if (!failMotor && clicks[0] == 1 && elapsed < 115) { return; }
                    CombatGameTest.click(service, run, player, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(control)));
                    if (++clicks[0] < (failMotor ? 1 : 2)) { return; }
                    helper.assertTrue(puzzle.completed() && run.record.completed.contains(placed.index()) && !run.record.failedPuzzles.contains(placed.index())
                            && service.encounters().score(run).exploration() == solvedScore[0] && puzzle.contributors().contains(player.getUUID()), "Stop or delta must preserve Y solve score and participation");
                    helper.assertTrue(!puzzle.shortCircuited() && puzzle.circuitBonusCompleted() != failMotor
                            && run.record.circuitBonuses.contains(placed.index()) != failMotor, "Only successful optional delta seals a bonus");
                    var loaded = RunRecord.load(run.record.save());
                    helper.assertTrue(loaded.circuitBonuses.equals(run.record.circuitBonuses) && loaded.failedPuzzles.isEmpty(), "Saved bonus stays separate from failed room state");
                    if (!failMotor) {
                        var corrupt = run.record.save(); corrupt.putIntArray("circuit_bonuses", new int[] {placed.index(), placed.index()});
                        boolean rejected = false; try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
                        helper.assertTrue(rejected, "Duplicated saved bonus identities must be rejected");
                    }
                    revision[0] = puzzle.revision(); finishAt[0] = server.getTickCount() + 30; stage[0] = 4; return;
                }
                if (stage[0] == 4) {
                    if (!failMotor) { CombatGameTest.click(service, run, player, console); }
                    if (server.getTickCount() < finishAt[0]) { return; }
                    stage[0] = 5; return;
                }
                if (stage[0] == 5) {
                    if (!failMotor) { CombatGameTest.click(service, run, player, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(0))); }
                    helper.assertTrue(run.record.circuitBonuses.size() == (failMotor ? 0 : 1), "Repeated controls cannot duplicate reward");
                    service.abort(id, "motor_fixture_complete"); stage[0] = 6;
                }
            } catch (Exception error) {
                try { if (service.run(id) != null) { service.abort(id, "motor_fixture_failed"); } }
                catch (java.io.IOException cleanup) { error.addSuppressed(cleanup); }
                restore.run(); throw new GameTestAssertException("Circuit motor integration: " + error);
            }
        });
    }

    @GameTest(template = "empty", batch = "circuit_bonus_reward", timeoutTicks = 400)
    public static void bonusUsesFixedPersonalOfferAndSurvivesJournalReloadWithoutDoublePayment(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var player = actor.player(); var state = new CompoundTag(); state.put("rewards", new ListTag()); state.put("outbox", new ListTag());
        var disk = new AtomicNbtStore(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data/motor_reward_" + UUID.randomUUID() + ".nbt"));
        var owner = new NativeRewardTransactionPort(cn.saodg.infrastructure.persistence.PlayerSaveBarrier.nativeFiles(server));
        var service = new RewardService(server, state, () -> disk.save(state), () -> true, owner);
        var completion = new RewardService.Completion(UUID.randomUUID(), "saodg:ruins_01", "trial", "motor-test", 300, 1000,
                Map.of(player.getUUID(), new RewardService.Evidence(1000, 1), UUID.randomUUID(), new RewardService.Evidence(0, 0)), 1);
        var profile = new RewardProfile("motor-test", List.of(), List.of(new RewardProfile.Chest("common", 0, 0, List.of())));
        try {
            service.prepareCompletionForPort(completion, profile, owner.id(), true);
            var offer = service.offers(player.getUUID()).stream().filter(value -> value.kind() == RewardOperation.Kind.BASE).findFirst().orElseThrow();
            helper.assertTrue(offer.choices().get("base").dungeonXp() == 180 && state.getList("rewards", Tag.TAG_COMPOUND).size() == 2, "Exactly one eligible member gets the 120 base + 60 motor XP offer");
            long before = NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp");
            helper.assertTrue(service.claim(player, offer.id(), "base", 0).status() == RewardService.Status.APPLIED, "Bonus must use the actual atomic player-save transaction");
            var saved = disk.load(); var recovered = new RewardService(server, saved, () -> disk.save(saved), () -> true, owner);
            recovered.prepareCompletionForPort(completion, profile, owner.id(), true);
            for (int i = 0; i < 10; i++) { helper.assertTrue(recovered.claim(player, offer.id(), "base", 0).status() == RewardService.Status.ALREADY_APPLIED, "Replayed bonus claim remains idempotent"); }
            helper.assertTrue(recovered.offers(player.getUUID()).size() == 2 && NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp") == before + 180,
                    "Journal reload cannot duplicate the bonus or its offers");
            boolean rejected = false;
            try { recovered.prepareCompletionForPort(new RewardService.Completion(completion.runId(), completion.dungeon(), completion.difficulty(), completion.contentHash(), completion.score(), completion.elapsed(), completion.members(), 2), profile, owner.id(), true); }
            catch (IllegalStateException expected) { rejected = true; }
            helper.assertTrue(rejected, "Changing the bonus count conflicts with the frozen reward identity"); helper.succeed();
        } finally { server.getPlayerList().remove(player); actor.channel().close(); }
    }
}
