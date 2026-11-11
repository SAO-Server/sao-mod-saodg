package cn.saodg.client.ui.type;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.zip.InflaterInputStream;

/**
 * The SAO lettering: a distance-field master of the outlines (assets/saodg/typeface/saoui.sdf) rasterised at the device
 * size it will occupy. Straight stems, bars and the flat tops and feet of the letters move onto the device pixel grid
 * first, then each pixel receives its true coverage. Advances stay true whatever the size, so a pen can stand inside a
 * pixel; small sizes have a rasterisation per pen position to keep the spacing even. Client thread only, no Minecraft
 * classes, so tests can run it. Text height is 40 logical units, as the master's numbers are.
 */
public final class SdfFace {
    public static final float TEXT_HEIGHT = 40;

    private static final class Glyph {
        float advance, left, bottom, inkL, inkR, inkB, inkT, flatTop, flatBottom, bodyTop;
        int w, h; float[] vs, hs; short[] field;
    }
    private final Glyph[] glyphs;
    private final short[] index;
    private final int cells;
    private final float spread, cap, xHeight;

    public static SdfFace read(InputStream raw) throws IOException { return new SdfFace(raw); }

    private SdfFace(InputStream raw) throws IOException {
        DataInputStream head = new DataInputStream(raw);
        if (head.readInt() != 0x53414F46 || head.readInt() != 3) { throw new IOException("not a version 3 typeface master"); }
        DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(raw), 1 << 16));
        cells = in.readInt(); spread = in.readFloat(); cap = in.readFloat(); xHeight = in.readFloat(); in.readFloat(); in.readFloat(); in.readFloat();
        int count = in.readInt(), highest = 0; glyphs = new Glyph[count]; int[] codes = new int[count];
        for (int i = 0; i < count; i++) {
            Glyph g = new Glyph(); int code = in.readInt(); codes[i] = code; highest = Math.max(highest, code);
            g.advance = in.readFloat(); g.left = in.readFloat(); g.bottom = in.readFloat(); g.w = in.readInt(); g.h = in.readInt();
            g.flatTop = in.readFloat(); g.flatBottom = in.readFloat(); g.bodyTop = in.readFloat();
            g.vs = new float[in.readInt() * 2]; for (int k = 0; k < g.vs.length; k++) { g.vs[k] = in.readFloat(); }
            g.hs = new float[in.readInt() * 2]; for (int k = 0; k < g.hs.length; k++) { g.hs[k] = in.readFloat(); }
            // Rows are stored as differences from the sample to the left.
            g.field = new short[g.w * g.h];
            for (int row = 0, at = 0; row < g.h; row++) { int value = 0; for (int column = 0; column < g.w; column++) { value = value + in.readUnsignedShort() & 0xffff; g.field[at++] = (short) value; } }
            g.inkL = g.left + spread; g.inkR = g.left + g.w / (float) cells - spread; g.inkB = g.bottom + spread; g.inkT = g.bottom + g.h / (float) cells - spread;
            // The letter's top without its accent (for ASCII the ink top).
            if (code < 128 || Float.isNaN(g.bodyTop)) { g.bodyTop = g.inkT; }
            glyphs[i] = g;
        }
        index = new short[highest + 1]; Arrays.fill(index, (short) -1);
        for (int i = 0; i < count; i++) { index[codes[i]] = (short) i; }
        // The interface sets its delta with a pointed glyph from outside this face; here it stays with the East Asian face.
        if ('Δ' <= highest) { index['Δ'] = -1; }
    }

    /** The glyph of a code point, or -1 when the face does not have it. */
    public int glyph(int cp) { return cp >= 0 && cp < index.length ? index[cp] : -1; }
    /** Advance in logical units. */
    public float advance(int glyph) { return glyphs[glyph].advance; }
    public float capHeight() { return cap; }
    public float xHeight() { return xHeight; }
    /** Pen positions inside a pixel that have their own rasterisation, for a text height in device pixels. */
    public static int phases(float devicePixels) { return devicePixels > 40 ? 1 : devicePixels > 20 ? 2 : 4; }

    /** A monotonic piecewise-linear map from logical units to device pixels along one axis. */
    private static final class Fit {
        final float[] src = new float[16], dst = new float[16]; int n; float k;
        void add(float s, float d) {
            int at = n; while (at > 0 && src[at - 1] > s) { src[at] = src[at - 1]; dst[at] = dst[at - 1]; at--; }
            src[at] = s; dst[at] = d; n++;
        }
        boolean covered(float s, float within) { for (int i = 0; i < n; i++) { if (Math.abs(src[i] - s) <= within) { return true; } } return false; }
        /** Later nodes are pushed along so that nothing folds over and a counter that was open stays open. */
        void order() {
            for (int i = 1; i < n; i++) {
                float natural = (src[i] - src[i - 1]) * k, least = Math.min(natural, natural >= .6F ? 1F : .3F);
                if (dst[i] < dst[i - 1] + least) { float shift = dst[i - 1] + least - dst[i]; for (int j = i; j < n; j++) { dst[j] += shift; } }
            }
        }
        float map(float v) {
            if (n == 0) { return v * k; }
            if (v <= src[0]) { return dst[0] + (v - src[0]) * k; }
            if (v >= src[n - 1]) { return dst[n - 1] + (v - src[n - 1]) * k; }
            int i = 0; while (v > src[i + 1]) { i++; }
            return dst[i] + (v - src[i]) * (dst[i + 1] - dst[i]) / (src[i + 1] - src[i]);
        }
        /** Device coordinate back to logical units; slope[0] receives device pixels per logical unit there. */
        float inverse(float u, float[] slope) {
            if (n == 0) { slope[0] = k; return u / k; }
            if (u <= dst[0]) { slope[0] = k; return src[0] + (u - dst[0]) / k; }
            if (u >= dst[n - 1]) { slope[0] = k; return src[n - 1] + (u - dst[n - 1]) / k; }
            int i = 0; while (u > dst[i + 1]) { i++; }
            float s = (dst[i + 1] - dst[i]) / (src[i + 1] - src[i]); slope[0] = s;
            return src[i] + (u - dst[i]) / s;
        }
    }
    /** Whole pixels when that changes the weight by a fifth or less; never thinner than one pixel once half a pixel wide. */
    private static float snapWidth(float w) {
        int r = Math.round(w);
        if (r < 1) { return w >= .5F ? 1F : w; }
        return Math.abs(w - r) <= .2F * w ? r : w;
    }
    /** phase: where the pen sits inside its pixel (0..1); every stem goes to the whole pixel nearest its true place. */
    private static Fit fitX(Glyph g, float k, float phase) {
        Fit f = new Fit(); f.k = k;
        float middle = (g.inkL + g.inkR) / 2;
        for (int i = 0; i < g.vs.length && f.n < 14; i += 2) {
            float a = g.vs[i], b = g.vs[i + 1], w = snapWidth((b - a) * k);
            // Outer edges land on the grid: left and single stems by their left edge, right stems by their right edge.
            if ((a + b) / 2 <= middle + .6F) { float da = Math.round(a * k + phase); f.add(a, da); f.add(b, da + w); }
            else { float db = Math.round(b * k + phase); f.add(a, db - w); f.add(b, db); }
        }
        if (f.n == 0) { f.add(0, phase); return f; }
        f.order(); return f;
    }
    private static boolean near(float a, float b) { return Math.abs(a - b) < .3F; }
    private float letterLine(Glyph g) { return Math.abs(g.bodyTop - xHeight) < .8F ? xHeight : Math.abs(g.bodyTop - cap) < .8F ? cap : Float.NaN; }
    private Fit fitY(Glyph g, float k) {
        Fit f = new Fit(); f.k = k;
        for (int i = 0; i < g.hs.length && f.n < 12; i += 2) {
            float a = g.hs[i], b = g.hs[i + 1], w = snapWidth((b - a) * k);
            if (near(b, g.flatTop) || near(b, cap) || near(b, xHeight)) { float db = Math.round(b * k); f.add(a, db - w); f.add(b, db); }       // hangs from a top line
            else if (near(a, g.flatBottom) || near(a, 0) || a < 0) { float da = Math.round(a * k); f.add(a, da); f.add(b, da + w); }            // stands on a foot line
            else { float da = Math.round((a + b) / 2 * k - w / 2); f.add(a, da); f.add(b, da + w); }                                            // a middle bar keeps its centre
        }
        // Flat tops and feet without a bar (stem ends, diagonals) meet the same lines as their neighbours.
        if (!Float.isNaN(g.flatBottom) && !f.covered(g.flatBottom, .3F)) { f.add(g.flatBottom, Math.round(g.flatBottom * k)); }
        if (!Float.isNaN(g.flatTop)) { if (!f.covered(g.flatTop, .3F)) { f.add(g.flatTop, Math.round(g.flatTop * k)); } }
        else {
            // A rounded top that reaches a letter line (a, f, r) is held to that line like its flat neighbours.
            float line = letterLine(g);
            if (!Float.isNaN(line) && !f.covered(line, .3F) && f.n < 15) { f.add(line, Math.round(line * k)); }
        }
        // An accented letter whose accent has a level top: the letter's own top is held to its line too.
        if (g.bodyTop != g.inkT && !Float.isNaN(g.flatTop)) {
            float line = letterLine(g);
            if (!Float.isNaN(line) && !f.covered(line, .3F) && f.n < 15) { f.add(line, Math.round(line * k)); }
        }
        f.order(); return f;
    }

    /**
     * Fills {@code r} for a text height of {@code devicePixels} and a pen standing {@code phase} of a pixel past a whole
     * one: coverage (row 0 on top), its first column against the pen's pixel, rows above the baseline. False when the
     * glyph has no ink.
     */
    public boolean raster(int glyph, float devicePixels, float phase, OutlineFace.Raster r) {
        Glyph g = glyphs[glyph]; float k = devicePixels / TEXT_HEIGHT;
        if (g.w == 0) { r.width = r.height = 0; return false; }
        Fit fx = fitX(g, k, phase), fy = fitY(g, k);
        int x0 = (int) Math.floor(fx.map(g.inkL) - .01F) - 1, x1 = (int) Math.ceil(fx.map(g.inkR) + .01F) + 1, y0 = (int) Math.floor(fy.map(g.inkB) - .01F) - 1, y1 = (int) Math.ceil(fy.map(g.inkT) + .01F) + 1;
        int w = x1 - x0, h = y1 - y0;
        r.left = x0; r.top = y1; r.width = w; r.height = h;
        if (r.alpha.length < w * h) { r.alpha = new byte[w * h]; } else { Arrays.fill(r.alpha, 0, w * h, (byte) 0); }
        // Each sample already carries its own share of an edge, so few are needed once strokes are wider than a pixel.
        int samples = devicePixels <= 14 ? 4 : devicePixels <= 28 ? 3 : 2;
        float[] slope = new float[1], lx = new float[w * samples], sx = new float[w * samples], ly = new float[h * samples], sy = new float[h * samples];
        for (int i = 0; i < lx.length; i++) { lx[i] = fx.inverse(x0 + (i + .5F) / samples, slope); sx[i] = slope[0]; }
        for (int i = 0; i < ly.length; i++) { ly[i] = fy.inverse(y1 - (i + .5F) / samples, slope); sy[i] = slope[0]; }
        float norm = 255F / (samples * samples); int middle = samples / 2;
        for (int row = 0; row < h; row++) {
            int out = row * w;
            for (int c = 0; c < w; c++) {
                // A pixel well clear of the outline needs one sample; the rest get the full grid.
                int ci = c * samples + middle, ri = row * samples + middle;
                float centre = distance(g, lx[ci], ly[ri], sx[ci], sy[ri]);
                if (centre <= -.8F) { continue; }
                if (centre >= .8F) { r.alpha[out + c] = (byte) 255; continue; }
                float sum = 0;
                for (int j = 0; j < samples; j++) {
                    for (int i = 0; i < samples; i++) {
                        int a = c * samples + i, b = row * samples + j;
                        float cover = .5F + distance(g, lx[a], ly[b], sx[a], sy[b]) * samples;
                        sum += cover <= 0 ? 0 : cover >= 1 ? 1 : cover;
                    }
                }
                // The last hair of rounding is not ink: a full pixel is full, an empty one empty.
                int value = Math.round(sum * norm); r.alpha[out + c] = (byte) (value >= 252 ? 255 : value <= 3 ? 0 : value);
            }
        }
        return true;
    }
    /** Signed distance to the outline in device pixels at a logical point, where the axes are scaled by sx and sy. */
    private float distance(Glyph g, float x, float y, float sx, float sy) {
        float fx = (x - g.left) * cells - .5F, fy = (y - g.bottom) * cells - .5F;
        if (fx < 0) { fx = 0; } else if (fx > g.w - 1.001F) { fx = g.w - 1.001F; }
        if (fy < 0) { fy = 0; } else if (fy > g.h - 1.001F) { fy = g.h - 1.001F; }
        int ix = (int) fx, iy = (int) fy, at = iy * g.w + ix; float tx = fx - ix, ty = fy - iy;
        float v00 = g.field[at] & 0xffff, v10 = g.field[at + 1] & 0xffff, v01 = g.field[at + g.w] & 0xffff, v11 = g.field[at + g.w + 1] & 0xffff;
        float d = ((v00 + (v10 - v00) * tx) * (1 - ty) + (v01 + (v11 - v01) * tx) * ty - 32767.5F) * (spread / 32767.5F);
        float gx = (v10 - v00) * (1 - ty) + (v11 - v01) * ty, gy = (v01 - v00) * (1 - tx) + (v11 - v10) * tx, length = gx * gx + gy * gy;
        if (length < 1F) { return d * (float) Math.sqrt(sx * sy); }
        float ax = gx / sx, ay = gy / sy;
        return d * (float) Math.sqrt(length / (ax * ax + ay * ay));
    }
}
