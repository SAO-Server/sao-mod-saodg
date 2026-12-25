package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.*;
import cn.saodg.infrastructure.content.ContentCatalog;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.security.MessageDigest;
import java.util.*;

@GameTestHolder("saodg_height")
@PrefixGameTestTemplate(false)
public final class RoomHeightGameTest {
    // Two full manifest passes use the production cooperative slice, not a fixed blocks-per-tick rate.
    @GameTest(template = "empty", batch = "height_cleanup", timeoutTicks = 4000)
    public static void authoredHeightAlignsPortsMarkersPlacementAndSavedCleanup(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var level = server.getLevel(InstanceServiceDimension.KEY);
        var original = Saodg.CONTENT.snapshot();
        var source = original.rooms().values().stream().filter(r -> r.kind() == Layout.Kind.ELITE)
                .sorted(Comparator.comparing(DungeonContent.Room::id)).findFirst().orElseThrow();
        int cellSize = source.shape().cellSize(), cellStride = source.shape().stride();
        int raisedDoorY = source.doorY() + 8, expectedBaseY = 66 - raisedDoorY;
        var json = JsonParser.parseString(source.json()).getAsJsonObject(); json.addProperty("schema_version", 4); json.addProperty("door_y", raisedDoorY);
        int fixtureHeight = source.height() + 8;
        json.remove("parts"); json.addProperty("template", "saodg_height:raised_fixture");
        json.getAsJsonArray("size").set(1, new JsonPrimitive(fixtureHeight));
        for (var value : json.getAsJsonArray("ports")) { shift(value.getAsJsonObject().getAsJsonArray("min")); shift(value.getAsJsonObject().getAsJsonArray("max")); }
        for (String key : List.of("spawns", "secrets", "puzzle_controls", "boss_seals")) {
            if (json.has(key)) { for (var value : json.getAsJsonArray(key)) { shift(value.getAsJsonArray()); } }
        }
        shift(json.getAsJsonArray("arrival"));
        for (var scene : json.getAsJsonArray("secret_scenes")) { shift(scene.getAsJsonObject().getAsJsonArray("clue")); }
        var template = source.parts().get(0).nbt(); template.getList("size", Tag.TAG_INT).set(1, IntTag.valueOf(fixtureHeight));
        var blocks = template.getList("blocks", Tag.TAG_COMPOUND); var palette = template.getList("palette", Tag.TAG_COMPOUND);
        int air = -1, stone = -1;
        for (int i = 0; i < palette.size(); i++) {
            if (palette.getCompound(i).getString("Name").equals("minecraft:air")) { air = i; }
            if (palette.getCompound(i).getString("Name").equals("minecraft:stone_bricks")) { stone = i; }
        }
        if (air < 0) { var e = new CompoundTag(); e.putString("Name", "minecraft:air"); air = palette.size(); palette.add(e); }
        if (stone < 0) { var e = new CompoundTag(); e.putString("Name", "minecraft:stone_bricks"); stone = palette.size(); palette.add(e); }
        helper.assertTrue(air >= 0 && stone >= 0, "Fixture needs explicit air and masonry palette entries");
        for (var value : blocks) { var position = ((CompoundTag) value).getList("pos", Tag.TAG_INT); position.set(1, IntTag.valueOf(position.getInt(1) + 8)); }
        for (int x = 0; x < cellSize; x++) { for (int z = 0; z < cellSize; z++) { for (int y = 0; y < 8; y++) {
            var block = new CompoundTag(); var position = new ListTag(); position.add(IntTag.valueOf(x)); position.add(IntTag.valueOf(y)); position.add(IntTag.valueOf(z));
            block.put("pos", position); block.putInt("state", x == 4 && z == 4 && y == 1 ? stone : air); blocks.add(block);
        } } }
        var bytes = new ByteArrayOutputStream(); NbtIo.writeCompressed(template, bytes);
        var resources = server.getResourceManager(); var path = new net.minecraft.resources.ResourceLocation("saodg_height", "structures/raised_fixture.nbt");
        var resource = new Resource(resources.getResourceOrThrow(new net.minecraft.resources.ResourceLocation("saodg_height", "structures/empty.nbt")).source(), () -> new ByteArrayInputStream(bytes.toByteArray()));
        var replacement = (ResourceManager) Proxy.newProxyInstance(ResourceManager.class.getClassLoader(), new Class<?>[] {ResourceManager.class}, (proxy, method, args) -> {
            if (args != null && args.length == 1 && path.equals(args[0])) {
                if (method.getName().equals("getResourceOrThrow")) { return resource; }
                if (method.getName().equals("getResource")) { return Optional.of(resource); }
            }
            return method.invoke(resources, args);
        });
        var parser = ContentCatalog.class.getDeclaredMethod("parseRoom", String.class, JsonObject.class, ResourceManager.class, MessageDigest.class); parser.setAccessible(true);
        var room = (DungeonContent.Room) parser.invoke(new ContentCatalog(), source.id(), json, replacement, MessageDigest.getInstance("SHA-256"));
        helper.assertTrue(room.doorY() == raisedDoorY && room.baseY() == expectedBaseY && room.secretScenes().size() == source.secretScenes().size(), "Schema 4 retains secret scenes and configured local doorway height");
        helper.assertTrue(room.ports().equals(source.ports()), "Differently authored heights must expose the same graph port plane");
        var rooms = new HashMap<>(original.rooms()); rooms.put(room.id(), room);
        var snapshot = new DungeonContent.Snapshot(original.hash(), rooms, original.dungeons(), original.rewards(), original.encounters(), original.bosses());
        for (int turns = 0; turns < 4; turns++) {
            final int rotation = turns;
            var placed = new Layout.PlacedRoom(0, room.id(), room.kind(), new Cell(1, 1), turns, room.shape().rotate(turns), room.ports().stream().map(port -> port.rotate(room.shape(), rotation, cellSize)).toList());
            var layout = new Layout(0, snapshot.hash(), List.of(placed), List.of());
            var writes = StructurePlacer.prepare(level, 18, layout, snapshot);
            helper.assertTrue(writes.stream().anyMatch(write -> write.position().equals(StructurePlacer.world(18, placed, room, new Point(4, 1, 4))) && write.state().is(Blocks.STONE_BRICKS)), "Basement block must be written below old world Y64 in every rotation");
            helper.assertTrue(StructurePlacer.world(18, placed, room, room.arrival()).getY() == expectedBaseY + room.arrival().y()
                    && StructurePlacer.world(18, placed, room, room.spawns().get(0)).getY() == expectedBaseY + room.spawns().get(0).y(), "Arrival and spawns follow the same authored transform");
            for (var port : room.ports()) {
                helper.assertTrue(StructurePlacer.world(18, placed, room, port.min().add(new Point(0, raisedDoorY - 2, 0))).getY() == 66, "Authored port bottom must align to common world doorway Y66");
            }
        }
        for (String invalid : List.of("1", Integer.toString(fixtureHeight - 5), raisedDoorY + ".5", "\"" + raisedDoorY + "\"")) {
            var malformed = json.deepCopy(); malformed.add("door_y", JsonParser.parseString(invalid)); boolean rejected = false;
            try { parser.invoke(new ContentCatalog(), source.id(), malformed, replacement, MessageDigest.getInstance("SHA-256")); }
            catch (InvocationTargetException expected) { rejected = expected.getCause() instanceof IllegalArgumentException; }
            helper.assertTrue(rejected, "Unsafe/mistyped door_y must be rejected: " + invalid);
        }
        var definition = original.dungeons().get("saodg:ruins_01");
        Layout layout = null;
        for (long seed = 0; seed < 64; seed++) {
            var candidate = new LayoutGenerator().generate(seed, snapshot.hash(), definition.sequences().get("standard"), snapshot.pool(definition));
            if (candidate.rooms().stream().anyMatch(placed -> placed.definitionId().equals(room.id()))) { layout = candidate; break; }
        }
        helper.assertTrue(layout != null, "A real generated graph must contain the raised doorway room");
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "standard");
        var tag = record.save(); var loaded = RunRecord.load(tag);
        helper.assertTrue(loaded.regions.equals(record.regions), "Mixed room heights must survive the actual run codec");
        var runtimeRun = new InstanceService.RuntimeRun(record, layout, snapshot);
        var raised = layout.rooms().stream().filter(placed -> placed.definitionId().equals(room.id())).findFirst().orElseThrow();
        helper.assertTrue(InstanceService.require(server).inside(runtimeRun, StructurePlacer.world(0, raised, room, new Point(4, 2, 4))), "Instance movement boundaries must allow the configured basement");
        var legacy = tag.copy(); legacy.getList("regions", Tag.TAG_COMPOUND).forEach(value -> ((CompoundTag) value).remove("base_y"));
        helper.assertTrue(RunRecord.load(legacy).regions.stream().allMatch(region -> region.baseY() == 64), "Old manifests default to their original Y64 base");
        var missing = tag.copy(); missing.getList("regions", Tag.TAG_COMPOUND).getCompound(0).remove("base_y");
        var mistyped = tag.copy(); mistyped.getList("regions", Tag.TAG_COMPOUND).getCompound(0).putString("base_y", "64");
        for (var corrupt : List.of(missing, mistyped)) {
            boolean rejected = false; try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Partially missing or mistyped vertical extents cannot select guessed cleanup areas");
        }
        for (int invalid : new int[] {0, 23, 65}) {
            var corrupt = tag.copy(); corrupt.getList("regions", Tag.TAG_COMPOUND).getCompound(0).putInt("base_y", invalid); boolean rejected = false;
            try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Corrupt vertical cleanup extents must fail closed");
        }
        var region = new RunRecord.Region(0, new Cell(1, 1), fixtureHeight, false, cellStride, expectedBaseY);
        var belowOldFloor = new BlockPos(18 * 1024 + cellStride + 4, expectedBaseY + 1, cellStride + 4); var outside = belowOldFloor.atY(expectedBaseY - 1);
        helper.assertTrue(level.getBlockState(belowOldFloor).isAir() && level.getBlockState(outside).isAir(), "Cleanup location must be isolated");
        level.setBlock(belowOldFloor, Blocks.STONE_BRICKS.defaultBlockState(), 2); level.setBlock(outside, Blocks.STONE_BRICKS.defaultBlockState(), 2);
        var cleanup = new CleanupJob(level, UUID.randomUUID(), 18, List.of(region), entity -> false);
        helper.onEachTick(() -> {
            if (!cleanup.tick(2048)) { return; } cleanup.close();
            helper.assertTrue(level.getBlockState(belowOldFloor).isAir() && level.getBlockState(outside).is(Blocks.STONE_BRICKS), "Cleanup must clear saved basement height and preserve blocks below its actual base");
            helper.assertTrue(cleanup.ticketCount() == 0, "Height-aware cleanup must release tickets");
            level.setBlock(outside, Blocks.AIR.defaultBlockState(), 2); helper.succeed();
        });
    }
    private static void shift(JsonArray point) { point.set(1, new JsonPrimitive(point.get(1).getAsInt() + 8)); }
}
