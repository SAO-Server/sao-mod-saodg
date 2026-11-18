package cn.saodg;

import cn.saodg.api.NativeExperiencePort;
import cn.saodg.application.InstanceService;
import cn.saodg.application.NativeExperienceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.DungeonWorldData;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.SaodgRegistries;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** These fixtures exercise the outbox/proof boundary; they do not pretend to test an installed native SAO owner. */
@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NativeExperienceGameTest {
    private static final class NoOfflineAwards implements NativeExperiencePort {
        int applications;
        public boolean available() { return true; }
        public String id() { return "saodg:xp_fixture_v1"; }
        public String readiness(ServerPlayer player) { return ""; }
        public Receipt receipt(ServerPlayer player, NativeExperienceRecord entry) { return Receipt.NONE; }
        public Plan prepare(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("unlisted actor reached native preparation"); }
        public boolean saveBaseline(ServerPlayer player, NativeExperienceRecord entry, Plan plan) { throw new AssertionError("unexpected actor save"); }
        public void apply(ServerPlayer player, NativeExperienceRecord entry) { applications++; throw new AssertionError("unlisted actor reached XP mutator"); }
        public Confirmation saveAndConfirm(ServerPlayer player, NativeExperienceRecord entry) { throw new AssertionError("unexpected receipt confirmation"); }
        public boolean freshBefore(ServerPlayer player, NativeExperienceRecord entry) { return false; }
        public void prune(ServerPlayer player, NativeExperienceRecord entry) {}
    }
    private record Fixture(InstanceService.RuntimeRun run, RunRecord.ManagedEntity enemy, ServerPlayer actor, LivingDeathEvent event, Path directory) {}
    private static Fixture fixture(GameTestHelper helper) {
        var server = helper.getLevel().getServer(); var snapshot = InstanceService.require(server).content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(4567, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var actor = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "xp_fixture"));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(actor.getUUID()), layout, snapshot, definition, "trial");
        var enemy = SaodgRegistries.ENEMY.get().create(helper.getLevel()); var registration = new RunRecord.ManagedEntity(enemy.getUUID(), UUID.randomUUID(), 1, "saodg:ruins_enemy", false);
        record.managed.put(enemy.getUUID(), registration);
        return new Fixture(new InstanceService.RuntimeRun(record, layout, snapshot), registration, actor,
                new LivingDeathEvent(enemy, helper.getLevel().damageSources().playerAttack(actor)),
                server.getWorldPath(LevelResource.ROOT).resolve("data/saodg_test_native_xp_" + UUID.randomUUID()));
    }
    private static UUID seal(NativeExperienceService service, Fixture fixture) throws IOException {
        service.capture(fixture.run(), fixture.enemy(), fixture.actor(), 10, fixture.event());
        service.capture(fixture.run(), fixture.enemy(), fixture.actor(), 120, fixture.event());
        return service.seal(fixture.run(), fixture.enemy(), fixture.event(), fixture.actor().getUUID(), fixture.run().record.id);
    }
    @GameTest(template = "empty")
    public static void worldReaderRecognizesLegacyAndNewHeadersWithoutAcceptingFutureSchemas(GameTestHelper helper) throws Exception {
        CompoundTag state = new CompoundTag(); state.putInt("schema_version", 1); state.putLong("revision", 1);
        for (String section : new String[] {"runs", "returns", "rewards", "slots", "outbox"}) { state.put(section, new ListTag()); }
        DungeonWorldData.validate(state); state.putInt("schema_version", 2); DungeonWorldData.validate(state);
        state.putInt("schema_version", 3); DungeonWorldData.validate(state);
        state.putInt("schema_version", 4); DungeonWorldData.validate(state);
        state.putInt("schema_version", 5); DungeonWorldData.validate(state);
        helper.assertTrue(DungeonWorldData.SCHEMA == 5, "Temporary dimension ownership requires writer schema 5");
        state.putInt("schema_version", 99); boolean refused = false;
        try { DungeonWorldData.validate(state); } catch (IOException expected) { refused = true; }
        helper.assertTrue(refused && state.getInt("schema_version") == 99, "Unknown headers are rejected without rewriting them"); helper.succeed();
    }
    @GameTest(template = "empty")
    public static void preparedIntentNeedsTheConfirmedDeathLinkAndSurvivesAsAClosedCancellation(GameTestHelper helper) throws Exception {
        var fixture = fixture(helper); var owner = new NoOfflineAwards(); var confirmed = new AtomicBoolean(false); var server = helper.getLevel().getServer();
        var service = new NativeExperienceService(server, owner, () -> true, entry -> true, entry -> confirmed.get(), (run, player) -> true, fixture.directory());
        UUID id = seal(service, fixture);
        helper.assertTrue(service.entry(id).amount == 10 && service.pending(fixture.actor().getUUID()) == 1 && !service.canRelease(fixture.run().record.id),
                "A repeated native callback cannot reroll its amount, multiply requests, or release a death intent");
        boolean refused = false; try { service.confirm(id); } catch (IOException expected) { refused = true; }
        helper.assertTrue(refused && service.entry(id).state == NativeExperienceRecord.State.WAITING_DEATH, "No growth entitlement without the death checkpoint");
        var loaded = new NativeExperienceService(server, owner, () -> true, entry -> true, entry -> false, (run, player) -> true, fixture.directory());
        helper.assertTrue(loaded.entry(id).state == NativeExperienceRecord.State.CANCELLED && loaded.pending(fixture.actor().getUUID()) == 0
                && loaded.canRelease(fixture.run().record.id) && owner.applications == 0, "An unfinished death is cancelled on restart without native XP");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void confirmedIntentOutlivesItsMapButNeverUsesAFabricatedOfflinePlayer(GameTestHelper helper) throws Exception {
        var fixture = fixture(helper); var owner = new NoOfflineAwards(); var confirmed = new AtomicBoolean(false); var server = helper.getLevel().getServer();
        var service = new NativeExperienceService(server, owner, () -> true, entry -> true, entry -> confirmed.get(), (run, player) -> true, fixture.directory());
        UUID id = seal(service, fixture); confirmed.set(true); service.confirm(id);
        var loaded = new NativeExperienceService(server, owner, () -> true, entry -> false, entry -> false, (run, player) -> true, fixture.directory());
        helper.assertTrue(loaded.entry(id).state == NativeExperienceRecord.State.READY && loaded.canRelease(fixture.run().record.id)
                && loaded.entry(id).player.equals(fixture.actor().getUUID()), "A durable confirmed request no longer depends on a live map");
        helper.assertTrue(!loaded.claim(fixture.actor(), id).confirmed() && owner.applications == 0, "An object with the right UUID is not an online recipient");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void orphanDeathIntentAndMalformedApplicationBaselineArePreserved(GameTestHelper helper) throws Exception {
        var fixture = fixture(helper); var owner = new NoOfflineAwards(); var server = helper.getLevel().getServer();
        var service = new NativeExperienceService(server, owner, () -> true, entry -> true, entry -> false, (run, player) -> true, fixture.directory()); UUID id = seal(service, fixture);
        boolean refused = false;
        try { new NativeExperienceService(server, owner, () -> true, entry -> false, entry -> false, (run, player) -> true, fixture.directory()); } catch (IOException expected) { refused = true; }
        var path = fixture.directory().resolve(id.toString().substring(0, 2)).resolve(id + ".nbt");
        helper.assertTrue(refused && NativeExperienceRecord.load(new AtomicNbtStore(path).load()).state == NativeExperienceRecord.State.WAITING_DEATH, "Missing source proof must not be rewritten as an empty or paid account");
        CompoundTag malformed = service.entry(id).save(); malformed.putString("state", "INTENT"); malformed.putInt("expected_xp", 20);
        boolean bad = false; try { NativeExperienceRecord.load(malformed); } catch (IOException expected) { bad = true; }
        helper.assertTrue(bad, "An application state without a valid baseline must not load"); helper.succeed();
    }
}
