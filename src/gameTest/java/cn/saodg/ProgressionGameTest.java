package cn.saodg;

import cn.saodg.application.ProgressionService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.progression.AdmissionRequirements.Route;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProgressionGameTest {
    @GameTest(template = "empty")
    public static void certifiedCodecRoundTripAndReplayCountOnlyQualifiedMembers(GameTestHelper helper) throws Exception {
        UUID active = UUID.randomUUID(), idle = UUID.randomUUID();
        var result = result(UUID.randomUUID(), active, idle); var certified = ProgressionService.certify(result);
        ListTag results = new ListTag(); results.add(result); CompoundTag state = new CompoundTag(); state.put("prototype_results", results);
        var bytes = new ByteArrayOutputStream(); NbtIo.writeCompressed(state, bytes);
        var restored = new ProgressionService(AtomicNbtStore.decode(bytes.toByteArray()), () -> true);
        var trial = new Route("saodg:ruins_01", "trial");
        restored.index(certified); restored.index(certified);
        helper.assertTrue(restored.clears(active, trial) == 1 && restored.clears(idle, trial) == 0,
                "Codec reload/replayed completion must not count an idle member or another clear");
        var standard = new Route("saodg:ruins_01", "standard");
        restored.index(new ProgressionService.Completion(UUID.randomUUID(), standard, Set.of(active)));
        helper.assertTrue(restored.clears(active, standard) == 1 && restored.clears(active, trial) == 1,
                "A clear belongs to its exact difficulty, independently of reward claims");
        boolean conflict = false;
        try { restored.index(new ProgressionService.Completion(certified.run(), standard, Set.of(idle))); }
        catch (IOException expected) { conflict = true; }
        helper.assertTrue(conflict && restored.clears(idle, standard) == 0, "Conflicting completion identity must not mutate the index");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyResultsDoNotRetroactivelyUnlockAndMalformedCertificatesFailClosed(GameTestHelper helper) throws Exception {
        UUID active = UUID.randomUUID(), idle = UUID.randomUUID();
        var legacy = result(UUID.randomUUID(), active, idle); ListTag results = new ListTag(); results.add(legacy);
        CompoundTag state = new CompoundTag(); state.put("prototype_results", results);
        var old = new ProgressionService(state, () -> true); var trial = new Route("saodg:ruins_01", "trial");
        helper.assertTrue(old.clears(active, trial) == 0, "Legacy results cannot be rejudged as a new unlock certificate");
        ProgressionService.certify(legacy);
        legacy.getList("members", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(1).putBoolean("progression_eligible", true);
        boolean rejected = false;
        try { new ProgressionService(state, () -> true); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected, "A certificate inconsistent with the frozen qualification must remain rejected");
        helper.succeed();
    }

    private static CompoundTag result(UUID run, UUID active, UUID idle) {
        CompoundTag result = new CompoundTag(); result.putUUID("id", run); result.putString("dungeon", "saodg:ruins_01");
        result.putString("difficulty", "trial"); result.putString("result_type", "prototype_completed");
        result.putInt("participation_version", 2); result.putLong("elapsed", 1000);
        ListTag members = new ListTag(); CompoundTag member = new CompoundTag(); member.putUUID("id", active); member.putLong("present", 500); member.putInt("actions", 1); members.add(member);
        member = new CompoundTag(); member.putUUID("id", idle); member.putLong("present", 1000); member.putInt("actions", 0); members.add(member);
        result.put("members", members); return result;
    }
}
