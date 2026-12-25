package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.*;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("saodg_spacing")
@PrefixGameTestTemplate(false)
public final class RoomSpacingGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void activeMultiCellRoomsKeepFullHeightSeamsAndNoInternalDoorFrames(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var snapshot = Saodg.CONTENT.snapshot(); int verified = 0, cornerChecks = 0; int[] cornerDirections = new int[4];
        var multiCell = snapshot.rooms().values().stream().filter(r -> r.shape().cells().size() > 1)
                .map(cn.saodg.infrastructure.content.DungeonContent.Room::id).sorted().toList();
        if (multiCell.isEmpty()) {
            try { DetachedBossArenaGameTest.compactPlacement(helper); }
            catch (Exception error) { throw new IllegalStateException(error); }
            return;
        }
        for (String id : multiCell) {
            var definition = snapshot.rooms().get(id); helper.assertTrue(definition != null, "Actual active square and L-shaped rooms required");
            for (int turn = 0; turn < 4; turn++) {
                int rotation = turn;
                var room = new Layout.PlacedRoom(0, id, definition.kind(), new Cell(0, 0), turn, definition.shape().rotate(turn),
                        definition.ports().stream().map(p -> p.rotate(definition.shape(), rotation, 48)).toList());
                var writes = StructurePlacer.prepare(level, 0, new Layout(0, "seam-test", List.of(room), List.of()), snapshot);
                var edge = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
                var caps = new java.util.HashSet<BlockPos>();
                for (var write : writes) {
                    int x = write.position().getX(), z = write.position().getZ();
                    helper.assertTrue(room.shape().cells().contains(new Cell(Math.floorDiv(x, 49), Math.floorDiv(z, 49))), "Seam must not spill into a missing L-room cell");
                    if (Math.floorMod(x, 49) >= 47 || Math.floorMod(z, 49) >= 47 || Math.floorMod(x, 49) == 0 && Math.floorMod(z, 49) == 0) { edge.put(write.position(), write.state()); }
                }
                for (int vx = 1; vx < room.shape().width(); vx++) {
                    for (int vz = 1; vz < room.shape().depth(); vz++) {
                        var cells = new Cell[]{new Cell(vx - 1, vz - 1), new Cell(vx, vz - 1), new Cell(vx - 1, vz), new Cell(vx, vz)};
                        int missing = -1, occupied = 0;
                        for (int i = 0; i < 4; i++) { if (room.shape().cells().contains(cells[i])) { occupied++; } else { missing = i; } }
                        if (occupied != 3) { continue; }
                        var owner = cells[3 - missing]; var one = cells[missing ^ 1]; var two = cells[missing ^ 2];
                        for (int y = definition.baseY(); y < definition.baseY() + definition.height(); y++) {
                            var first = edge.get(new BlockPos(one.x() * 49 + (one.x() < vx ? 47 : 0), y, one.z() * 49 + (one.z() < vz ? 47 : 0)));
                            var second = edge.get(new BlockPos(two.x() * 49 + (two.x() < vx ? 47 : 0), y, two.z() * 49 + (two.z() < vz ? 47 : 0)));
                            var cap = new BlockPos(owner.x() * 49 + (owner.x() < vx ? 48 : 0), y, owner.z() * 49 + (owner.z() < vz ? 48 : 0));
                            if (first != null && second != null
                                    && net.minecraft.world.level.block.Block.isShapeFullBlock(first.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                                    && net.minecraft.world.level.block.Block.isShapeFullBlock(second.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO))) {
                                caps.add(cap);
                                helper.assertTrue(edge.containsKey(cap) && !edge.get(cap).isAir(), "Every concave orientation must close its vertical slit within an owned cell"); cornerChecks++; cornerDirections[missing]++;
                            }
                        }
                    }
                }
                assertClosedAgainstExterior(helper, writes, StructurePlacer.world(0, room, definition, definition.arrival()));
                for (var cell : room.shape().cells()) {
                    for (var facing : List.of(Facing.EAST, Facing.SOUTH)) {
                        if (!room.shape().cells().contains(cell.add(facing.dx, facing.dz))) { continue; }
                        for (int y = definition.baseY(); y < definition.baseY() + definition.height(); y++) {
                            for (int tangent = 0; tangent < 48; tangent++) {
                                var gap = facing == Facing.EAST ? new BlockPos(cell.x() * 49 + 48, y, cell.z() * 49 + tangent)
                                        : new BlockPos(cell.x() * 49 + tangent, y, cell.z() * 49 + 48);
                                var authored = gap.offset(-facing.dx, 0, -facing.dz);
                                helper.assertTrue(edge.containsKey(gap) && (caps.contains(gap) ? !edge.get(gap).isAir() : edge.get(gap).equals(edge.get(authored))), "Entire seam, including roof and open interior, must extend the actual template edge");
                                verified++;
                            }
                        }
                    }
                    if (room.shape().cells().contains(cell.add(1, 0)) && room.shape().cells().contains(cell.add(0, 1)) && room.shape().cells().contains(cell.add(1, 1))) {
                        for (int y = definition.baseY(); y < definition.baseY() + definition.height(); y++) {
                            var gap = new BlockPos(cell.x() * 49 + 48, y, cell.z() * 49 + 48);
                            helper.assertTrue(edge.containsKey(gap) && edge.get(gap).equals(edge.get(gap.offset(-1, 0, -1))), "Cross junction cannot leave a roof pinhole or add a floating frame");
                        }
                    }
                }
            }
        }
        helper.assertTrue(java.util.Arrays.stream(cornerDirections).allMatch(count -> count > 0), "All four missing-cell directions must be asserted");
        helper.assertTrue(verified > 1000 && cornerChecks > 0, "Full-height seams and concave corners must actually be checked in four rotations"); helper.succeed();
    }
    /** Block-level leak test of the actual closed-port production write plan. */
    private static void assertClosedAgainstExterior(GameTestHelper helper, List<StructurePlacer.Write> writes, BlockPos arrival) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (var write : writes) {
            var p = write.position(); minX = Math.min(minX, p.getX()); minY = Math.min(minY, p.getY()); minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX()); maxY = Math.max(maxY, p.getY()); maxZ = Math.max(maxZ, p.getZ());
        }
        int width = maxX - minX + 3, depth = maxZ - minZ + 3, height = maxY - minY + 3, plane = width * depth;
        boolean[] solid = new boolean[plane * height], seen = new boolean[plane * height];
        for (var write : writes) {
            var p = write.position(); int at = ((p.getY() - minY + 1) * depth + p.getZ() - minZ + 1) * width + p.getX() - minX + 1;
            solid[at] = !write.state().isAir();
        }
        int target = ((arrival.getY() - minY + 1) * depth + arrival.getZ() - minZ + 1) * width + arrival.getX() - minX + 1;
        var queue = new it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue(); queue.enqueue(0); seen[0] = true;
        while (!queue.isEmpty()) {
            int at = queue.dequeueInt(); helper.assertTrue(at != target, "49-grid exterior air must not reach the room through an undeclared seam");
            int x = at % width, z = at / width % depth, y = at / plane;
            for (int direction = 0; direction < 6; direction++) {
                int next = switch (direction) {
                    case 0 -> x > 0 ? at - 1 : -1; case 1 -> x + 1 < width ? at + 1 : -1;
                    case 2 -> z > 0 ? at - width : -1; case 3 -> z + 1 < depth ? at + width : -1;
                    case 4 -> y > 0 ? at - plane : -1; default -> y + 1 < height ? at + plane : -1;
                };
                if (next >= 0 && !solid[next] && !seen[next]) { seen[next] = true; queue.enqueue(next); }
            }
        }
    }

    /** Called by the full combat driver after real production placement, before any gate is opened. */
    static void verifyGenerated(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun run) {
        var level = runtime.level(run);
        int stride = run.layout.stride(), size = stride - 1;
        helper.assertTrue(run.record.regions.stream().allMatch(region -> region.stride() == stride), "New instances reserve " + stride + "-block cells");
        for (int index = 0; index < run.layout.links().size(); index++) {
            var link = run.layout.links().get(index); if (link.portal()) { continue; }
            BlockPos shared = null;
            for (int endpoint : new int[] {link.a(), link.b()}) {
                var room = run.layout.rooms().get(endpoint);
                var wall = RoomGeometry.port(Layout.port(room, endpoint == link.a() ? link.portA() : link.portB()));
                var base = StructurePlacer.origin(run.record.slot, room);
                var face = base.offset((wall.min().x() + wall.max().x()) / 2, wall.min().y(), (wall.min().z() + wall.max().z()) / 2);
                var middle = face.offset(wall.facing().dx, 0, wall.facing().dz);
                helper.assertTrue(level.getBlockState(face).isAir(), "Both original room faces must be open, without a second gate");
                helper.assertTrue(shared == null || shared.equals(middle), "Opposing ports must share exactly one central connector plane");
                shared = middle;
                helper.assertTrue(level.getBlockState(middle.below()).is(Blocks.STONE_BRICKS), "Central connector needs a solid floor");
                boolean locked = runtime.encounters().isLinkLocked(run, link);
                helper.assertTrue(locked ? level.getBlockState(middle).is(Blocks.COAL_BLOCK) : level.getBlockState(middle).isAir(),
                        "Only the central gap may contain the actual main-route coal gate");
            }
        }
        int internal = 0;
        for (var room : run.layout.rooms()) {
            var base = StructurePlacer.origin(run.record.slot, room);
            for (var cell : room.shape().cells()) {
                for (var facing : List.of(Facing.EAST, Facing.SOUTH)) {
                    if (!room.shape().cells().contains(cell.add(facing.dx, facing.dz))) { continue; }
                    var middle = facing.dx != 0 ? base.offset(cell.x() * stride + size, 2, cell.z() * stride + size / 2)
                            : base.offset(cell.x() * stride + size / 2, 2, cell.z() * stride + size);
                    var authored = middle.offset(-facing.dx, 0, -facing.dz);
                    helper.assertTrue(level.getBlockState(middle).equals(level.getBlockState(authored))
                                    && level.getBlockState(middle.below()).equals(level.getBlockState(authored.below())),
                            "Internal seams must continue authored geometry without adding a gate or generic floor");
                    internal++;
                }
            }
        }
        if (run.layout.rooms().stream().anyMatch(r -> r.shape().cells().size() > 1)) {
            helper.assertTrue(internal > 0, "The actual fixture must include a multi-cell room");
        }
    }

    // Keep chunk loading and sliced cleanup independent from the shared default batch's generation jobs.
    @GameTest(template = "empty", batch = "spacing_cleanup", timeoutTicks = 4000)
    public static void oldAndNewCleanupUseTheirSavedExtent(GameTestHelper helper) throws Exception {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var cell = new Cell(5, 5);
        var oldRegion = new RunRecord.Region(0, cell, 8);
        var newRegion = new RunRecord.Region(0, cell, 8, false, 49);
        var oldBase = new BlockPos(16 * 1024 + 5 * 48, 64, 5 * 48);
        var newBase = new BlockPos(17 * 1024 + 5 * 49, 64, 5 * 49);
        var oldEdge = oldBase.offset(47, 1, 23); var oldOutside = oldEdge.east();
        var newEdge = newBase.offset(48, 1, 23); var newOutside = newEdge.east();
        for (var at : List.of(oldEdge, oldOutside, newEdge, newOutside)) {
            helper.assertTrue(level.getBlockState(at).isAir(), "Cleanup fixture requires a fresh isolated location");
            level.setBlock(at, Blocks.STONE_BRICKS.defaultBlockState(), 2);
        }
        var oldJob = new CleanupJob(level, UUID.randomUUID(), 16, List.of(oldRegion), entity -> false);
        var newJob = new CleanupJob(level, UUID.randomUUID(), 17, List.of(newRegion), entity -> false);
        boolean[] done = {false, false};
        helper.onEachTick(() -> {
            if (!done[0]) { done[0] = oldJob.tick(2048); }
            if (!done[1]) { done[1] = newJob.tick(2048); }
            if (!done[0] || !done[1]) { return; }
            oldJob.close(); newJob.close();
            helper.assertTrue(level.getBlockState(oldEdge).isAir() && level.getBlockState(newEdge).isAir(), "New gap blocks and legacy edge blocks must both clean");
            helper.assertTrue(level.getBlockState(oldOutside).is(Blocks.STONE_BRICKS) && level.getBlockState(newOutside).is(Blocks.STONE_BRICKS), "Cleanup must preserve blocks outside the saved extent");
            helper.assertTrue(oldJob.ticketCount() == 0 && newJob.ticketCount() == 0, "Both cleanup versions must release their tickets");
            level.setBlock(oldOutside, Blocks.AIR.defaultBlockState(), 2); level.setBlock(newOutside, Blocks.AIR.defaultBlockState(), 2);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void manifestsRetainStrideAndRejectCorruption(GameTestHelper helper) throws Exception {
        var snapshot = Saodg.CONTENT.snapshot(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(0, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "trial");
        var tag = record.save();
        int expectedStride = layout.stride();
        helper.assertTrue(RunRecord.load(tag).regions.stream().allMatch(region -> region.stride() == expectedStride), "New manifests must round-trip their physical stride");
        var legacy = tag.copy(); legacy.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).forEach(value -> ((CompoundTag) value).remove("stride"));
        helper.assertTrue(RunRecord.load(legacy).regions.stream().allMatch(region -> region.stride() == 48), "Missing stride means the legacy 48-block extent");
        for (int invalid : new int[] {0, 47, 50}) {
            var corrupt = tag.copy(); corrupt.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putInt("stride", invalid);
            boolean rejected = false;
            try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Unknown stride cannot select a guessed cleanup region");
        }
        var missing = tag.copy(); missing.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("stride");
        var mixed = tag.copy(); mixed.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putInt("stride", 48);
        var wrongType = tag.copy(); wrongType.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putString("stride", "49");
        for (var corrupt : List.of(missing, mixed, wrongType)) {
            boolean rejected = false;
            try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Partly missing, mixed or mistyped stride cannot silently select another cleanup extent");
        }
        helper.succeed();
    }
}
