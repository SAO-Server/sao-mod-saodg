package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.EncounterProgress;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder("saodg_miniboss")
@PrefixGameTestTemplate(false)
public final class MinibossSpawnGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void realSpawnSeparatesStarredMinibossFromFinalBossAndPersistsBoth(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var world = server.getLevel(InstanceServiceDimension.KEY); var content = runtime.content();
        var dungeon = content.dungeons().get("saodg:ruins_01"); Layout layout = null;
        for (long seed = 0; seed < 100 && layout == null; seed++) {
            var generated = new LayoutGenerator().generate(seed, content.hash(), dungeon.sequences().get("trial"), content.pool(dungeon));
            if (generated.rooms().stream().anyMatch(room -> content.rooms().get(room.definitionId()).encounter().equals("saodg:ruins/combat_guarded"))) { layout = generated; }
        }
        helper.assertTrue(layout != null, "Find a bounded actual generated room with a miniboss");
        var chosen = layout;
        var combat = chosen.rooms().stream().filter(room -> content.rooms().get(room.definitionId()).encounter().equals("saodg:ruins/combat_guarded")).findFirst().orElseThrow();
        var boss = chosen.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var chunks = new LinkedHashMap<Long, Boolean>(); var floors = new LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (var room : List.of(combat, boss)) {
            var definition = content.rooms().get(room.definitionId());
            for (var spawn : definition.spawns()) {
                var at = StructurePlacer.world(0, room, definition, spawn);
                for (int dx = -1; dx <= 1; dx++) { for (int dz = -1; dz <= 1; dz++) {
                    var floor = at.offset(dx, -1, dz); long chunk = net.minecraft.world.level.ChunkPos.asLong(floor.getX() >> 4, floor.getZ() >> 4);
                    chunks.putIfAbsent(chunk, world.getForcedChunks().contains(chunk)); world.setChunkForced(floor.getX() >> 4, floor.getZ() >> 4, true); world.getChunk(floor);
                    floors.put(floor, world.getBlockState(floor)); world.setBlock(floor, Blocks.STONE_BRICKS.defaultBlockState(), 3);
                } }
            }
        }
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(chunks.keySet().stream().allMatch(world::areEntitiesLoaded), "Waiting for real spawn chunks"))
                .thenExecute(() -> {
                    try { verify(helper, runtime, chosen, combat.index(), boss.index()); }
                    catch (Exception error) {
                        cn.saodg.bootstrap.Saodg.LOGGER.error("Miniboss spawning fixture failed", error);
                        throw new net.minecraft.gametest.framework.GameTestAssertException("Miniboss spawning: " + error);
                    }
                    finally {
                        floors.forEach((at, state) -> world.setBlock(at, state, 3));
                        chunks.forEach((chunk, old) -> { var pos = new net.minecraft.world.level.ChunkPos(chunk); world.setChunkForced(pos.x, pos.z, old); });
                    }
                }).thenSucceed();
    }

    private static void verify(GameTestHelper helper, InstanceService runtime, Layout layout, int room, int bossRoom) throws Exception {
        var world = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY); var content = runtime.content();
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID(), UUID.randomUUID()), layout, content, content.dungeons().get("saodg:ruins_01"), "trial");
        record.vanillaEnemies = true; record.phase = RunPhase.EXPLORING;
        var run = new InstanceService.RuntimeRun(record, layout, content);
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true);
        @SuppressWarnings("unchecked") var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(runtime);
        var spawn = runtime.encounters().getClass().getDeclaredMethod("spawnWave", InstanceService.RuntimeRun.class, int.class, EncounterProgress.class, boolean.class); spawn.setAccessible(true);
        try {
            runs.put(record.id, run); var progress = new EncounterProgress(UUID.randomUUID(), 1);
            spawn.invoke(runtime.encounters(), run, room, progress, false);
            var mini = record.managed.values().stream().filter(RunRecord.ManagedEntity::miniboss).findFirst().orElseThrow();
            var body = (LivingEntity) world.getEntity(mini.id());
            helper.assertTrue(mini.required() && !mini.boss() && cn.saodg.platform.forge.RoomEnemyTypes.matchesVanilla(body), "Miniboss must be a required approved vanilla star, not the final boss");
            helper.assertTrue("miniboss".equals(body.getPersistentData().getCompound("saodg").getString("role")), "Miniboss persistent role tag must stay miniboss");
            var original = (LivingEntity) body.getType().create(world);
            helper.assertTrue(sameCombatStats(body, original) && body.getName().getString().contains("★"),
                    "Two-member starred miniboss must keep its native attributes without role/party multipliers");
            for (var entry : record.managed.values()) {
                var actual = (LivingEntity) world.getEntity(entry.id()); var nativeBody = (LivingEntity) actual.getType().create(world);
                if (!(actual instanceof cn.saodg.platform.forge.entity.DungeonEnemy)) {
                    helper.assertTrue(sameCombatStats(actual, nativeBody),
                            "Real wave spawn must preserve native/support attributes: " + entry.entityType());
                }
            }
            for (UUID id : progress.required()) { if (!id.equals(mini.id())) { progress.confirmDeath(progress.id(), id, false, true); } }
            helper.assertTrue(progress.state() == EncounterProgress.State.ACTIVE, "Other stars cannot finish the room while miniboss lives");
            helper.assertTrue(!progress.confirmDeath(progress.id(), mini.id(), true, true) && progress.confirmDeath(progress.id(), mini.id(), false, true)
                    && !progress.confirmDeath(progress.id(), mini.id(), false, true), "Miniboss follows the same cancelled-death and duplicate rules");
            spawn.invoke(runtime.encounters(), run, bossRoom, new EncounterProgress(UUID.randomUUID(), 1), true);
            var finalBoss = record.managed.values().stream().filter(RunRecord.ManagedEntity::boss).findFirst().orElseThrow();
            helper.assertTrue(!finalBoss.miniboss() && finalBoss.room() != mini.room() && world.getEntity(finalBoss.id()) != body, "Final boss has a separate actual body and room");
            helper.assertTrue("boss".equals(world.getEntity(finalBoss.id()).getPersistentData().getCompound("saodg").getString("role")), "Final boss persistent role tag must be boss");
            helper.assertTrue(((LivingEntity) world.getEntity(finalBoss.id())).getMaxHealth()
                    == content.bosses().get(content.rooms().get(layout.rooms().get(bossRoom).definitionId()).boss()).health(),
                    "Standalone authored boss keeps its own configured health without a party multiplier");
            var saved = record.save(); var loaded = RunRecord.load(saved);
            var archer = record.managed.values().stream().filter(entry -> entry.entityType().equals("saodg:ruins_archer")).findFirst().orElseThrow();
            var archerBody = (LivingEntity) world.getEntity(archer.id());
            helper.assertTrue(!loaded.managed.get(archer.id()).equipmentHash().isEmpty()
                    && cn.saodg.platform.forge.RoomEnemyTypes.disposableSupportEquipment(archerBody, archer), "Authored bow fingerprint must survive codec and permit cleanup");
            archerBody.getMainHandItem().getOrCreateTag().putBoolean("foreign_asset", true);
            helper.assertTrue(!cn.saodg.platform.forge.RoomEnemyTypes.disposableSupportEquipment(archerBody, archer), "Externally changed equipment must retain asset protection");
            helper.assertTrue(loaded.managed.get(mini.id()).miniboss() && !loaded.managed.get(finalBoss.id()).miniboss(), "Both identities must round trip independently");
            var legacy = saved.copy(); for (var entry : legacy.getList("managed_entities", net.minecraft.nbt.Tag.TAG_COMPOUND)) { ((net.minecraft.nbt.CompoundTag) entry).remove("miniboss"); }
            helper.assertTrue(RunRecord.load(legacy).managed.values().stream().noneMatch(RunRecord.ManagedEntity::miniboss), "Old journals do not invent miniboss identity");
        } finally {
            runtime.encounters().enemyCombat().close(record.id);
            var index = InstanceService.class.getDeclaredField("entityRuns"); index.setAccessible(true);
            for (var entity : record.managed.values()) { var body = world.getEntity(entity.id()); if (body != null) { body.discard(); } ((Map<?, ?>) index.get(runtime)).remove(entity.id()); }
            runs.remove(record.id); runtime.checkpoint();
        }
    }

    /** AttributeMap.save serializes lazily instantiated slots, not a canonical snapshot of defaults. */
    private static boolean sameCombatStats(LivingEntity actual, LivingEntity original) {
        for (var attribute : List.of(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,
                net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                net.minecraft.world.entity.ai.attributes.Attributes.ARMOR,
                net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS,
                net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,
                net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE,
                net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)) {
            if (Math.abs(actual.getAttributeValue(attribute) - original.getAttributeValue(attribute)) > .000001) { return false; }
        }
        return true;
    }
}
