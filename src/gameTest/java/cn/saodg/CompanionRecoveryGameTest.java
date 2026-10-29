package cn.saodg;

import cn.saodg.api.CompanionPort;
import cn.saodg.application.CompanionService;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@GameTestHolder("saodg_companion_identity")
@PrefixGameTestTemplate(false)
public final class CompanionRecoveryGameTest {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void recoveredDeploymentFreezesAssetsBeforeAnyEntityScan(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server); var snapshot = runtime.content();
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        UUID owner = UUID.randomUUID();
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(owner), layout, snapshot, definition, "trial");
        var run = new InstanceService.RuntimeRun(record, null, null);
        var token = new CompoundTag(); token.putUUID("deployment", UUID.randomUUID());
        var binding = new CompanionPort.Binding(owner, UUID.randomUUID(), "minecraft:zombie", "saodg:recovery_fixture", token);
        var saved = new CompanionLease(UUID.randomUUID(), binding, CompanionLease.Purpose.INSTANCE, CompanionLease.State.ACTIVE, BlockPos.ZERO, 0).save();
        var lease = CompanionLease.load(saved); record.companions.put(lease.id, lease);
        CompanionPort port = new CompanionPort() {
            public String id() { return binding.port(); }
            public boolean detected() { return true; }
            public boolean available() { return true; }
            public List<Binding> entryBindings(ServerPlayer player) { throw new AssertionError("Recovery must not wait for a player or enumerate native assets"); }
            public Optional<Binding> inspect(Entity entity) { throw new AssertionError("Recovery fence must precede entity loading"); }
            public boolean matches(Binding expected, Entity entity) { throw new AssertionError("Recovery fence must precede deployment inspection"); }
            public Recall recall(Binding expected) { throw new AssertionError("Recovery fence must precede native storage"); }
            public Optional<BlockPos> recoveryPosition(Binding expected) { throw new AssertionError("Recovery fence must precede chunk scanning"); }
        };
        var field = InstanceService.class.getDeclaredField("runs"); field.setAccessible(true);
        @SuppressWarnings("unchecked") var runs = (Map<UUID, InstanceService.RuntimeRun>) field.get(runtime);
        UUID unrelated = UUID.randomUUID();
        try (var companions = new CompanionService(server, runtime, port)) {
            runs.put(record.id, run);
            for (var phase : List.of(RunPhase.EXPLORING, RunPhase.BOSS_READY, RunPhase.BOSS_ACTIVE)) {
                record.phase = phase; companions.restorePending(run);
                helper.assertTrue(AssetGuard.owner(server, owner) == null && companions.pendingFor(owner) == 0, "An ordinary active deployment must retain normal asset access");
            }
            for (var phase : List.of(RunPhase.RETURNING, RunPhase.CLEANING)) {
                record.phase = phase; companions.restorePending(run);
                helper.assertTrue(record.id.equals(AssetGuard.owner(server, owner)) && companions.pendingFor(owner) > 0, "Recovered ACTIVE deployment must freeze owner assets before the first scan or login");
                helper.assertTrue(lease.save().equals(saved), "Immediate recovery fencing must not rewrite native deployment or lease state");
                AssetGuard.unlock(server, owner, record.id);
            }
            lease.state = CompanionLease.State.CONFIRMED; companions.restorePending(run);
            helper.assertTrue(AssetGuard.owner(server, owner) == null && companions.pendingFor(owner) == 0, "Confirmed companion history must not freeze a recovered owner");
            for (var state : List.of(CompanionLease.State.RETURN_INTENT, CompanionLease.State.CONFLICT)) {
                lease.state = state; record.phase = RunPhase.EXPLORING; companions.restorePending(run);
                helper.assertTrue(record.id.equals(AssetGuard.owner(server, owner)), "Existing return/conflict asset fencing must be retained");
                AssetGuard.unlock(server, owner, record.id);
            }
            AssetGuard.lock(server, owner, unrelated); lease.state = CompanionLease.State.ACTIVE; record.phase = RunPhase.RETURNING;
            companions.restorePending(run);
            helper.assertTrue(unrelated.equals(AssetGuard.owner(server, owner)), "Companion recovery must never steal another pending asset operation's lock");
        } finally { AssetGuard.unlock(server, owner, record.id); AssetGuard.unlock(server, owner, unrelated); runs.remove(record.id); }
        helper.succeed();
    }
}
