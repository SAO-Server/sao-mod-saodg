package cn.saodg.client.ui;

import cn.saodg.domain.puzzle.DeltaStarWiring;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MergedUiCompatibilityTest {
    @Test void everyShippedChestTierHasItsOwnPaletteAndAnimationAccent() throws Exception {
        for (String profile : List.of("ruins_01", "ruins_materials_dev")) {
            var json = JsonParser.parseString(Files.readString(Path.of("src/main/resources/data/saodg/reward_profiles/" + profile + ".json"))).getAsJsonObject();
            var colours = new HashSet<Integer>();
            for (var chest : json.getAsJsonArray("chests")) {
                String id = chest.getAsJsonObject().get("id").getAsString();
                int accent = RewardChestPaint.glow(id);
                assertNotEquals(RewardChestPaint.glow("unknown"), accent, "missing animation tier: " + id);
                assertEquals(SaoPalette.LIGHT.tier(id), accent);
                assertTrue(colours.add(accent), "shipped tiers must remain visually distinct: " + id);
                assertTrue(SaoPalette.contrast(RewardChestPaint.ink(id, SaoPalette.LIGHT), SaoPalette.LIGHT.body()) >= 4.59);
            }
            assertEquals(5, colours.size());
        }
    }
    @Test void contactorBoardDrawsTheServerBridgesForEveryPermittedConsoleState() {
        for (int mask = 0; mask < 8; mask++) {
            int[] controls = {mask & 1, mask >> 1 & 1, mask >> 2 & 1}; var surface = new Recorder();
            if (controls[1] == 1 && controls[2] == 1) {
                assertDoesNotThrow(() -> PuzzleBoardPainter.contactorWiring(surface, SaoPalette.LIGHT, 0, 0, 200, controls, 0, 0, PuzzleBoardPainter.WiringLabels.PLAIN, 1000));
                assertTrue(surface.lines.isEmpty()); continue;
            }
            PuzzleBoardPainter.contactorWiring(surface, SaoPalette.LIGHT, 0, 0, 200, controls, 0, 0, PuzzleBoardPainter.WiringLabels.PLAIN, 1000);
            var points = PuzzleBoardPainter.wiringPoints(0, 0, 200);
            for (var bridge : DeltaStarWiring.contactorBridges(Arrays.stream(controls).boxed().toList())) {
                var a = points[bridge.from().ordinal()]; var b = points[bridge.to().ordinal()];
                float cx = (a[0] + b[0]) / 2F + .5F, cy = (a[1] + b[1]) / 2F + .5F;
                assertTrue(surface.lines.stream().anyMatch(p -> Math.abs(p[0] - cx) < .01 && Math.abs(p[1] - cy) < .01), "missing server bridge " + bridge);
            }
        }
        var invalid = new Recorder();
        PuzzleBoardPainter.contactorWiring(invalid, SaoPalette.LIGHT, 0, 0, 200, new int[] {0, 2, 0}, 0, 0, PuzzleBoardPainter.WiringLabels.PLAIN, 1000);
        assertTrue(invalid.lines.isEmpty());
    }
    static class Recorder implements SaoSurface {
        final List<float[]> lines = new ArrayList<>();
        public void fill(float a,float b,float c,float d,int color) {}
        public void text(String text,float x,float y,int color) {}
        public int textWidth(String text) { return text.length()*6; }
        public void poly(int color,float... p) {
            if (color != PuzzleBoardPainter.pending(SaoPalette.LIGHT) || p.length != 8) { return; }
            float x=0,y=0; for(int i=0;i<p.length;i+=2) {x+=p[i];y+=p[i+1];} lines.add(new float[] {x/4,y/4});
        }
    }
}
