package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;

/** Run separately from combat endurance: this fixture temporarily enables admission. */
@GameTestHolder("saodg_circuit")
@PrefixGameTestTemplate(false)
public final class CircuitFailureGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void malformedCircuitScenesAreRejectedBeforeActivation(GameTestHelper helper) throws Exception {
        var service = InstanceService.require(helper.getLevel().getServer());
        var source = com.google.gson.JsonParser.parseString(service.content().rooms().get("saodg:special/circuit").json()).getAsJsonObject();
        var parser = cn.saodg.infrastructure.content.ContentCatalog.class.getDeclaredMethod("parseRoom", String.class,
                com.google.gson.JsonObject.class, net.minecraft.server.packs.resources.ResourceManager.class, java.security.MessageDigest.class);
        parser.setAccessible(true);
        var cases = new ArrayList<com.google.gson.JsonObject>();
        var overlap = source.deepCopy(); overlap.getAsJsonArray("puzzle_controls").set(0, overlap.getAsJsonObject("puzzle_scene").getAsJsonArray("clue").deepCopy()); cases.add(overlap);
        var wrongBlock = source.deepCopy(); wrongBlock.getAsJsonArray("puzzle_controls").set(0, com.google.gson.JsonParser.parseString("[1,2,40]")); cases.add(wrongBlock);
        var duplicate = source.deepCopy(); var terminals = duplicate.getAsJsonObject("puzzle_scene").getAsJsonArray("terminals"); terminals.set(1, terminals.get(0).deepCopy()); cases.add(duplicate);
        var missingIndicator = source.deepCopy(); missingIndicator.getAsJsonObject("puzzle_scene").getAsJsonArray("indicators").remove(0); cases.add(missingIndicator);
        var missingScene = source.deepCopy(); missingScene.remove("puzzle_scene"); cases.add(missingScene);
        var unknown = source.deepCopy(); unknown.addProperty("puzzle", "invalid_circuit"); cases.add(unknown);
        for (var invalid : cases) {
            boolean rejected = false;
            try { parser.invoke(new cn.saodg.infrastructure.content.ContentCatalog(), "saodg:special/circuit", invalid,
                    helper.getLevel().getServer().getResourceManager(), java.security.MessageDigest.getInstance("SHA-256")); }
            catch (java.lang.reflect.InvocationTargetException expected) { rejected = expected.getCause() instanceof IllegalArgumentException; }
            helper.assertTrue(rejected, "Unsafe scene metadata/source markers must be rejected before gameplay: " + invalid);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "circuit_failure", timeoutTicks = 8000)
    public static void shortCircuitBlastsStrikesFailsOnceAndNeverAwardsASolve(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server);
        var world = server.getLevel(InstanceServiceDimension.KEY); var snapshot = service.content();
        var dungeon = snapshot.dungeons().get("saodg:ruins_01"); long seed = -1;
        for (long candidate = 0; candidate < 1000; candidate++) {
            var layout = new LayoutGenerator().generate(candidate, snapshot.hash(), dungeon.sequences().get("trial"), snapshot.pool(dungeon));
            if (layout.rooms().stream().anyMatch(room -> snapshot.rooms().get(room.definitionId()).puzzle().equals("circuit"))) { seed = candidate; break; }
        }
        helper.assertTrue(seed >= 0, "The actual pool must generate the circuit room");
        boolean enabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get(), rewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        var keep = helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
        boolean previousKeep = keep.get(); keep.set(true, server);
        int timeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(12000);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var observer = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(5, 2, 2)));
        var player = actor.player(); var peer = observer.player();
        var lobby = service.createLobby(player, "trial"); service.invite(player, peer); service.joinLobby(peer, player.getUUID());
        lobby = service.lobbyFor(player.getUUID()); service.confirm(peer, lobby.revision()); service.confirm(player, lobby.revision());
        UUID id = service.startLobby(player, service.lobbyFor(player.getUUID()).revision(), seed);
        int[] stage = {0}, clicked = {0}; long[] failedAt = {-1}; float[] health = {0}, peerHealth = {0}; int[] exploration = {0};
        long[] revision = {0}; Map<BlockPos, BlockState> structure = new HashMap<>();
        Runnable restore = () -> {
            keep.set(previousKeep, server);
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(enabled); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(rewards); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(timeout);
            server.getPlayerList().remove(player); server.getPlayerList().remove(peer); actor.channel().close(); observer.channel().close();
        };
        helper.onEachTick(() -> {
            if (server.getTickCount() % 5 != 0) { return; }
            try {
                var run = service.run(id);
                if (stage[0] == 4) {
                    if (run != null) { return; }
                    restore.run(); helper.succeed(); return;
                }
                helper.assertTrue(run != null && run.record.phase != RunPhase.ABORTED, "Short circuit must fail its room, not abort the entire run");
                if (run.record.phase != RunPhase.EXPLORING) { return; }
                var placed = run.layout.rooms().stream().filter(room -> run.snapshot.rooms().get(room.definitionId()).puzzle().equals("circuit")).findFirst().orElseThrow();
                var definition = run.snapshot.rooms().get(placed.definitionId());
                if (stage[0] == 0) {
                    service.teleportToRoom(run, player, placed.index());
                    service.encounters().authorizedSkillLocation(run, player);
                    player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(200); player.setHealth(200);
                    peerHealth[0] = peer.getHealth(); exploration[0] = service.encounters().score(run).exploration(); stage[0] = 1; return;
                }
                var room = service.encounters().rooms(id).get(placed.index()); if (room == null) { return; }
                var puzzle = room.puzzle;
                var control = StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(0));
                if (stage[0] == 1) {
                    if (clicked[0] < 3) {
                        player.invulnerableTime = 0; health[0] = player.getHealth();
                        CombatGameTest.click(service, run, player, control); clicked[0]++;
                        if (clicked[0] < 3) { helper.assertTrue(!puzzle.shortCircuited(), "Disconnected and partial star states must stay safe"); return; }
                    }
                    helper.assertTrue(puzzle.shortCircuited() && !puzzle.completed() && player.getHealth() < health[0], "Winding bypass must blast the trigger player and fail the puzzle");
                    helper.assertTrue(run.record.failedPuzzles.contains(placed.index()) && run.record.completed.contains(placed.index()), "Room failure must be distinct from a solved room, while allowing traversal");
                    var loaded = RunRecord.load(run.record.save()); helper.assertTrue(loaded.failedPuzzles.equals(run.record.failedPuzzles), "Failure must survive the actual persistence codec");
                    helper.assertTrue(service.encounters().score(run).exploration() == exploration[0] && puzzle.contributors().isEmpty(), "Failed wiring grants neither puzzle score nor contributor credit");
                    revision[0] = puzzle.revision(); failedAt[0] = server.getTickCount(); health[0] = player.getHealth();
                    var base = StructurePlacer.origin(run.record.slot, placed).offset(0, definition.baseY() - 64, 0);
                    for (var p : BlockPos.betweenClosed(base, base.offset(47, definition.height() - 1, 47))) { structure.put(p.immutable(), world.getBlockState(p)); }
                    stage[0] = 2; return;
                }
                if (stage[0] == 2) {
                    if (server.getTickCount() < failedAt[0] + 20) { return; }
                    helper.assertTrue(player.getHealth() < health[0], "The delayed lightning strike must actually damage the trigger player");
                    helper.assertTrue(peer.getHealth() == peerHealth[0], "A party member in another room must not receive the hazard");
                    helper.assertTrue(structure.entrySet().stream().allMatch(e -> world.getBlockState(e.getKey()).equals(e.getValue())), "Explosion and lightning must preserve every structure block");
                    var view = service.encounters().roomInteraction().view(player);
                    helper.assertTrue(view.getBoolean("puzzle_failed") && !view.getBoolean("reset_available"), "The UI must expose terminal failure and disable ordinary reset");
                    boolean rejected = false; try { service.encounters().resetPuzzle(player); } catch (IllegalStateException expected) { rejected = true; }
                    helper.assertTrue(rejected && puzzle.revision() == revision[0], "Ordinary reset cannot undo short circuit");
                    player.setShiftKeyDown(true);
                    CombatGameTest.click(service, run, player, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().reset()));
                    player.setShiftKeyDown(false);
                    helper.assertTrue(run.record.phase == RunPhase.EXPLORING, "Touching the disabled physical reset must not abort the run");
                    CombatGameTest.click(service, run, player, control); health[0] = player.getHealth(); stage[0] = 3; return;
                }
                if (stage[0] == 3 && server.getTickCount() >= failedAt[0] + 45) {
                    CombatGameTest.click(service, run, player, control);
                    helper.assertTrue(puzzle.revision() == revision[0] && player.getHealth() == health[0], "Retry after the input throttle must remain inert");
                    stage[0] = 5; return;
                }
                if (stage[0] == 5 && server.getTickCount() >= failedAt[0] + 65) {
                    helper.assertTrue(puzzle.revision() == revision[0] && player.getHealth() == health[0], "Duplicate controls must never retrigger the hazard");
                    service.abort(id, "circuit_fixture_complete"); stage[0] = 4;
                }
            } catch (Exception error) {
                if (service.run(id) != null) {
                    try { service.abort(id, "circuit_fixture_failed"); } catch (java.io.IOException cleanupError) { error.addSuppressed(cleanupError); }
                }
                restore.run(); throw new GameTestAssertException("Circuit failure integration: " + error);
            }
        });
    }
}
