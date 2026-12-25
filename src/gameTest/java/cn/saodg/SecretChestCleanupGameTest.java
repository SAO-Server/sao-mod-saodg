package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("saodg_finalized")
@PrefixGameTestTemplate(false)
public final class SecretChestCleanupGameTest {
    @GameTest(template = "empty", batch = "secret_chest_cleanup", timeoutTicks = 800)
    public static void onlyOwnedSecretLootRetiresAndForeignAssetsStillStopCleanup(GameTestHelper helper) throws Exception {
        var service = InstanceService.require(helper.getLevel().getServer()); var baseSnapshot = service.content();
        var dungeon = baseSnapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(31, baseSnapshot.hash(), dungeon.sequences().get("trial"), baseSnapshot.pool(dungeon));
        var placedOpt = layout.rooms().stream().filter(room -> !baseSnapshot.rooms().get(room.definitionId()).secrets().isEmpty()).findFirst();
        var placed = placedOpt.orElseGet(() -> layout.rooms().stream().filter(room -> room.kind() == cn.saodg.domain.layout.Layout.Kind.COMBAT).findFirst().orElseThrow());
        var baseDefinition = baseSnapshot.rooms().get(placed.definitionId());
        final cn.saodg.infrastructure.content.DungeonContent.Snapshot snapshot;
        cn.saodg.infrastructure.content.DungeonContent.Room definition;
        if (placedOpt.isPresent()) {
            definition = baseDefinition;
            snapshot = baseSnapshot;
        } else {
            var anchor = baseDefinition.arrival();
            var clue = anchor.add(new cn.saodg.domain.layout.Point(1, 0, 0));
            var scene = new cn.saodg.infrastructure.content.DungeonContent.SecretScene(0, cn.saodg.domain.exploration.SecretProgress.Kind.CACHE, clue, "cache_clue");
            definition = new cn.saodg.infrastructure.content.DungeonContent.Room(
                    baseDefinition.id(), baseDefinition.kind(), baseDefinition.shape(), baseDefinition.height(),
                    baseDefinition.ports(), baseDefinition.rotations(), baseDefinition.parts(),
                    baseDefinition.spawns(), baseDefinition.arrival(), List.of(anchor),
                    baseDefinition.controls(), baseDefinition.bossSeals(), baseDefinition.puzzle(),
                    baseDefinition.encounter(), baseDefinition.boss(), baseDefinition.json(),
                    baseDefinition.enemies(), baseDefinition.health(), baseDefinition.attack(),
                    baseDefinition.puzzleScene(), List.of(scene), baseDefinition.doorY());
            var rooms = new java.util.HashMap<>(baseSnapshot.rooms()); rooms.put(definition.id(), definition);
            snapshot = new cn.saodg.infrastructure.content.DungeonContent.Snapshot(baseSnapshot.hash(), rooms, baseSnapshot.dungeons(), baseSnapshot.rewards(), baseSnapshot.encounters(), baseSnapshot.bosses());
        }
        final int slot = 2; final int stride = definition.shape().stride();
        helper.assertTrue(service.slots().get(slot).state() == cn.saodg.domain.instance.SlotAllocator.State.FREE, "The isolated fixture requires a free slot");
        var record = new RunRecord(UUID.randomUUID(), slot, List.of(UUID.randomUUID()), layout, snapshot, dungeon, "trial");
        record.discovered.clear(); record.discovered.add(placed.index());
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var at = StructurePlacer.world(slot, placed, definition, definition.secrets().get(0));
        helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockEntity(at) == null, "The isolated fixture must not overwrite existing content");
        level.setBlock(at, Blocks.LODESTONE.defaultBlockState(), 2);
        var region = new RunRecord.Region(placed.index(), new Cell(Math.floorDiv(at.getX() - slot * 1024, stride), Math.floorDiv(at.getZ(), stride)), definition.height(), false, stride, definition.baseY());
        int[] stage = {0}; CleanupJob[] cleanup = {null};
        helper.onEachTick(() -> {
            if (stage[0] == 0) {
                if (helper.getLevel().getServer().getTickCount() % 20 != 0) { return; }
                service.encounters().secrets().tick(run);
                helper.assertTrue(level.getBlockEntity(at) instanceof ChestBlockEntity, "Real secret marker creates a chest");
                var chest = (ChestBlockEntity) level.getBlockEntity(at);
                var saved = chest.saveWithFullMetadata(); chest.load(saved);
                chest.setItem(0, new ItemStack(Items.BOOK));
                helper.assertTrue(!service.encounters().secrets().ownsLootChest(run, chest) && chest.getItem(0).is(Items.BOOK), "Owned containers holding foreign items must be preserved");
                chest.removeItemNoUpdate(0);
                helper.assertTrue(service.encounters().secrets().ownsLootChest(run, chest), "Persisted owner identifies only this run's empty chest");
                var generated = new ItemStack(Items.BREAD, 3); cn.saodg.platform.forge.SecretLootPolicy.markGenerated(generated, record.id); chest.setItem(0, generated);
                helper.assertTrue(service.encounters().secrets().ownsLootChest(run, chest), "Known unclaimed run loot is eligible for cleanup");
                var otherRecord = new RunRecord(UUID.randomUUID(), slot, record.members, layout, snapshot, dungeon, "trial");
                helper.assertTrue(!service.encounters().secrets().ownsLootChest(new InstanceService.RuntimeRun(otherRecord, layout, snapshot), chest),
                        "An empty chest from another run in the same physical slot must remain foreign");
                cleanup[0] = new CleanupJob(level, record.id, slot, List.of(region), entity -> true,
                        blockEntity -> service.encounters().secrets().ownsLootChest(run, blockEntity)); stage[0] = 1;
            }
            if (stage[0] == 1) {
                if (!cleanup[0].tick(8192)) { return; }
                cleanup[0].close();
                helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockEntity(at) == null, "Owned chest and loot are removed only after full preflight");
                helper.assertTrue(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(2)).isEmpty(),
                        "Removing owned unclaimed loot must not drop foreign entities into the next instance");
                level.setBlock(at, Blocks.CHEST.defaultBlockState(), 2);
                helper.assertTrue(!service.encounters().secrets().ownsLootChest(run, level.getBlockEntity(at)), "An unowned chest at a secret position is never adopted");
                cleanup[0] = new CleanupJob(level, record.id, slot, List.of(region), entity -> true); stage[0] = 2;
            }
            try {
                helper.assertTrue(!cleanup[0].tick(8192), "Foreign chest must prevent successful cleanup");
            } catch (StructurePlacer.ForeignContentException expected) {
                helper.assertTrue(level.getBlockEntity(at) instanceof ChestBlockEntity, "Rejected cleanup leaves foreign content intact");
                cleanup[0].close(); service.encounters().secrets().closed(record.id); level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
                helper.succeed();
            }
        });
    }
}
