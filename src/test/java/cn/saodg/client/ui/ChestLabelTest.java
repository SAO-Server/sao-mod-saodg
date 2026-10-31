package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The claim button's word per 跳过动画 mode: 开启 in skip mode, 选择 otherwise; both require confirmation, cross-faded in place. */
class ChestLabelTest {
    @Test void mainButtonReadsOpenWhenSkipping() {
        assertEquals("saodg.reward.open", ChestStage.selectKey(true), "跳过动画 on: 开启 label; confirmation is still required");
        assertEquals("saodg.reward.chest_select", ChestStage.selectKey(false), "off: 选择, then hold to open");
    }

    @Test void theWordsCrossFadeQuicklyBothWays() {
        float mix = 0;
        for (long t = 0; t < ChestStage.LABEL_FADE; t += 16) { float next = ChestStage.labelMix(mix, true, 16); assertTrue(next >= mix); mix = next; }
        assertEquals(1, ChestStage.labelMix(mix, true, 16), 1e-6, "reaches 开启 within the fade");
        assertTrue(mix > .9F);
        float back = ChestStage.labelMix(1, false, ChestStage.LABEL_FADE / 2);
        assertEquals(.5F, back, 1e-3, "unticking fades back the same way");
        assertEquals(0, ChestStage.labelMix(back, false, ChestStage.LABEL_FADE), 1e-6);
    }

    @Test void crossFadeKeepsTheButtonStill() {
        float[] at = null;
        for (float mix : new float[] {0, .25F, .5F, .75F, 1}) {
            var r = new Recorder();
            SaoPainter.button(r, SaoPalette.DARK, 46, 200, 140, 24, "选择", SaoPainter.Role.PRIMARY, true, false, false, false, "开启", mix);
            float[] icon = r.polys.get(0);
            if (at == null) { at = icon; } else { assertArrayEquals(at, icon, 1e-4F, "the O stays put at mix " + mix); }
            if (mix > 0 && mix < 1) {
                assertEquals(List.of("选择", "开启"), r.texts, "both words while fading");
                assertEquals(Math.round(255 * (1 - mix)), r.alphas.get(0), 2); assertEquals(Math.round(255 * mix), r.alphas.get(1), 2);
            } else { assertEquals(List.of(mix == 0 ? "选择" : "开启"), r.texts); }
        }
    }

    private static final class Recorder implements SaoSurface {
        final List<float[]> polys = new ArrayList<>(); final List<String> texts = new ArrayList<>(); final List<Integer> alphas = new ArrayList<>(), colours = new ArrayList<>();
        final List<Float> scales = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) {}
        @Override public void poly(int argb, float... xy) {
            float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            polys.add(new float[] {a, b, c, d});
        }
        @Override public void text(String text, float x, float y, int argb) { texts.add(text); alphas.add(argb >>> 24); colours.add(argb); }
        @Override public void text(String text, float x, float y, int argb, float scale) { text(text, x, y, argb); scales.add(scale); }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    }
}
