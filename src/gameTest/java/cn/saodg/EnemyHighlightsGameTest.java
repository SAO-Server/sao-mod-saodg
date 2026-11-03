package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.gametest.*;
import java.util.*;

@GameTestHolder("saodg_highlights")
@PrefixGameTestTemplate(false)
public final class EnemyHighlightsGameTest {
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void farEnemyCoordinatesKeepDelayDeathAndInstanceIsolation(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        boolean forced = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(32, 32));
        level.setChunkForced(32, 32, true); level.getChunk(32, 32);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(32, 32)), "Waiting for actual entity index"))
        .thenExecute(() -> {
            try { verify(helper); }
            catch (Exception error) { throw new GameTestAssertException(error.toString()); }
            finally { level.setChunkForced(32, 32, forced); }
        }).thenSucceed();
    }
    @SuppressWarnings("unchecked")
    private static void verify(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server);
        var level = server.getLevel(InstanceServiceDimension.KEY); var snapshot = service.content();
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var viewer = new ServerPlayer(server, level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "highlight_viewer"));
        var outsider = new ServerPlayer(server, level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "other_instance"));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(viewer.getUUID()), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true;
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true);
        var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(service);
        var playersField = InstanceService.class.getDeclaredField("playerRuns"); playersField.setAccessible(true);
        var players = (Map<UUID, UUID>) playersField.get(service);
        var entitiesField = InstanceService.class.getDeclaredField("entityRuns"); entitiesField.setAccessible(true);
        var entities = (Map<UUID, UUID>) entitiesField.get(service);
        var body = EntityType.ZOMBIE.create(level); var ordinary = EntityType.ZOMBIE.create(level);
        try {
            runs.put(record.id, run); players.put(viewer.getUUID(), record.id);
            body.moveTo(512.5, 70, 512.5, 0, 0); ordinary.moveTo(514.5, 70, 512.5, 0, 0);
            body.setNoAi(true); ordinary.setNoAi(true);
            service.registerEnemy(run, new RunRecord.ManagedEntity(body.getUUID(), UUID.randomUUID(), 1, "minecraft:zombie", false, true));
            service.registerEnemy(run, new RunRecord.ManagedEntity(ordinary.getUUID(), UUID.randomUUID(), 1, "minecraft:zombie", false, false));
            helper.assertTrue(service.addRegisteredEnemy(run, body) && service.addRegisteredEnemy(run, ordinary), "Real indexed mobs inserted");
            var metadata = new net.minecraft.nbt.CompoundTag(); metadata.putLong("glow_at", level.getGameTime() + 200);
            body.getPersistentData().put("saodg", metadata); ordinary.getPersistentData().put("saodg", metadata.copy());
            helper.assertTrue(EnemyHighlights.project(service, run, viewer).isEmpty(), "Reveal delay must not leak enemy position");
            metadata.putLong("glow_at", level.getGameTime()); body.getPersistentData().put("saodg", metadata);
            helper.assertTrue(body.distanceToSqr(viewer) > 500 * 500, "Viewer is beyond ordinary entity tracking distance");
            var values = EnemyHighlights.project(service, run, viewer);
            helper.assertTrue(values.size() == 1 && values.getCompound(0).getUUID("id").equals(body.getUUID())
                    && values.getCompound(0).getDouble("x") == body.getBoundingBox().minX, "Position-only outline is sent at long range without optional mobs");
            helper.assertTrue(EnemyHighlights.project(service, run, outsider).isEmpty(), "A different player/instance cannot receive this run's positions");
            record.eliminated.add(viewer.getUUID()); helper.assertTrue(EnemyHighlights.project(service, run, viewer).isEmpty(), "Returned casualty loses live enemy positions"); record.eliminated.clear();
            record.confirmedEnemyDeaths.add(body.getUUID()); helper.assertTrue(EnemyHighlights.project(service, run, viewer).isEmpty(), "Confirmed death removes the outline"); record.confirmedEnemyDeaths.clear();
            body.setHealth(0); helper.assertTrue(EnemyHighlights.project(service, run, viewer).isEmpty(), "Dead bodies cannot leave a locator behind");
            body.setHealth(body.getMaxHealth()); record.phase = RunPhase.RETURNING;
            helper.assertTrue(EnemyHighlights.project(service, run, viewer).isEmpty(), "Returning run clears live locators");
        } finally {
            body.discard(); ordinary.discard(); runs.remove(record.id); players.remove(viewer.getUUID());
            entities.remove(body.getUUID()); entities.remove(ordinary.getUUID());
        }
    }
}
