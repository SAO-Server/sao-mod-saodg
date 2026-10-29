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
        helper.assertTrue(loaded.regions.stream().filter(RunRecord.Region::bossArena).count() == 1 && saved.equals(loaded.save()), "Detached arena ownership and cleanup bounds must survive an exact journal roundtrip");
        int arenaIndex = -1; var manifest = saved.getList("regions", Tag.TAG_COMPOUND);
        for (int i = 0; i < manifest.size(); i++) { if (manifest.getCompound(i).getBoolean("boss_arena")) { arenaIndex = i; } }
        helper.assertTrue(arenaIndex >= 0, "Actual cleanup manifest must contain the separate arena");
        for (int stride : new int[] {48, 49}) {
            var legacy = saved.copy(); var legacyManifest = legacy.getList("regions", Tag.TAG_COMPOUND);
            legacyManifest.forEach(value -> {
                var region = (CompoundTag) value;
                if (stride == 48) { region.remove("stride"); } else { region.putInt("stride", stride); }
                if (region.getBoolean("boss_arena")) { region.putInt("x", 10); }
            });
            var restored = RunRecord.load(legacy);
            var oldArena = restored.regions.stream().filter(RunRecord.Region::bossArena).findFirst().orElseThrow();
            helper.assertTrue(oldArena.cell().x() == 10 && oldArena.stride() == stride,
                    "Historical 48/49-block manifests must retain the old arena origin for cleanup instead of moving it");
            var oldRun = new InstanceService.RuntimeRun(restored, null, null);
            helper.assertTrue(runtime.inside(oldRun, new BlockPos(record.slot * 1024 + 10 * stride + 24, 66, 2 * stride + 24)),
                    "Recovery bounds must still recognize the real historical arena position");
        }
        var absent = saved.copy(); absent.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).remove("boss_arena"); rejected(helper, absent);
        var outside = saved.copy(); outside.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).putInt("x", 11); rejected(helper, outside);
        var wrongType = saved.copy(); wrongType.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).putInt("boss_arena", 1); rejected(helper, wrongType);
        var wrongValue = saved.copy(); wrongValue.getList("regions", Tag.TAG_COMPOUND).getCompound(arenaIndex).putByte("boss_arena", (byte) 2); rejected(helper, wrongValue);
        var writes = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        StructurePlacer.prepare(helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY), record.slot, layout, snapshot).forEach(write -> writes.put(write.position(), write.state()));
        var origin = StructurePlacer.origin(record.slot, boss);
        for (var port : boss.ports()) {
            for (var at : BlockPos.betweenClosed(origin.offset(port.min().x(), port.min().y(), port.min().z()), origin.offset(port.max().x(), port.max().y(), port.max().z()))) {
                helper.assertTrue(writes.get(at).is(Blocks.STONE_BRICKS), "All independent arena exits must be physically sealed with stone bricks");
            }
        }
        helper.assertTrue(writes.keySet().stream().allMatch(at -> at.getX() - record.slot * 1024 >= 0
                        && at.getX() - record.slot * 1024 < 512 && at.getZ() >= 0 && at.getZ() < 512),
                "Every actual room/connector write must fit the documented 512-by-512 slot envelope");
        var middle = origin.offset(24, 2, 24);
        helper.assertTrue(runtime.inside(run, middle) && runtime.encounters().roomAt(run, middle).index() == boss.index()
                        && !runtime.inside(run, origin.offset(-48, 2, 24)), "Membership must use the real detached manifest and reject the empty gap");
        helper.succeed();
    }
    private static void rejected(GameTestHelper helper, CompoundTag tag) {
        var original = tag.copy(); boolean rejected = false;
        try { RunRecord.load(tag); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected && tag.equals(original), "Invalid arena ownership/bounds must be rejected without rewriting the source");
    }
}
