package cn.saodg.domain.reward;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class FiveTierRewardTest {
    private static final List<String> IDS = List.of("common", "fine", "treasured", "crimson", "azure");

    @Test void shippedProfilesUnlockAllLowerTiersAtEachScoreBoundary() throws Exception {
        for (String name : List.of("ruins_01", "ruins_materials_dev")) {
            var json = JsonParser.parseString(Files.readString(Path.of("src/main/resources/data/saodg/reward_profiles/" + name + ".json"))).getAsJsonObject();
            var chests = new ArrayList<RewardProfile.Chest>();
            for (var entry : json.getAsJsonArray("chests")) {
                var value = entry.getAsJsonObject();
                chests.add(new RewardProfile.Chest(value.get("id").getAsString(), value.get("minimum_score").getAsInt(), value.get("kol_delta").getAsLong(), List.of()));
            }
            assertEquals(IDS, chests.stream().map(RewardProfile.Chest::id).toList());
            var profile = new RewardProfile(json.get("content_version").getAsString(), List.of(), chests);
            for (int score = 0; score <= 300; score++) {
                int count = 1 + (score >= 180 ? 1 : 0) + (score >= 230 ? 1 : 0) + (score >= 270 ? 1 : 0) + (score >= 290 ? 1 : 0);
                assertEquals(Set.copyOf(IDS.subList(0, count)), profile.chests(score, new Random(1)).keySet(), name + " score=" + score);
            }
        }
    }

    @Test void anyOneOfFiveChoicesLocksTheSameOperationAcrossRetriesAndOtherPlayersStayIndependent() {
        var payloads = new LinkedHashMap<String, RewardPayload>();
        for (String id : IDS) { payloads.put(id, new RewardPayload("five-tiers", id, List.of(), 0, 0)); }
        UUID run = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        for (String chosen : IDS) {
            var original = new RewardOperation(UUID.randomUUID(), run, first, RewardOperation.Kind.CHEST, payloads, RewardOperation.State.OFFERED, "", 0);
            var locked = original.select(chosen, 0);
            var confirmed = locked.advance(RewardOperation.State.APPLIED_UNCONFIRMED).advance(RewardOperation.State.CONFIRMED);
            assertSame(locked, locked.select(chosen, 0));
            assertSame(confirmed, confirmed.select(chosen, 0));
            assertEquals(original.id(), confirmed.id());
            for (String other : IDS) {
                if (!other.equals(chosen)) {
                    assertThrows(IllegalStateException.class, () -> locked.select(other, locked.revision()));
                    assertThrows(IllegalStateException.class, () -> confirmed.select(other, confirmed.revision()));
                }
            }
            var teammate = new RewardOperation(UUID.randomUUID(), run, second, RewardOperation.Kind.CHEST, payloads, RewardOperation.State.OFFERED, "", 0);
            assertEquals("azure", teammate.select("azure", 0).selected());
        }
    }
}
