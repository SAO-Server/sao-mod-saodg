package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.application.RunReviewLedger;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.domain.run.RunReview;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.RunReviewCodec;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RunReviewGameTest {
    private static RunReview fixture(UUID player) {
        return new RunReview(UUID.randomUUID(), "saodg:ruins_01", "trial", RunReview.Outcome.FAILED, RunPhase.EXPLORING, "hard_timeout", 100, 1, 9,
                new RunReview.Progress(true, 2, 5, 0, 1, 1, 6, 3, 10), 2, Map.of(player, new RunReview.Member(50, 2)));
    }
    @GameTest(template = "empty")
    public static void compactReviewWaitsForCheckpointAndSurvivesActualJournalReadback(GameTestHelper helper) throws Exception {
        UUID player = UUID.randomUUID(); var review = fixture(player); var state = new CompoundTag(); var ledger = new RunReviewLedger(state);
        ledger.stage(review); ledger.stage(review);
        helper.assertTrue(ledger.recent(player, 10).isEmpty() && state.getList("run_reviews", Tag.TAG_COMPOUND).size() == 1, "Unconfirmed staging must remain invisible and deduplicate");
        var path = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("data/saodg_review_tests/" + UUID.randomUUID() + ".nbt");
        var store = new AtomicNbtStore(path); store.save(state.copy()); ledger.checkpointConfirmed();
        var restored = new RunReviewLedger(store.load());
        helper.assertTrue(restored.recent(player, 10).equals(java.util.List.of(review)) && restored.recent(UUID.randomUUID(), 10).isEmpty(), "A verified journal retains only this member's review projection");
        var encoded = RunReviewCodec.encode(review);
        helper.assertTrue(!encoded.contains("score") && !encoded.contains("grade") && !encoded.contains("rewards") && !encoded.contains("progression_schema"), "Review data must not contain success/economy state");
        var legacy = new RunReview(UUID.randomUUID(), "saodg:ruins_01", "trial", RunReview.Outcome.ABORTED, RunPhase.EXPLORING,
                "server_restart", 100, 20000, 10, RunReview.Progress.unknown(), 1, Map.of(player, new RunReview.Member(101, 2000)));
        helper.assertTrue(RunReviewCodec.decode(RunReviewCodec.encode(legacy)).equals(legacy),
                "Informational recovery cannot reject counters accepted by the legacy run reader or invent missing room totals");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void unknownSchemaAndAssetOrCertificateInjectionAreRejectedWithoutErasingSource(GameTestHelper helper) throws Exception {
        var tag = RunReviewCodec.encode(fixture(UUID.randomUUID()));
        for (String field : new String[] {"grade", "rewards", "progression_schema"}) {
            var invalid = tag.copy(); invalid.putString(field, "injected"); rejected(helper, invalid); helper.assertTrue(invalid.contains(field), "Decoder must preserve its input");
        }
        var future = tag.copy(); future.putInt("schema", 999); rejected(helper, future);
        var typed = tag.copy(); typed.putInt("elapsed", 100); rejected(helper, typed);
        var inflated = tag.copy(); inflated.getCompound("progress").putInt("combat", 99); rejected(helper, inflated);
        var duplicate = new CompoundTag(); var list = new net.minecraft.nbt.ListTag(); list.add(tag.copy()); list.add(tag.copy()); duplicate.put("run_reviews", list);
        boolean rejected = false; try { new RunReviewLedger(duplicate); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected && list.size() == 2, "Duplicate stored identities cannot be silently repaired");
        helper.assertTrue(InstanceService.reviewReason("admin:private-note").equals("saodg.review.reason.admin")
                && InstanceService.reviewReason("runtime-error-private").equals("saodg.review.reason.system"), "Player projection must use localized categories rather than private diagnostic text");
        helper.succeed();
    }
    private static void rejected(GameTestHelper helper, CompoundTag tag) {
        boolean rejected = false; try { RunReviewCodec.decode(tag); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected, "Invalid review data must be rejected");
    }
}
