package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.integration.sao.SaoManagedDropHooks;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_native_drop")
@PrefixGameTestTemplate(false)
public final class ManagedDropGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nativeLootScopeRequiresExactRegisteredBodyAndKeepsOtherDeathsUntouched(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        long chunk = net.minecraft.world.level.ChunkPos.asLong(32, 32); boolean wasForced = level.getForcedChunks().contains(chunk);
        level.setChunkForced(32, 32, true); level.getChunk(32, 32);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(chunk), "Waiting for fixture entity chunk IO"))
                .thenExecute(() -> {
                    try { scope(helper); }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Native drop scope: " + error); }
                    finally { level.setChunkForced(32, 32, wasForced); }
                }).thenSucceed();
    }

    private static void scope(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server); var snapshot = runtime.content();
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(0, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true;
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        Map<UUID, InstanceService.RuntimeRun> runs = map(runtime, "runs"); Map<UUID, UUID> entities = map(runtime, "entityRuns");
        var created = new ArrayList<Zombie>(); runs.put(record.id, run);
        try {
            for (int i = 0; i < 3; i++) {
                var zombie = EntityType.ZOMBIE.create(server.getLevel(InstanceServiceDimension.KEY));
                zombie.moveTo(520 + i * 2, 80, 520, 0, 0); zombie.setNoAi(true); created.add(zombie);
                helper.assertTrue(server.getLevel(InstanceServiceDimension.KEY).addFreshEntity(zombie), "Fixture zombie must join the actual entity lookup");
            }
            for (int i = 0; i < 2; i++) {
                var zombie = created.get(i);
                runtime.registerEnemy(run, new RunRecord.ManagedEntity(zombie.getUUID(), UUID.randomUUID(), 1, "minecraft:zombie", false, i == 0));
                var event = new LivingDeathEvent(zombie, zombie.damageSources().generic());
                helper.assertTrue(SaoManagedDropHooks.suppress(event) && !event.isCanceled(), "Both starred and ordinary registered enemies suppress only the native drop handler, never the death event");
            }
            var forged = created.get(2); var forgedTag = new net.minecraft.nbt.CompoundTag(); forgedTag.putUUID("run_id", record.id);
            forged.getPersistentData().put("saodg", forgedTag);
            helper.assertTrue(!SaoManagedDropHooks.suppress(new LivingDeathEvent(forged, forged.damageSources().generic())), "Forged run NBT cannot suppress ordinary drops");
            var impostor = EntityType.ZOMBIE.create(server.getLevel(InstanceServiceDimension.KEY)); impostor.setUUID(created.get(0).getUUID());
            helper.assertTrue(!SaoManagedDropHooks.suppress(new LivingDeathEvent(impostor, impostor.damageSources().generic())), "A matching UUID without the exact registered live body is not managed");
            var ordinary = EntityType.ZOMBIE.create(helper.getLevel()); ordinary.setUUID(created.get(0).getUUID()); ordinary.getPersistentData().put("saodg", forgedTag.copy());
            helper.assertTrue(!SaoManagedDropHooks.suppress(new LivingDeathEvent(ordinary, ordinary.damageSources().generic())), "An ordinary-world body cannot borrow another dimension's registration");
            record.vanillaEnemies = false;
            helper.assertTrue(!SaoManagedDropHooks.suppress(new LivingDeathEvent(created.get(0), created.get(0).damageSources().generic())), "Vanilla replacement registration must match the frozen run policy");
            helper.assertTrue(record.confirmedEnemyDeaths.isEmpty() && record.completed.isEmpty() && record.nativeExperienceLinks.isEmpty(), "Scope checks cannot confirm deaths, grant XP or complete rooms");
        } finally { created.forEach(Zombie::discard); record.managed.keySet().forEach(entities::remove); runs.remove(record.id); }
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Map<K, V> map(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<K, V>) field.get(owner);
    }
}
