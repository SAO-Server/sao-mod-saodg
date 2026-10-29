package cn.saodg.infrastructure.content;

import cn.saodg.bootstrap.Saodg;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Definition/appearance fixtures only. Actual movement, hit timing, walls and real parties need separate runtime scenarios. */
@GameTestHolder("saodg_boss_resources")
@PrefixGameTestTemplate(false)
public final class SentinelContentGameTest {
    private static JsonObject current(GameTestHelper helper) throws Exception {
        var resources = helper.getLevel().getServer().getResourceManager();
        helper.assertTrue(resources.getResource(new ResourceLocation("saodg", "bosses/ruin_sentinel.json")).isEmpty(),
                "Bundled SAODG data must not be exposed to Apotheosis's generic boss registry");
        helper.assertTrue(cn.saodg.application.InstanceService.require(helper.getLevel().getServer()).content().bosses().containsKey("saodg:ruin_sentinel"),
                "The existing dungeon boss ID must still resolve in the active content snapshot");
        var resource = resources.getResource(new ResourceLocation("saodg", "dungeon_bosses/ruin_sentinel.json")).orElseThrow();
        try (var reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) { return JsonParser.parseReader(reader).getAsJsonObject(); }
    }
    private static void rejected(GameTestHelper helper, JsonObject json) {
        boolean rejected = false; try { ContentCatalog.parseBoss(json); } catch (RuntimeException expected) { rejected = true; }
        helper.assertTrue(rejected, "Invalid boss definitions cannot be accepted");
    }
    @GameTest(template = "empty")
    public static void actualDefinitionDeclaresBoundedChargeChainAndTargetedGroundSlam(GameTestHelper helper) throws Exception {
        var json = current(helper); var definition = ContentCatalog.parseBoss(json);
        helper.assertTrue(definition.cadence().chargeTicks() == 12 && definition.cadence().secondCharges() == 2 && definition.cadence().targetedSlam(), "Published data must request the new mechanics");
        var legacy = json.deepCopy(); legacy.addProperty("schema_version", 1); legacy.remove("cadence");
        helper.assertTrue(ContentCatalog.parseBoss(legacy).cadence().secondCharges() == 1 && !ContentCatalog.parseBoss(legacy).cadence().targetedSlam(), "Old schema keeps the legacy policy defaults");
        var incompatible = json.deepCopy(); incompatible.addProperty("schema_version", 1); rejected(helper, incompatible);
        var typed = json.deepCopy(); typed.getAsJsonObject("cadence").addProperty("charge_ticks", 12.5); rejected(helper, typed);
        var fakeBoolean = json.deepCopy(); fakeBoolean.getAsJsonObject("cadence").addProperty("targeted_slam", "true"); rejected(helper, fakeBoolean);
        var instant = json.deepCopy(); instant.getAsJsonObject("attacks").addProperty("charge_distance", 13); rejected(helper, instant);
        var unknown = json.deepCopy(); unknown.getAsJsonObject("cadence").addProperty("unreviewed_multiplier", 2); rejected(helper, unknown);
        helper.succeed();
    }
}
