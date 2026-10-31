package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Item counts in the chest UI: drawn after the item, above it, in its lower right corner. */
class ItemCountTest {
    @Test void countIsDrawnAfterTheItemAndAboveIt() {
        var order = new ArrayList<String>(); var z = new double[1];
        ItemCount.draw(() -> order.add("item"), depth -> { order.add("count"); z[0] = depth; });
        assertEquals(List.of("item", "count"), order);
        assertTrue(z[0] > ItemCount.ITEM_Z && z[0] > ItemCount.VANILLA_DECORATIONS_Z, "count above the item model and vanilla's decorations");
    }

    @Test void countSitsInTheIconsLowerRightCorner() {
        var r = new Recorder();
        for (String label : new String[] {"2", "64"}) {
            float[] b = ItemCount.box(r, 100, 50, label);
            assertTrue(b[0] >= 100 && b[1] >= 50 && b[2] <= 117 && b[3] <= 117, label + " inside the icon's cell");
            assertEquals(116.5F, b[2], 1e-6); assertEquals(66.5F, b[3], 1e-6);
            assertTrue(b[2] - b[0] <= 12 && b[3] - b[1] <= 7, label + " leaves most of the item clear");
        }
        var paint = new Recorder(); ItemCount.paint(paint, 100, 50, "12", 1);
        assertEquals(5, paint.texts.size());
        assertEquals(ItemCount.INK, paint.colours.get(4), "white ink last, over its outline");
        assertTrue(paint.colours.subList(0, 4).stream().allMatch(c -> (c & 0xFFFFFF) == (ItemCount.OUTLINE & 0xFFFFFF)), "thin dark outline first");
        assertTrue(paint.scales.stream().allMatch(sc -> sc == ItemCount.SCALE));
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
