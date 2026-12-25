package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.infrastructure.content.ContentCatalog;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Checks the production 33/49-grid write plan against Minecraft's real collision shapes.
 * No authored worlds or multiplayer saves are written by this fixture.
 */
@GameTestHolder("saodg_selected")
@PrefixGameTestTemplate(false)
public final class SelectedRoomsGameTest {
    private record Case(DungeonContent.Room room, int rotation) {}
    @GameTest(template = "empty", timeoutTicks = 4000)
    public static void selectedSourceGeometryAndRuntimeRoutes(GameTestHelper helper) {
        verifyRooms(helper, room -> room.identity() != null);
    }

    static void verifyRooms(GameTestHelper helper, java.util.function.Predicate<DungeonContent.Room> filter) {
        var runtime = InstanceService.require(helper.getLevel().getServer());
        var snapshot = runtime.content();
        var selected = snapshot.rooms().values().stream().filter(filter).sorted(Comparator.comparing(DungeonContent.Room::id))
                .flatMap(room -> room.rotations().stream().map(rotation -> new Case(room, rotation))).toList();
        helper.assertTrue(!selected.isEmpty(), "Selected room definitions must actually load through ContentCatalog: " + runtime.catalog().lastError());
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var report = new JsonObject(); var results = new JsonArray(); report.add("rooms", results);
        report.addProperty("method", "production_33_or_49_grid_plan; Minecraft collision shapes; swept 0.6x1.8 player; half-block walking; closed-port air flood");
        report.addProperty("multiplayer_verified", false);
        int[] index = {0}; var failed = new ArrayList<String>();
        helper.onEachTick(() -> {
            if (index[0] == selected.size()) {
                try {
                    report.addProperty("catalog_sha256", snapshot.hash());
                    report.addProperty("passed", failed.isEmpty());
                    Files.writeString(Path.of("selected-room-runtime.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report), StandardCharsets.UTF_8);
                } catch (Exception error) { throw new IllegalStateException(error); }
                helper.assertTrue(failed.isEmpty(), "Rejected selected rooms: " + failed);
                helper.succeed(); return;
            }
            var selectedCase = selected.get(index[0]++); var definition = selectedCase.room(); int rotation = selectedCase.rotation();
            var row = new JsonObject(); var errors = new JsonArray();
            row.addProperty("id", definition.id()); row.add("errors", errors);
            row.addProperty("rotation", rotation * 90);
            try {
                row.addProperty("definition_sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                        ContentCatalog.canonical(JsonParser.parseString(definition.json())).getBytes(StandardCharsets.UTF_8))));
                var placed = new Layout.PlacedRoom(0, definition.id(), definition.kind(), new Cell(0, 0), rotation, definition.shape().rotate(rotation),
                        definition.ports().stream().map(port -> port.rotate(definition.shape(), rotation, definition.shape().cellSize())).toList());
                for (var part : definition.parts()) {
                    for (var value : part.nbt().getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                        var tag = (net.minecraft.nbt.CompoundTag) value;
                        var state = net.minecraft.nbt.NbtUtils.readBlockState(level.holderLookup(net.minecraft.core.registries.Registries.BLOCK), tag);
                        var actual = net.minecraft.nbt.NbtUtils.writeBlockState(state).getCompound("Properties");
                        for (String key : tag.getCompound("Properties").getAllKeys()) {
                            if (!actual.contains(key) || !actual.getString(key).equals(tag.getCompound("Properties").getString(key))) {
                                throw new IllegalArgumentException("Unregistered block property: " + tag);
                            }
                        }
                    }
                }
                var writes = StructurePlacer.prepare(level, 0, new Layout(0, snapshot.hash(), List.of(placed), List.of()), snapshot);
                var base = StructurePlacer.origin(0, placed).offset(0, definition.baseY() - 64, 0);
                var arrival = StructurePlacer.world(0, placed, definition, definition.arrival()).subtract(base);
                if (!new Space(definition, placed.shape(), writes, base).enclosed(arrival)) { errors.add("封闭声明外门后，实际放置计划仍与外界空气连通"); }
                // Match RoomTraversalGameTest: inspect authored walking routes without
                // graph-specific unused-port caps, which now extend behind the face.
                // The capped production plan above still checks enclosure; the wall-fill
                // fixture checks actual unused-port sealing and material selection.
                var templateRoom = new Layout.PlacedRoom(placed.index(), placed.definitionId(), placed.kind(),
                        placed.origin(), placed.rotation(), placed.shape(), List.of());
                var templateWrites = StructurePlacer.prepare(level, 0, new Layout(0, snapshot.hash(), List.of(templateRoom), List.of()), snapshot);
                var space = new Space(definition, placed.shape(), templateWrites, base);
                // Check every authored opening, including its supporting floor.
                var targets = new ArrayList<BlockPos>();
                for (var port : placed.ports()) {
                    var physical = RoomGeometry.port(port); var origin = StructurePlacer.origin(0, placed);
                    var min = origin.offset(physical.min().x(), physical.min().y(), physical.min().z()).subtract(base);
                    var max = origin.offset(physical.max().x(), physical.max().y(), physical.max().z()).subtract(base);
                    for (var at : BlockPos.betweenClosed(min, max)) { space.states.remove(at.asLong()); }
                    for (int x = min.getX(); x <= max.getX(); x++) {
                        for (int z = min.getZ(); z <= max.getZ(); z++) {
                            if (!space.support(x + .5, min.getY(), z + .5)) { errors.add("六格门宽未完整铺设可支撑地板: " + port.id()); }
                        }
                    }
                    var middle = new BlockPos((min.getX() + max.getX()) / 2, min.getY(), (min.getZ() + max.getZ()) / 2);
                    targets.add(middle);
                }
                for (var spawn : definition.spawns()) { targets.add(StructurePlacer.world(0, placed, definition, spawn).subtract(base)); }
                for (var seal : definition.bossSeals()) { targets.add(StructurePlacer.world(0, placed, definition, seal).subtract(base)); }
                var upper = java.util.Map.ofEntries(
                        java.util.Map.entry("saodg:ruins/entrance_01", List.of(new cn.saodg.domain.layout.Point(24, 6, 37), new cn.saodg.domain.layout.Point(10, 2, 18), new cn.saodg.domain.layout.Point(39, 2, 17), new cn.saodg.domain.layout.Point(8, 6, 38), new cn.saodg.domain.layout.Point(39, 6, 38))),
                        java.util.Map.entry("saodg:ruins/elite_01", List.of(new cn.saodg.domain.layout.Point(18, 4, 11))),
                        java.util.Map.entry("saodg:ruins/elite_02", List.of(new cn.saodg.domain.layout.Point(18, 4, 10))),
                        java.util.Map.entry("saodg:ruins/elite_03", List.of(new cn.saodg.domain.layout.Point(14, 4, 14), new cn.saodg.domain.layout.Point(7, 6, 11))),
                        java.util.Map.entry("saodg:ruins/elite_hall", List.of(new cn.saodg.domain.layout.Point(11, 8, 30), new cn.saodg.domain.layout.Point(84, 8, 65))),
                        java.util.Map.entry("saodg:ruins/puzzle_02", List.of(new cn.saodg.domain.layout.Point(43, 6, 24))),
                        java.util.Map.entry("saodg:special/balance", List.of(new cn.saodg.domain.layout.Point(24, 4, 13))),
                        java.util.Map.entry("saodg:special/flow", List.of(new cn.saodg.domain.layout.Point(44, 6, 25))),
                        java.util.Map.entry("saodg:special/circuit", List.of(new cn.saodg.domain.layout.Point(6, 6, 20))));
                for (var p : upper.getOrDefault(definition.id(), List.of())) { targets.add(StructurePlacer.world(0, placed, definition, p).subtract(base)); }
                var interactions = new ArrayList<cn.saodg.domain.layout.Point>(definition.controls());
                interactions.addAll(definition.secrets());
                definition.secretScenes().forEach(scene -> interactions.add(scene.clue()));
                if (definition.puzzleScene() != null) {
                    interactions.add(definition.puzzleScene().clue()); interactions.add(definition.puzzleScene().reset());
                }
                var markers = interactions.stream().map(p -> StructurePlacer.world(0, placed, definition, p).subtract(base)).toList();
                var route = space.walk(arrival, targets, markers);
                for (var error : route) { errors.add(error); }
                row.addProperty("parts", definition.parts().size()); row.addProperty("ports", definition.ports().size());
                row.addProperty("reachable_poses", space.reachable);
            } catch (Exception | AssertionError error) { errors.add(error.toString()); }
            boolean passed = errors.isEmpty(); row.addProperty("passed", passed); results.add(row);
            if (!passed) { failed.add(definition.id()); }
            cn.saodg.bootstrap.Saodg.LOGGER.info("SAODG selected audit: {} passed={} errors={}", definition.id(), passed, errors);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 4000)
    public static void selectedDefinitionsKeepAllDifficultyLayoutsValid(GameTestHelper helper) {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content();
        var dungeon = snapshot.dungeons().get("saodg:ruins_01");
        var sequences = dungeon.sequences().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).toList();
        int[] index = {0}; Set<String> used = new HashSet<>();
        helper.onEachTick(() -> {
            if (index[0] == sequences.size() * 32) {
                helper.assertTrue(!used.isEmpty(), "Selected rooms must be selected by actual generation"); helper.succeed(); return;
            }
            var sequence = sequences.get(index[0] / 32); long seed = index[0]++ % 32;
            var layout = new LayoutGenerator().generate(seed, snapshot.hash(), sequence.getValue(), snapshot.pool(dungeon));
            layout.rooms().stream().filter(room -> room.definitionId().startsWith("saodg:finalized/")).forEach(room -> used.add(room.definitionId()));
            helper.assertTrue(layout.rooms().size() == sequence.getValue().size(), "Every requested room must be placed for " + sequence.getKey() + "/" + seed);
        });
    }

    static final class Space implements BlockGetter {
        private final DungeonContent.Room room;
        private final cn.saodg.domain.layout.RoomShape shape;
        private final int width, depth, height, sx, sz;
        private final Long2ObjectOpenHashMap<BlockState> states = new Long2ObjectOpenHashMap<>();
        private final byte[] standing;
        private int reachable;

        Space(DungeonContent.Room room, cn.saodg.domain.layout.RoomShape shape, List<StructurePlacer.Write> writes, BlockPos base) {
            this.room = room; this.shape = shape; width = shape.width() * shape.stride() - 1; depth = shape.depth() * shape.stride() - 1; height = room.height();
            sx = width * 2 + 1; sz = depth * 2 + 1;
            standing = new byte[sx * sz * (height * 2 + 1)];
            for (var write : writes) {
                var local = write.position().subtract(base);
                if (!shape.cells().contains(new Cell(Math.floorDiv(local.getX(), shape.stride()), Math.floorDiv(local.getZ(), shape.stride())))
                        || local.getY() < 0 || local.getY() >= height) { throw new IllegalArgumentException("Production write exceeds its declared room: " + local); }
                long at = local.asLong();
                if (write.state().isAir()) { states.remove(at); } else { states.put(at, write.state()); }
            }
        }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos.asLong(), Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return height; }
        @Override public int getMinBuildHeight() { return 0; }

        private boolean clear(AABB box) {
            if (box.minX < 0 || box.minY < 0 || box.minZ < 0 || box.maxX > width || box.maxY > height || box.maxZ > depth) { return false; }
            for (int x = (int) Math.floor(box.minX); x < Math.ceil(box.maxX); x++) {
                for (int y = (int) Math.floor(box.minY); y < Math.ceil(box.maxY); y++) {
                    for (int z = (int) Math.floor(box.minZ); z < Math.ceil(box.maxZ); z++) {
                        var pos = new BlockPos(x, y, z); var state = getBlockState(pos);
                        if (!state.getFluidState().isEmpty()) { return false; }
                        for (var collision : state.getCollisionShape(this, pos).toAabbs()) {
                            if (collision.move(x, y, z).intersects(box)) { return false; }
                        }
                    }
                }
            }
            return true;
        }
        private boolean support(double x, double y, double z) {
            var slice = new AABB(x - .3, y - .001, z - .3, x + .3, y, z + .3);
            for (int bx = (int) Math.floor(slice.minX); bx < Math.ceil(slice.maxX); bx++) {
                for (int bz = (int) Math.floor(slice.minZ); bz < Math.ceil(slice.maxZ); bz++) {
                    var pos = new BlockPos(bx, (int) Math.floor(y - .001), bz); var state = getBlockState(pos);
                    if (!state.getFluidState().isEmpty() || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) { continue; }
                    for (var collision : state.getCollisionShape(this, pos).toAabbs()) {
                        var box = collision.move(pos.getX(), pos.getY(), pos.getZ());
                        if (Math.abs(box.maxY - y) < .00001 && box.intersects(slice)) { return true; }
                    }
                }
            }
            return false;
        }
        private int node(int x, int y, int z) { return (y * sz + z) * sx + x; }
        boolean stand(int x, int y, int z) {
            if (x < 1 || z < 1 || x >= sx - 1 || z >= sz - 1 || y < 2 || y > height * 2 - 4
                    || !shape.cells().contains(new Cell(x / (2 * shape.stride()), z / (2 * shape.stride())))) { return false; }
            int at = node(x, y, z);
            if (standing[at] == 0) {
                standing[at] = (byte) (clear(new AABB(x * .5 - .3, y * .5, z * .5 - .3, x * .5 + .3, y * .5 + 1.8, z * .5 + .3))
                        && support(x * .5, y * .5, z * .5) ? 1 : -1);
            }
            return standing[at] == 1;
        }
        private boolean move(int x, int y, int z, int nx, int ny, int nz) {
            double top = Math.max(y, ny) * .5;
            // Raise, sweep horizontally, then descend. Continuous support is sampled
            // at quarter-intervals along this half-block edge; no jumps/falls are used.
            if (!clear(new AABB(Math.min(x, nx) * .5 - .3, top, Math.min(z, nz) * .5 - .3,
                    Math.max(x, nx) * .5 + .3, top + 1.8, Math.max(z, nz) * .5 + .3))) { return false; }
            for (double fraction : new double[]{.25, .5, .75}) {
                double px = (x + (nx - x) * fraction) * .5, pz = (z + (nz - z) * fraction) * .5;
                if (!support(px, y * .5, pz) && !support(px, ny * .5, pz)) { return false; }
            }
            return true;
        }
        List<String> walk(BlockPos start, List<BlockPos> targets) {
            return walk(start, targets, List.of());
        }
        List<String> walk(BlockPos start, List<BlockPos> targets, List<BlockPos> interactions) {
            var errors = new ArrayList<String>();
            int x = start.getX() * 2 + 1, y = start.getY() * 2, z = start.getZ() * 2 + 1;
            if (!stand(x, y, z)) { return List.of("到达点碰撞、缺乏支撑或含液体: " + start); }
            var goals = new ArrayList<Set<Integer>>();
            for (var target : targets) {
                int tx = target.getX() * 2 + 1, ty = target.getY() * 2, tz = target.getZ() * 2 + 1;
                if (!stand(tx, ty, tz)) { errors.add("门口/刷怪点不安全: " + target); }
                else { goals.add(Set.of(node(tx, ty, tz))); }
            }
            for (var marker : interactions) {
                var choices = new HashSet<Integer>();
                for (int dx = -3; dx <= 3; dx++) { for (int dz = -3; dz <= 3; dz++) { for (int dy = -1; dy <= 1; dy++) {
                    int tx = (marker.getX() + dx) * 2 + 1, ty = (marker.getY() + dy) * 2, tz = (marker.getZ() + dz) * 2 + 1;
                    if (!stand(tx, ty, tz)) { continue; }
                    var eye = new net.minecraft.world.phys.Vec3(tx * .5, ty * .5 + 1.62, tz * .5);
                    var hit = clip(new net.minecraft.world.level.ClipContext(eye, net.minecraft.world.phys.Vec3.atCenterOf(marker),
                            net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, null));
                    if (eye.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(marker)) <= 20.25
                            && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && hit.getBlockPos().equals(marker)) { choices.add(node(tx, ty, tz)); }
                } } }
                if (choices.isEmpty()) { errors.add("机关没有安全可视交互站位: " + marker); }
                else { goals.add(choices); }
            }
            var desired = new java.util.BitSet(goals.size()); desired.set(0, goals.size());
            var goalNodes = new java.util.HashMap<Integer, List<Integer>>();
            for (int i = 0; i < goals.size(); i++) { for (int at : goals.get(i)) { goalNodes.computeIfAbsent(at, ignored -> new ArrayList<>()).add(i); } }
            var queue = new IntArrayFIFOQueue(); var seen = new java.util.BitSet(standing.length);
            int first = node(x, y, z); queue.enqueue(first); seen.set(first);
            while (!queue.isEmpty() && !desired.isEmpty()) {
                int current = queue.dequeueInt();
                for (int reached : goalNodes.getOrDefault(current, List.of())) { desired.clear(reached); }
                int cx = current % sx, cz = current / sx % sz, cy = current / sx / sz;
                for (int direction = 0; direction < 4; direction++) {
                    int nx = cx + (direction == 0 ? 1 : direction == 1 ? -1 : 0), nz = cz + (direction == 2 ? 1 : direction == 3 ? -1 : 0);
                    for (int dy : new int[]{0, 1, -1}) {
                        int ny = cy + dy;
                        if (!stand(nx, ny, nz)) { continue; }
                        int next = node(nx, ny, nz);
                        if (!seen.get(next) && move(cx, cy, cz, nx, ny, nz)) { seen.set(next); queue.enqueue(next); }
                    }
                }
            }
            reachable = seen.cardinality();
            for (int missing = desired.nextSetBit(0); missing >= 0; missing = desired.nextSetBit(missing + 1)) {
                errors.add("到达点无法步行到目标组: " + missing + " candidates=" + goals.get(missing).size());
            }
            return errors;
        }
        boolean enclosed(BlockPos arrival) {
            int w = width + 2, d = depth + 2, plane = w * d, volume = plane * (height + 2);
            var solid = new java.util.BitSet(volume); var seen = new java.util.BitSet(volume);
            for (var entry : states.long2ObjectEntrySet()) {
                var p = BlockPos.of(entry.getLongKey());
                solid.set(((p.getY() + 1) * d + p.getZ() + 1) * w + p.getX() + 1);
            }
            int target = ((arrival.getY() + 1) * d + arrival.getZ() + 1) * w + arrival.getX() + 1;
            var queue = new IntArrayFIFOQueue(); queue.enqueue(0); seen.set(0);
            while (!queue.isEmpty()) {
                int at = queue.dequeueInt(); if (at == target) { return false; }
                int x = at % w, z = at / w % d, y = at / plane;
                for (int direction = 0; direction < 6; direction++) {
                    int next = switch (direction) {
                        case 0 -> x > 0 ? at - 1 : -1; case 1 -> x + 1 < w ? at + 1 : -1;
                        case 2 -> z > 0 ? at - w : -1; case 3 -> z + 1 < d ? at + w : -1;
                        case 4 -> y > 0 ? at - plane : -1; default -> y + 1 < height + 2 ? at + plane : -1;
                    };
                    if (next >= 0 && !solid.get(next) && !seen.get(next)) { seen.set(next); queue.enqueue(next); }
                }
            }
            return true;
        }
    }
}
