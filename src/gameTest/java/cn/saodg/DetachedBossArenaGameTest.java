package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

@GameTestHolder("saodg_boss_arena")
@PrefixGameTestTemplate(false)
public final class DetachedBossArenaGameTest {
    @GameTest(template = "empty")
    public static void compactPlacement(GameTestHelper helper) throws Exception {
        var resources = helper.getLevel().getServer().getResourceManager();
        var parser = cn.saodg.infrastructure.content.ContentCatalog.class.getDeclaredMethod("parseRoom", String.class,
                com.google.gson.JsonObject.class, net.minecraft.server.packs.resources.ResourceManager.class, java.security.MessageDigest.class);
        parser.setAccessible(true);
        String id = "saodg:compact_test";
        try (var reader = resources.openAsReader(new net.minecraft.resources.ResourceLocation(id + ".json"))) {
            var source = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            var def = (cn.saodg.infrastructure.content.DungeonContent.Room) parser.invoke(
                    new cn.saodg.infrastructure.content.ContentCatalog(), id, source, resources, java.security.MessageDigest.getInstance("SHA-256"));
            var snapshot = new cn.saodg.infrastructure.content.DungeonContent.Snapshot("fixture", java.util.Map.of(id, def),
                    java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of());
            for (int turn : def.rotations()) {
                var room = new Layout.PlacedRoom(0, id, def.kind(), new cn.saodg.domain.layout.Cell(1, 1), turn,
                        def.shape().rotate(turn), def.ports().stream().map(p -> p.rotate(def.shape(), turn, 32)).toList());
                var plan = new Layout(0, "fixture", List.of(room), List.of());
                var base = StructurePlacer.origin(2, room);
                helper.assertTrue(base.equals(new BlockPos(2081, 64, 33)), "compact origin");
                var states = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
                StructurePlacer.prepare(helper.getLevel(), 2, plan, snapshot).forEach(w -> states.put(w.position(), w.state()));
                for (int i = 31; i <= 33; i++) {
                    var floor = base.offset(turn % 2 == 0 ? i : 16, 1, turn % 2 == 0 ? 16 : i);
                    helper.assertTrue(states.get(floor).is(Blocks.STONE_BRICKS) && states.get(floor.above()).isAir(), "walkable seam " + turn);
                }
                helper.assertTrue(states.keySet().stream().allMatch(p -> p.getX() >= 2048 && p.getX() < 3072), "slot isolation");
                for (var p : room.ports()) {
                    var at = cn.saodg.domain.layout.RoomGeometry.port(p).min();
                    helper.assertTrue(!states.get(base.offset(at.x(), at.y(), at.z())).isAir(), "sealed unused port");
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void detachedArenaHasNoWalkingEdgeAndHasStrictCleanupManifest(GameTestHelper helper) throws Exception {
        var runtime = InstanceService.require(helper.getLevel().getServer()); var snapshot = runtime.content();
        var dungeon = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), dungeon.sequences().get("trial"), snapshot.pool(dungeon));
        var boss = layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var portal = layout.links().stream().filter(Layout.Link::portal).findFirst().orElseThrow();
        helper.assertTrue(boss.origin().equals(Layout.BOSS_ARENA_ORIGIN) && layout.links().stream().filter(link -> link.a() == boss.index() || link.b() == boss.index()).count() == 1,
                "Boss must be additionally generated in its reserved arena, with one portal transition and no corridor");
        var record = new RunRecord(UUID.randomUUID(), 1, List.of(UUID.randomUUID()), layout, snapshot, dungeon, "trial");
        var run = new InstanceService.RuntimeRun(record, layout, snapshot); record.bossGateOpened = true;
        helper.assertTrue(!runtime.encounters().canMoveBetween(run, portal.a(), portal.b()), "Even an opened boss transition never grants walking or melee passage");
        var saved = record.save(); var loaded = RunRecord.load(saved);
        helper.assertTrue(loaded.regions.stream().filter(RunRecord.Region::bossArena).count() == boss.occupied().size() && saved.equals(loaded.save()), "All detached arena cells must survive an exact journal roundtrip");
        int arenaIndex = -1; var manifest = saved.getList("regions", Tag.TAG_COMPOUND);
        for (int i = 0; i < manifest.size(); i++) { if (manifest.getCompound(i).getBoolean("boss_arena")) { arenaIndex = i; } }
        helper.assertTrue(arenaIndex >= 0, "Actual cleanup manifest must contain the separate arena");
        for (int stride : new int[] {33, 48, 49}) { for (int oldX : new int[] {9, 10}) {
            var legacy = saved.copy(); var legacyManifest = legacy.getList("regions", Tag.TAG_COMPOUND);
            CompoundTag retained = null;
            for (int i = legacyManifest.size() - 1; i >= 0; i--) {
                if (legacyManifest.getCompound(i).getBoolean("boss_arena")) {
                    retained = legacyManifest.getCompound(i).copy(); legacyManifest.remove(i);
                }
            }
            retained.putInt("x", oldX); retained.putInt("z", 2); legacyManifest.add(retained);
            legacyManifest.forEach(value -> {
                var region = (CompoundTag) value;
                if (stride == 48) { region.remove("stride"); } else { region.putInt("stride", stride); }
                if (region.getBoolean("boss_arena")) { region.putInt("x", oldX); }
            });
            var restored = RunRecord.load(legacy);
            var oldArena = restored.regions.stream().filter(RunRecord.Region::bossArena).findFirst().orElseThrow();
            helper.assertTrue(oldArena.cell().x() == oldX && oldArena.stride() == stride,
                    "Saved 33/48/49-block manifests must retain the old arena origin for cleanup instead of moving it");
            var oldRun = new InstanceService.RuntimeRun(restored, null, null);
            int mid = boss.shape().cellSize() / 2;
            helper.assertTrue(runtime.inside(oldRun, new BlockPos(record.slot * 1024 + oldX * stride + mid, 66, 2 * stride + mid)),
                    "Recovery bounds must still recognize the real historical arena position");
        } }
        var absent = saved.copy(); absent.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).remove("boss_arena"); rejected(helper, absent);
        if (boss.occupied().size() > 1) {
            var partial = saved.copy(); partial.getList("regions", Tag.TAG_COMPOUND).remove(arenaIndex); rejected(helper, partial);
        }
        var outside = saved.copy(); outside.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).putInt("x", 11); rejected(helper, outside);
        var wrongType = saved.copy(); wrongType.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).putInt("boss_arena", 1); rejected(helper, wrongType);
        var wrongValue = saved.copy(); wrongValue.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).putByte("boss_arena", (byte) 2); rejected(helper, wrongValue);
        var writes = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        StructurePlacer.prepare(helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY), record.slot, layout, snapshot).forEach(write -> writes.put(write.position(), write.state()));
        var origin = StructurePlacer.origin(record.slot, boss);
        helper.assertTrue(snapshot.rooms().get(boss.definitionId()).portalOnly() && snapshot.rooms().get(boss.definitionId()).ports().isEmpty(), "Arena must preserve the authored no-door envelope");
        for (var port : boss.ports()) {
            var face = origin.offset(port.min().x(), port.min().y(), port.min().z());
            helper.assertTrue(writes.get(face) != null && !writes.get(face).isAir(), "Graph-only portal endpoint must not cut the actual arena shell");
        }
        helper.assertTrue(writes.keySet().stream().allMatch(at -> at.getX() - record.slot * 1024 >= 0
                        && at.getX() - record.slot * 1024 < 512 && at.getZ() >= 0 && at.getZ() < 512),
                "Every actual room/connector write must fit the documented 512-by-512 slot envelope");
        int mid = boss.shape().cellSize() / 2;
        var middle = origin.offset(mid, 2, mid);
        helper.assertTrue(runtime.inside(run, middle) && runtime.encounters().roomAt(run, middle).index() == boss.index()
                        && !runtime.inside(run, origin.offset(-boss.shape().stride(), 2, mid)), "Membership must use the real detached manifest and reject the empty gap");
        helper.succeed();
    }
    private static void rejected(GameTestHelper helper, CompoundTag tag) {
        var original = tag.copy(); boolean rejected = false;
        try { RunRecord.load(tag); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected && tag.equals(original), "Invalid arena ownership/bounds must be rejected without rewriting the source");
    }
}
