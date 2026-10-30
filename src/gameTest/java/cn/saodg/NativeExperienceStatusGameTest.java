package cn.saodg;

import cn.saodg.api.NativeExperiencePort;
import cn.saodg.application.NativeExperienceService;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Read-only status fixture; this actor is never registered as an eligible XP recipient. */
@GameTestHolder("saodg_xp_status")
@PrefixGameTestTemplate(false)
public final class NativeExperienceStatusGameTest {
    private static final class StatusPlayer extends ServerPlayer {
        boolean spectator = true;
        StatusPlayer(GameTestHelper helper) {
            super(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(UUID.randomUUID(), "xp_status"));
        }
        @Override public boolean isSpectator() { return spectator; }
        @Override public boolean hasDisconnected() { return false; }
    }
    private static final class ReadOnlyOwner implements NativeExperiencePort {
        public boolean available() { return true; }
        public String id() { return "saodg:xp_status_v1"; }
        public String readiness(ServerPlayer player) { throw new AssertionError("Status must not initialize native growth"); }
        public Receipt receipt(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("Unexpected receipt access"); }
        public Plan prepare(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("Unexpected preparation"); }
        public boolean saveBaseline(ServerPlayer player, NativeExperienceRecord entry, Plan plan) { throw new AssertionError("Unexpected save"); }
        public void apply(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("Unexpected XP application"); }
        public Confirmation saveAndConfirm(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("Unexpected confirmation"); }
        public boolean freshBefore(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("Unexpected baseline access"); }
        public void prune(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("Unexpected prune"); }
    }
    @GameTest(template = "saodg:empty")
    public static void spectatorStatusExplainsTheWaitAndQueriesNeverWriteExperience(GameTestHelper helper) throws Exception {
        var player = new StatusPlayer(helper); var server = helper.getLevel().getServer(); var allowed = new AtomicBoolean(true);
        var directory = server.getWorldPath(LevelResource.ROOT).resolve("data/saodg_test_xp_status_" + UUID.randomUUID());
        var owner = new ReadOnlyOwner();
        var entry = new NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), player.getUUID(), 10, "minecraft:zombie", owner.id(), "测试敌人");
        entry.state = NativeExperienceRecord.State.READY;
        var header = new CompoundTag(); header.putInt("schema", 1); header.putString("format", "saodg:native_xp_v1");
        new AtomicNbtStore(directory.resolve("manifest.nbt")).save(header);
        var path = directory.resolve(entry.id.toString().substring(0, 2)).resolve(entry.id + ".nbt");
        new AtomicNbtStore(path).save(entry.save()); byte[] before = Files.readAllBytes(path);
        var service = new NativeExperienceService(server, owner, () -> true, value -> false, value -> false,
                (run, id) -> allowed.get(), directory);
        helper.assertTrue(service.pendingReason(player).equals("saodg.native_xp.spectator_wait"), "Spectator wait must not suggest repeated claims");
        player.spectator = false; allowed.set(false);
        helper.assertTrue(service.pendingReason(player).equals("saodg.native_xp.delivery_wait"), "Delivery fence must be explained");
        allowed.set(true);
        helper.assertTrue(service.pendingReason(player).equals("saodg.native_xp.automatic"), "Eligible pending entries should explain automatic delivery");
        helper.assertTrue(service.pending(player.getUUID()) == 1 && service.entry(entry.id).state == NativeExperienceRecord.State.READY
                && Arrays.equals(before, Files.readAllBytes(path)), "Queries must not consume, pay, or rewrite the pending record");
        helper.succeed();
    }
}
