package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_conversion")
@PrefixGameTestTemplate(false)
public final class ManagedConversionGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void nativeConversionPreservesManagedWaveIdentityWithoutChangingOrdinaryZombies(GameTestHelper helper) throws Exception {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        boolean dungeonForced = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(32, 32));
        boolean ordinaryForced = helper.getLevel().getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(32, 32));
        level.setChunkForced(32, 32, true); helper.getLevel().setChunkForced(32, 32, true);
        level.getChunk(32, 32); helper.getLevel().getChunk(32, 32);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(32, 32))
                        && helper.getLevel().areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(32, 32)), "Waiting for fixture entity chunk IO"))
                .thenExecute(() -> {
                    try { conversionCheck(helper); }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Conversion probe: " + error); }
                    finally { level.setChunkForced(32, 32, dungeonForced); helper.getLevel().setChunkForced(32, 32, ordinaryForced); }
                }).thenSucceed();
    }

    private static void conversionCheck(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var level = server.getLevel(InstanceServiceDimension.KEY); var snapshot = runtime.content();
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true;
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        Map<UUID, InstanceService.RuntimeRun> runs = map(runtime, "runs");
        var actors = new ArrayList<Zombie>(); var created = new ArrayList<net.minecraft.world.entity.Entity>();
        UUID encounter = UUID.randomUUID();
        try {
            runs.put(record.id, run);
            for (int i = 0; i < 4; i++) {
                var actorLevel = i == 3 ? helper.getLevel() : level;
                var zombie = EntityType.ZOMBIE.create(actorLevel); actors.add(zombie);
                zombie.moveTo(512 + i * 3, 70, 512, 0, 0); zombie.setNoGravity(true);
                // Seed only the last native conversion tick; Zombie.tick performs the real replacement attempt.
                var saved = new CompoundTag(); zombie.addAdditionalSaveData(saved); saved.putInt("DrownedConversionTime", 0); zombie.readAdditionalSaveData(saved);
                if (i < 2) { runtime.registerEnemy(run, new RunRecord.ManagedEntity(zombie.getUUID(), encounter, 1, "minecraft:zombie", false, i == 0)); }
                else {
                    var forged = new CompoundTag(); forged.putUUID("run_id", record.id); forged.putBoolean("starred", true); zombie.getPersistentData().put("saodg", forged);
                }
                helper.assertTrue(actorLevel.addFreshEntity(zombie) && zombie.isUnderWaterConverting(), "Fixture must install a real native conversion countdown");
                helper.assertTrue(actorLevel.getEntity(zombie.getUUID()) == zombie, "Fixture actors must be visible through the authoritative live entity index");
            }
            var bounds = actors.get(0).getBoundingBox().inflate(12);
            // Unregistered actors carry forged instance NBT, in both the dungeon and the ordinary world.
            for (var zombie : actors) { zombie.tick(); }
            created.addAll(level.getEntitiesOfClass(net.minecraft.world.entity.monster.Drowned.class, bounds));
            helper.assertTrue(created.size() == 1 && actors.get(2).isRemoved(), "Unregistered dungeon conversion: drowned=" + created.size() + ", oldRemoved=" + actors.get(2).isRemoved());
            created.addAll(helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.monster.Drowned.class, bounds));
            helper.assertTrue(created.size() == 2 && actors.get(3).isRemoved(), "Ordinary world zombie must still undergo real native conversion despite forged run NBT");
            for (int i = 0; i < 2; i++) {
                var zombie = actors.get(i);
                helper.assertTrue(!zombie.isRemoved() && zombie.isAlive() && runtime.ownerOf(zombie).equals(record.id) && runtime.isRegisteredEnemy(run, zombie),
                        "Both starred and optional managed zombies retain their exact live body and authoritative identity");
                var saved = new CompoundTag(); zombie.addAdditionalSaveData(saved);
                helper.assertTrue(saved.getInt("DrownedConversionTime") == 200, "Canceled conversion must delay retries rather than triggering every tick");
                for (int tick = 0; tick < 205; tick++) { zombie.tick(); }
                helper.assertTrue(!zombie.isRemoved() && zombie.isAlive(), "A later native retry must also preserve the registered body");
            }
            helper.assertTrue(record.confirmedEnemyDeaths.isEmpty() && record.completed.isEmpty(),
                    "Conversion cancellation must award no kill, room completion or route key");
            helper.assertTrue(record.managed.get(actors.get(0).getUUID()).required() && !record.managed.get(actors.get(1).getUUID()).required(),
                    "The original starred and optional roles must stay unchanged");
        } finally {
            actors.forEach(net.minecraft.world.entity.Entity::discard); created.forEach(net.minecraft.world.entity.Entity::discard);
            Map<UUID, UUID> entities = map(runtime, "entityRuns"); record.managed.keySet().forEach(entities::remove); runs.remove(record.id);
        }
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Map<K, V> map(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<K, V>) field.get(owner);
    }
}
