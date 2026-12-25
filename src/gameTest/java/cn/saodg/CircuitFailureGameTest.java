package cn.saodg;

import cn.saodg.application.InstanceService;
import net.minecraft.gametest.framework.*;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;

/** Invalid room metadata must still be rejected after the contactor migration. */
@GameTestHolder("saodg_circuit")
@PrefixGameTestTemplate(false)
public final class CircuitFailureGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void malformedCircuitScenesAreRejectedBeforeActivation(GameTestHelper helper) throws Exception {
        var service = InstanceService.require(helper.getLevel().getServer());
        var circuitRoom = service.content().rooms().get("saodg:special/circuit");
        if (circuitRoom == null) {
            var activePuzzle = service.content().rooms().values().stream()
                    .filter(r -> r.kind() == cn.saodg.domain.layout.Layout.Kind.PUZZLE && r.puzzleScene() != null)
                    .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id))
                    .findFirst().orElseThrow();
            var source = com.google.gson.JsonParser.parseString(activePuzzle.json()).getAsJsonObject();
            var parser = cn.saodg.infrastructure.content.ContentCatalog.class.getDeclaredMethod("parseRoom", String.class,
                    com.google.gson.JsonObject.class, net.minecraft.server.packs.resources.ResourceManager.class, java.security.MessageDigest.class);
            parser.setAccessible(true);
            var cases = new ArrayList<com.google.gson.JsonObject>();
            var overlap = source.deepCopy(); overlap.getAsJsonArray("puzzle_controls").set(0, overlap.getAsJsonObject("puzzle_scene").getAsJsonArray("clue").deepCopy()); cases.add(overlap);
            var wrongBlock = source.deepCopy(); wrongBlock.getAsJsonArray("puzzle_controls").set(0, com.google.gson.JsonParser.parseString("[1,2,40]")); cases.add(wrongBlock);
            var unknown = source.deepCopy(); unknown.addProperty("puzzle", "invalid_circuit"); cases.add(unknown);
            for (var invalid : cases) {
                boolean rejected = false;
                try { parser.invoke(new cn.saodg.infrastructure.content.ContentCatalog(), activePuzzle.id(), invalid,
                        helper.getLevel().getServer().getResourceManager(), java.security.MessageDigest.getInstance("SHA-256")); }
                catch (java.lang.reflect.InvocationTargetException expected) { rejected = expected.getCause() instanceof IllegalArgumentException; }
                helper.assertTrue(rejected, "Unsafe scene metadata/source markers must be rejected before gameplay: " + invalid);
            }
            helper.succeed();
            return;
        }
        var source = com.google.gson.JsonParser.parseString(circuitRoom.json()).getAsJsonObject();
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

}
