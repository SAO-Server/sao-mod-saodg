package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.EnemyBehavior;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_vanilla_tactical")
@PrefixGameTestTemplate(false)
public final class VanillaTacticalGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void onlyIndexedTacticalBodyLosesMeleeAndRecordsRealHealthChanges(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        long chunk = net.minecraft.world.level.ChunkPos.asLong(32, 32);
        boolean forced = level.getForcedChunks().contains(chunk); level.setChunkForced(32, 32, true); level.getChunk(32, 32);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(chunk), "Waiting for entity index"))
                .thenExecute(() -> {
                    try { verify(helper); }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Vanilla tactics: " + error); }
                    finally { level.setChunkForced(32, 32, forced); }
                }).thenSucceed();
    }

    private static void verify(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var level = server.getLevel(InstanceServiceDimension.KEY); var content = runtime.content();
        var dungeon = content.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(2, content.hash(), dungeon.sequences().get("trial"), content.pool(dungeon));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, content, dungeon, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true;
        var run = new InstanceService.RuntimeRun(record, layout, content);
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true);
        @SuppressWarnings("unchecked") var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(runtime);
        var tactics = runtime.encounters().enemyCombat();
        var body = EntityType.ZOMBIE.create(level); var copy = EntityType.ZOMBIE.create(level); var ordinary = EntityType.ZOMBIE.create(helper.getLevel());
        var victim = EntityType.PIG.create(level);
        try {
            runs.put(record.id, run); body.moveTo(512.5, 70, 512.5, 0, 0); body.setNoAi(true); body.setNoGravity(true);
            runtime.registerEnemy(run, new RunRecord.ManagedEntity(body.getUUID(), UUID.randomUUID(), 1, "minecraft:zombie", false, true));
            helper.assertTrue(runtime.addRegisteredEnemy(run, body), "Actual vanilla insertion must succeed");
            var behavior = new EnemyBehavior(EnemyBehavior.Role.CHANNELER, 40, 40, 14, 2.75, .8, 50, 1.1, .18, true);
            tactics.register(run, 1, body, behavior);
            copy.load(body.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
            helper.assertTrue(body.getClass() == net.minecraft.world.entity.monster.Zombie.class && tactics.suppressesNativeMelee(body), "Actual vanilla body must have a tactical controller");
            float hp = victim.getHealth(); helper.assertTrue(!body.doHurtTarget(victim) && victim.getHealth() == hp, "Native melee cannot bypass the telegraph");
            helper.assertTrue(!tactics.suppressesNativeMelee(copy) && !tactics.suppressesNativeMelee(ordinary), "Copied NBT and ordinary world mobs must remain outside the controller");
            var controllersField = tactics.getClass().getDeclaredField("controllers"); controllersField.setAccessible(true);
            var controller = ((Map<?, ?>) controllersField.get(tactics)).get(body.getUUID());
            var sequence = controller.getClass().getDeclaredField("damageSequence"); sequence.setAccessible(true);
            long before = sequence.getLong(controller); float health = body.getHealth();
            body.setInvulnerable(true); body.hurt(level.damageSources().generic(), 1);
            helper.assertTrue(sequence.getLong(controller) == before && body.getHealth() == health, "Cancelled damage must not interrupt");
            body.setInvulnerable(false); body.invulnerableTime = 0; body.hurt(level.damageSources().generic(), 1);
            helper.assertTrue(body.getHealth() < health, "Positive damage must actually reduce health"); body.setHealth(health);
            helper.assertTrue(sequence.getLong(controller) > before, "Heal in the same tick must not erase the interrupt evidence");
            long after = sequence.getLong(controller); copy.setHealth(1);
            helper.assertTrue(sequence.getLong(controller) == after, "A clone must not interrupt the actual body");
            tactics.close(record.id); helper.assertTrue(!tactics.suppressesNativeMelee(body), "Closed controller must release suppression");
        } finally {
            tactics.close(record.id); body.discard(); copy.discard(); ordinary.discard(); victim.discard(); runs.remove(record.id);
            var index = InstanceService.class.getDeclaredField("entityRuns"); index.setAccessible(true); ((Map<?, ?>) index.get(runtime)).remove(body.getUUID());
        }
    }
}
