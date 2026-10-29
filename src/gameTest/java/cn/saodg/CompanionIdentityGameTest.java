package cn.saodg;

import cn.saodg.api.CompanionPort;
import cn.saodg.application.CompanionService;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@GameTestHolder("saodg_companion_identity")
@PrefixGameTestTemplate(false)
public final class CompanionIdentityGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void onlyTheIndexedCompanionBodyReceivesLeaseAuthority(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        boolean forced = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(32, 32));
        level.setChunkForced(32, 32, true); level.getChunk(32, 32);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(32, 32)), "Waiting for fixture entity index"))
                .thenExecute(() -> {
                    try { verify(helper); }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Companion identity: " + error); }
                    finally { level.setChunkForced(32, 32, forced); }
                }).thenSucceed();
    }

    private static void verify(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var level = server.getLevel(InstanceServiceDimension.KEY); var snapshot = runtime.content();
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        UUID owner = UUID.randomUUID();
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(owner), layout, snapshot, definition, "trial"); record.phase = RunPhase.EXPLORING;
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        var live = EntityType.ZOMBIE.create(level); var clone = EntityType.ZOMBIE.create(level);
        live.moveTo(512.5, 70, 512.5, 0, 0); live.setNoGravity(true); live.setNoAi(true);
        clone.setUUID(live.getUUID()); clone.moveTo(live.position());
        var token = new CompoundTag(); token.putUUID("deployment", UUID.randomUUID());
        var binding = new CompanionPort.Binding(owner, live.getUUID(), "minecraft:zombie", "saodg:identity_fixture", token);
        // Model an ownership adapter which proves ledger UUID/type/token, without assuming object identity.
        CompanionPort port = new CompanionPort() {
            public String id() { return binding.port(); }
            public boolean detected() { return true; }
            public boolean available() { return true; }
            public List<Binding> entryBindings(ServerPlayer player) { return List.of(); }
            public Optional<Binding> inspect(Entity entity) { return matches(binding, entity) ? Optional.of(binding) : Optional.empty(); }
            public boolean matches(Binding expected, Entity entity) { return expected.equals(binding) && entity.getUUID().equals(binding.entity()) && entity.getType() == EntityType.ZOMBIE; }
            public Recall recall(Binding expected) { return Recall.UNAVAILABLE; }
            public Optional<BlockPos> recoveryPosition(Binding expected) { return Optional.empty(); }
        };
        var lease = new CompanionLease(UUID.randomUUID(), binding, CompanionLease.Purpose.INSTANCE, CompanionLease.State.ACTIVE, live.blockPosition(), 0);
        record.companions.put(lease.id, lease);
        var field = InstanceService.class.getDeclaredField("runs"); field.setAccessible(true);
        @SuppressWarnings("unchecked") var runs = (Map<UUID, InstanceService.RuntimeRun>) field.get(runtime);
        try (var companions = new CompanionService(server, runtime, port)) {
            runs.put(record.id, run);
            helper.assertTrue(port.matches(binding, clone) && companions.runId(live) == null, "Unindexed body must not gain authority from a matching lease");
            helper.assertTrue(level.addFreshEntity(live) && level.getEntity(live.getUUID()) == live, "Positive control must use the authoritative loaded body");
            helper.assertTrue(record.id.equals(companions.runId(live)) && owner.equals(companions.playerOwner(live)) && companions.legalPosition(run, live, 0), "Actual body must retain run, contributor and room authority");
            helper.assertTrue(companions.runId(clone) == null && companions.playerOwner(clone) == null && !companions.legalPosition(run, clone, 0), "Same UUID on another object must not inherit run, contribution or room authority");
            lease.state = CompanionLease.State.CONFIRMED;
            helper.assertTrue(companions.runId(live) == null && !companions.legalPosition(run, live, 0), "Retired deployment must remain unauthorized");
            lease.state = CompanionLease.State.ACTIVE; record.eliminated.add(owner);
            helper.assertTrue(companions.runId(live) == null, "Eliminated owner's companion must remain unauthorized");
            record.eliminated.clear(); live.discard();
            helper.assertTrue(companions.runId(live) == null && !companions.legalPosition(run, live, 0), "Removed body must not retain combat authority");
        } finally { live.discard(); clone.discard(); runs.remove(record.id); }
    }
}
