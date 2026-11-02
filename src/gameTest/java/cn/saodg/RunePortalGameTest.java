package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.InvocationTargetException;
import java.util.*;

/** Actual world placement, portal transitions and four-cell cleanup in a private test world. */
@GameTestHolder("saodg_rune_portal")
@PrefixGameTestTemplate(false)
public final class RunePortalGameTest {
    // This fixture owns slot 3 across ticks, as does ExitPortalGameTest; run it in its own batch.
    @GameTest(template = "empty", batch = "rune_portal_geometry", timeoutTicks = 12000)
    public static void authoredApertureRotatesActivatesAndCleansAllArenaCells(GameTestHelper helper) throws Exception {
        var runtime = InstanceService.require(helper.getLevel().getServer()); var snapshot = runtime.content();
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var dungeon = snapshot.dungeons().get("saodg:ruins_01"); var blood = snapshot.rooms().get("saodg:fixed/rune_blood_hall");
        var bosses = snapshot.rooms().values().stream().filter(room -> room.kind() == Layout.Kind.BOSS).sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).toList();
        helper.assertTrue(bosses.size() == 3 && blood != null && blood.ports().size() == 1 && blood.portalScene().cells().size() > 100, "Final rune room and all three completed arenas must actually load");
        var update = runtime.encounters().getClass().getDeclaredMethod("updateDoors", InstanceService.RuntimeRun.class); update.setAccessible(true);
        var complete = runtime.encounters().getClass().getDeclaredMethod("completeRoom", InstanceService.RuntimeRun.class, int.class); complete.setAccessible(true);
        int[] index = {0}; StructurePlacer[] placer = {null}; CleanupJob[] cleanup = {null}; InstanceService.RuntimeRun[] fixture = {null};
        var floorSamples = new ArrayList<BlockPos>();
        helper.onEachTick(() -> {
            try {
                if (index[0] == 4) { helper.succeed(); return; }
                int rotation = index[0];
                if (placer[0] == null) {
                    var boss = bosses.get(rotation % bosses.size());
                    var room = new Layout.PlacedRoom(0, blood.id(), Layout.Kind.OUTPOST, new Cell(0, 0), rotation, blood.shape().rotate(rotation),
                            blood.template().ports().stream().map(port -> port.rotate(blood.shape(), rotation, 48)).toList());
                    var arena = new Layout.PlacedRoom(1, boss.id(), Layout.Kind.BOSS, Layout.BOSS_ARENA_ORIGIN, 0, boss.shape(), boss.template().ports());
                    var layout = new Layout(0, snapshot.hash(), List.of(room, arena), List.of(new Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
                    var record = new RunRecord(UUID.randomUUID(), 3, List.of(UUID.randomUUID()), layout, snapshot, dungeon, "trial");
                    fixture[0] = new InstanceService.RuntimeRun(record, layout, snapshot);
                    var writes = StructurePlacer.prepare(level, record.slot, layout, snapshot);
                    placer[0] = new StructurePlacer(level, record.id, writes);
                    floorSamples.clear();
                    record.regions.stream().filter(RunRecord.Region::bossArena).forEach(region -> floorSamples.add(new BlockPos(record.slot * 1024 + region.cell().x() * 49 + 4, region.baseY(), region.cell().z() * 49 + 4)));
                    helper.assertTrue(floorSamples.size() == 4, "Every quadrant must own a persisted cleanup region"); return;
                }
                var run = fixture[0]; var placed = run.layout.rooms().get(0);
                if (cleanup[0] == null) {
                    if (!placer[0].tick(8192)) { return; }
                    var beforePortal = cn.saodg.platform.forge.RoomSpawnPlacement.beforePortal(run.record.slot, placed, blood);
                    for (int x : new int[] {6, 24, 42}) {
                        for (int z : new int[] {14, 37, 38, 39, 42}) {
                            var at = StructurePlacer.world(run.record.slot, placed, blood, new cn.saodg.domain.layout.Point(x, 4, z));
                            helper.assertTrue(beforePortal.test(at) == (z < 38), "Portal plane and entire rear half are excluded, including beside the frame, at rotation " + rotation);
                        }
                    }
                    var survey = cn.saodg.platform.forge.RoomSpawnPlacement.survey(level, run.record.slot, placed, blood);
                    helper.assertTrue(!survey.isEmpty() && survey.stream().allMatch(spot -> beforePortal.test(spot.position())),
                            "Grid and authored-anchor surveys retain only entrance-side spawn positions in all rotations");
                    for (var at : floorSamples) { helper.assertTrue(!level.getBlockState(at).isAir(), "All four arena quadrants must actually be placed"); }
                    var mask = runtime.encounters().bossPortalCells(run);
                    var entry = blood.ports().get(0).rotate(blood.shape(), rotation, 48);
                    cn.saodg.domain.layout.PortalAlignment.validate(entry, blood.portalScene().facing().rotate(rotation),
                            blood.portalScene().cells().stream().map(point -> blood.shape().rotatePoint(point, rotation, 48)).toList());
                    var frame = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
                    for (int x = 16; x <= 31; x++) { for (int y = 4; y <= 28; y++) {
                        var at = StructurePlacer.world(run.record.slot, placed, blood, new cn.saodg.domain.layout.Point(x, y, 38));
                        if (!mask.contains(at)) { frame.put(at, level.getBlockState(at)); }
                    } }
                    run.record.phase = RunPhase.EXPLORING; update.invoke(runtime.encounters(), run);
                    for (var at : mask) { helper.assertTrue(level.getBlockState(at).isAir() && !runtime.encounters().isBossPortal(run, at), "Portal is absent before blood completion"); }
                    complete.invoke(runtime.encounters(), run, 0);
                    helper.assertTrue(run.record.phase == RunPhase.BOSS_READY && run.record.keys == 1 && run.record.pendingKeys.isEmpty(),
                            "Confirmed room completion opens the portal immediately without spawning or collecting a boss key");
                    var saved = run.record.save(); var loaded = RunRecord.load(saved);
                    helper.assertTrue(loaded.phase == RunPhase.BOSS_READY && loaded.keys == 1 && loaded.pendingKeys.isEmpty(),
                            "The immediately granted boss entry survives the journal codec");
                    long revision = run.record.revision; complete.invoke(runtime.encounters(), run, 0);
                    helper.assertTrue(run.record.keys == 1 && run.record.revision == revision, "Repeated completion never grants a second boss entry");
                    for (var at : mask) {
                        helper.assertTrue(level.getBlockState(at).is(SaodgRegistries.BLOOD_PORTAL.get()) && runtime.encounters().isBossPortal(run, at), "Entire authored pointed mask must activate at its transformed location");
                        helper.assertTrue(level.getBlockState(at).getValue(cn.saodg.platform.forge.block.BloodPortalBlock.AXIS)
                                == (rotation % 2 == 0 ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z), "Portal axis rotates with its frame");
                    }
                    update.invoke(runtime.encounters(), run);
                    helper.assertTrue(run.record.keys == 1, "Rendering/updating an aperture must not consume a key");
                    var forged = StructurePlacer.world(run.record.slot, placed, blood, blood.arrival());
                    level.setBlock(forged, SaodgRegistries.BLOOD_PORTAL.get().defaultBlockState(), 2);
                    helper.assertTrue(!runtime.encounters().isBossPortal(run, forged), "An identical block outside the authored mask is not an entrance");
                    level.setBlock(forged, Blocks.AIR.defaultBlockState(), 2);
                    var foreign = mask.get(0); level.setBlock(foreign, Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
                    boolean rejected = false;
                    try { update.invoke(runtime.encounters(), run); } catch (InvocationTargetException expected) { rejected = expected.getCause() instanceof java.io.IOException; }
                    helper.assertTrue(rejected && level.getBlockState(foreign).is(Blocks.DIAMOND_BLOCK), "Portal update refuses and preserves foreign content");
                    level.setBlock(foreign, Blocks.AIR.defaultBlockState(), 2);
                    run.record.phase = RunPhase.BOSS_ACTIVE; update.invoke(runtime.encounters(), run);
                    for (var at : mask) { helper.assertTrue(level.getBlockState(at).isAir() && !runtime.encounters().isBossPortal(run, at), "After entry the mask deactivates"); }
                    frame.forEach((at, state) -> helper.assertTrue(level.getBlockState(at).equals(state), "Generation and teardown preserve every frame block"));
                    cleanup[0] = new CleanupJob(level, run.record, entity -> false); return;
                }
                if (!cleanup[0].tick(8192)) { return; }
                for (var at : floorSamples) { helper.assertTrue(level.getBlockState(at).isAir(), "Cleanup erases every quadrant, including the three cells outside the old single-cell footprint"); }
                cleanup[0].close(); placer[0].close();
                helper.assertTrue(placer[0].ticketCount() == 0 && cleanup[0].ticketCount() == 0, "All fixture tickets are released");
                index[0]++; placer[0] = null; cleanup[0] = null;
            } catch (Exception | AssertionError error) {
                if (placer[0] != null) { placer[0].close(); } if (cleanup[0] != null) { cleanup[0].close(); }
                throw new IllegalStateException("Rune portal rotation " + index[0] * 90 + ": " + error, error);
            }
        });
    }
}
