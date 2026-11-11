package cn.saodg.client.ui.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import org.junit.jupiter.api.Test;

class SdfFaceTest {
    private static SdfFace face() throws Exception {
        try (InputStream in = SdfFaceTest.class.getResourceAsStream("/assets/saodg/typeface/saoui.sdf")) {
            assertNotNull(in, "typeface master");
            return SdfFace.read(in);
        }
    }

    @Test void theFaceChoosesPerCharacterAsTheInterfaceDoes() throws Exception {
        var face = face();
        for (char c = ' '; c < 127; c++) { assertTrue(face.glyph(c) >= 0, "ASCII " + (int) c); }
        for (char c : "·—“”".toCharArray()) { assertTrue(face.glyph(c) >= 0, "European punctuation " + (int) c); }
        for (char c : "完成第轮，。：".toCharArray()) { assertEquals(-1, face.glyph(c), "Chinese stays with the rounded face"); }
        assertEquals(-1, face.glyph('Δ'), "the delta is routed");
    }

    @Test void capitalsMatchTheEastAsianScale() throws Exception { assertEquals(38.4F, face().capHeight(), .05F); }

    @Test void advancesAreTrueAndNarrowFiguresKeepOneWidth() throws Exception {
        var face = face();
        assertTrue(face.advance(face.glyph('i')) < face.advance(face.glyph('M')));
        assertEquals(face.advance(face.glyph('2')), face.advance(face.glyph('3')));
    }

    @Test void baselineAndCapitalLineAreCrisp() throws Exception {
        var face = face(); var r = new OutlineFace.Raster();
        for (float size : new float[] {14, 16.752F, 20.94F, 33.5F}) {
            int cap = Math.round(38.4F * size / SdfFace.TEXT_HEIGHT);
            for (float phase : new float[] {0, .25F, .5F, .75F}) {
                assertTrue(face.raster(face.glyph('E'), size, phase, r));
                int rowAboveBaseline = r.top - 1, top = r.top - cap, row = 0, inside = 0, outside = 0;
                for (int x = 0; x < r.width; x++) {
                    inside = Math.max(inside, r.alpha[rowAboveBaseline * r.width + x] & 255);
                    outside = Math.max(outside, r.alpha[r.top * r.width + x] & 255);
                    outside = Math.max(outside, r.alpha[(top - 1) * r.width + x] & 255);
                    row = Math.max(row, r.alpha[top * r.width + x] & 255);
                }
                assertEquals(255, inside, "foot of E at " + size); assertEquals(255, row, "top of E at " + size); assertEquals(0, outside, "no ink past the lines at " + size);
            }
        }
    }

    @Test void rastersTheSameTwiceAndLeavesTheSpaceEmpty() throws Exception {
        var face = face(); var a = new OutlineFace.Raster(); var b = new OutlineFace.Raster();
        assertFalse(face.raster(face.glyph(' '), 16, 0, a));
        assertTrue(face.raster(face.glyph('8'), 16, .25F, a)); int w = a.width, h = a.height;
        byte[] first = java.util.Arrays.copyOf(a.alpha, w * h);
        assertTrue(face.raster(face.glyph('M'), 16, 0, b)); assertTrue(face.raster(face.glyph('8'), 16, .25F, b));
        assertEquals(w, b.width); assertEquals(h, b.height);
        assertTrue(java.util.Arrays.equals(first, java.util.Arrays.copyOf(b.alpha, w * h)));
    }

    @Test void smallTextHasFourPenPositionsAndLargeTextOne() {
        assertEquals(4, SdfFace.phases(16.75F)); assertEquals(2, SdfFace.phases(33.5F)); assertEquals(1, SdfFace.phases(41));
    }
}
