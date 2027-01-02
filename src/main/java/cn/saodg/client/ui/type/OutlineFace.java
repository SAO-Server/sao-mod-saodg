package cn.saodg.client.ui.type;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Glyph outlines carried in the mod (assets/saodg/typeface/rounded-menu.bin, built by tools/typeface/build_typeface.py)
 * and their rasteriser: exact area coverage at the size drawn, no hinting, no system fonts, no AWT. Outlines inflate one
 * block at a time the first time a glyph in the block is drawn. Client thread only. No Minecraft classes, so tests can run it.
 */
public final class OutlineFace {
    private final int upm;
    private final char[] codes;
    private final short[] advance;
    private final int block;
    private final int[] offsets;
    private final byte[] data;
    private final int areaStart;
    private final byte[][] blocks;
    private final int[][] starts;
    private int at;

    public static OutlineFace read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 22); byte[] buffer = new byte[1 << 16]; int n;
        while ((n = in.read(buffer)) > 0) { out.write(buffer, 0, n); }
        return new OutlineFace(out.toByteArray());
    }

    private OutlineFace(byte[] d) throws IOException {
        data = d;
        if (i32() != 0x53414F43 || i32() != 1) { throw new IOException("not a version 1 outline file"); }
        upm = i32(); int n = i32(), glyphs = i32(); i32(); i32();
        codes = new char[n]; int prev = 0;
        for (int i = 0; i < n; i++) { prev += var(data); codes[i] = (char) prev; }
        if ((data[at++] & 255) != 0) { throw new IOException("regional forms are not used here"); }
        advance = new short[glyphs]; Arrays.fill(advance, (short) upm);
        int odd = var(data); prev = 0;
        for (int i = 0; i < odd; i++) { prev += var(data); advance[prev] = (short) var(data); }
        block = i32(); int count = i32(); offsets = new int[count + 1];
        for (int i = 0; i <= count; i++) { offsets[i] = i32(); }
        areaStart = at; blocks = new byte[count][]; starts = new int[count][];
    }
    private int i32() { int v = (data[at] & 255) << 24 | (data[at + 1] & 255) << 16 | (data[at + 2] & 255) << 8 | data[at + 3] & 255; at += 4; return v; }
    private int var(byte[] d) { int v = 0, shift = 0, b; do { b = d[at++] & 255; v |= (b & 127) << shift; shift += 7; } while ((b & 128) != 0); return v; }
    private static int unzig(int v) { return (v >>> 1) ^ -(v & 1); }

    public int unitsPerEm() { return upm; }
    /** The glyph of a code point, or -1 when the face does not have it. */
    public int glyph(int cp) {
        if (cp > 0xFFFF) { return -1; }
        // Big5 decoder variants: Java and the source font name these two differently.
        if (cp == 0x203E) { cp = 0xFFE3; } else if (cp == 0x223C) { cp = 0xFF5E; }
        int i = Arrays.binarySearch(codes, (char) cp); return i < 0 ? -1 : i;
    }
    /** Advance in font units. */
    public int advance(int glyph) { return advance[glyph]; }

    private byte[] blockOf(int b) {
        byte[] raw = blocks[b]; if (raw != null) { return raw; }
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data, areaStart + offsets[b], offsets[b + 1] - offsets[b]);
            ByteArrayOutputStream out = new ByteArrayOutputStream(64 << 10); byte[] buffer = new byte[32 << 10];
            while (!inflater.finished()) { int n = inflater.inflate(buffer); if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) { break; } out.write(buffer, 0, n); }
            raw = out.toByteArray();
        } catch (DataFormatException e) {
            com.mojang.logging.LogUtils.getLogger().warn("SAODG outline font block {} decompression failed", b, e);
            raw = new byte[0];
        }
        finally { inflater.end(); }
        int[] s = new int[block]; int p = 0;
        for (int i = 0; i < block && p < raw.length; i++) { at = p; int length = var(raw); s[i] = at; p = at + length; }
        starts[b] = s; blocks[b] = raw;
        return raw;
    }

    /** A rasterised glyph: coverage (row 0 on top), its first column against the pen, rows above the baseline. */
    public static final class Raster {
        public int width, height, left, top; public byte[] alpha = new byte[0];
        private float[] accumulation = new float[0], x = new float[512], y = new float[512];
        private int[] ends = new int[32]; private int points, contours;
        private void add(float px, float py) {
            if (points == x.length) { x = Arrays.copyOf(x, points * 2); y = Arrays.copyOf(y, points * 2); }
            x[points] = px; y[points] = py; points++;
        }
        private void close() {
            if (contours == ends.length) { ends = Arrays.copyOf(ends, contours * 2); }
            ends[contours++] = points;
        }
        private int start(int contour) { return contour == 0 ? 0 : ends[contour - 1]; }
    }

    /** Fills {@code r} at {@code scale} pixels per font unit. False when the glyph has no ink. */
    public boolean raster(int glyph, float scale, Raster r) {
        flatten(glyph, scale, r);
        if (r.contours == 0 || r.points < 3) { r.width = r.height = 0; return false; }
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < r.points; i++) {
            float px = r.x[i] * scale, py = -r.y[i] * scale; r.x[i] = px; r.y[i] = py;
            minX = Math.min(minX, px); maxX = Math.max(maxX, px); minY = Math.min(minY, py); maxY = Math.max(maxY, py);
        }
        int x0 = (int) Math.floor(minX) - 1, y0 = (int) Math.floor(minY) - 1, x1 = (int) Math.ceil(maxX) + 1, y1 = (int) Math.ceil(maxY) + 1, w = x1 - x0, h = y1 - y0;
        r.left = x0; r.top = -y0; r.width = w; r.height = h;
        int stride = w + 2;
        if (r.accumulation.length < stride * h) { r.accumulation = new float[stride * h]; } else { Arrays.fill(r.accumulation, 0, stride * h, 0F); }
        if (r.alpha.length < w * h) { r.alpha = new byte[w * h]; }
        float[] a = r.accumulation;
        for (int c = 0; c < r.contours; c++) {
            int s = r.start(c), e = r.ends[c];
            for (int i = s; i < e; i++) { int j = i + 1 == e ? s : i + 1; edge(a, stride, h, r.x[i] - x0, r.y[i] - y0, r.x[j] - x0, r.y[j] - y0); }
        }
        for (int row = 0; row < h; row++) {
            float sum = 0; int base = row * stride, out = row * w;
            for (int col = 0; col < w; col++) {
                sum += a[base + col];
                float v = Math.abs(sum); int value = v >= 1 ? 255 : (int) (v * 255 + .5F);
                r.alpha[out + col] = (byte) (value >= 252 ? 255 : value <= 3 ? 0 : value);
            }
        }
        return true;
    }

    private void flatten(int glyph, float scale, Raster out) {
        out.points = 0; out.contours = 0;
        if (glyph < 0 || glyph >= advance.length) { return; }
        byte[] raw = blockOf(glyph / block); if (raw.length == 0) { return; }
        at = starts[glyph / block][glyph % block];
        int contours = var(raw), sx = 0, sy = 0;
        float tolerance = .3F / Math.max(scale, 1e-4F);     // a curve stays within about a third of a pixel
        for (int c = 0; c < contours; c++) {
            int segments = var(raw), kinds = at; at += (segments + 7) >> 3;
            sx += unzig(var(raw)); sy += unzig(var(raw)); int px = sx, py = sy, first = out.points;
            out.add(px, py);
            for (int s = 0; s < segments; s++) {
                if ((raw[kinds + (s >> 3)] >> (s & 7) & 1) == 0) { px += unzig(var(raw)); py += unzig(var(raw)); out.add(px, py); continue; }
                int x1 = px + unzig(var(raw)), y1 = py + unzig(var(raw)), x2 = x1 + unzig(var(raw)), y2 = y1 + unzig(var(raw)), x3 = x2 + unzig(var(raw)), y3 = y2 + unzig(var(raw));
                float dd = Math.max(Math.abs(px - 2 * x1 + x2) + Math.abs(py - 2 * y1 + y2), Math.abs(x1 - 2 * x2 + x3) + Math.abs(y1 - 2 * y2 + y3));
                int pieces = Math.max(1, Math.min(64, (int) Math.ceil(Math.sqrt(dd * .75F / tolerance))));
                for (int k = 1; k <= pieces; k++) {
                    float t = k / (float) pieces, u = 1 - t;
                    out.add(u * u * u * px + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3, u * u * u * py + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3);
                }
                px = x3; py = y3;
            }
            // the closing point repeats the start when the outline ends on it
            if (out.points > first + 1 && out.x[out.points - 1] == out.x[first] && out.y[out.points - 1] == out.y[first]) { out.points--; }
            out.close();
        }
    }

    /** Signed area of one edge into the accumulation buffer (y down, pixels); the running sum of a row is the coverage. */
    private static void edge(float[] a, int stride, int h, float x0, float y0, float x1, float y1) {
        if (Math.abs(y0 - y1) <= 1e-6F) { return; }
        float dir;
        if (y0 < y1) { dir = 1; } else { dir = -1; float t = x0; x0 = x1; x1 = t; t = y0; y0 = y1; y1 = t; }
        float dxdy = (x1 - x0) / (y1 - y0), x = x0;
        int ys = Math.max(0, (int) y0);
        if (y0 < 0) { x -= y0 * dxdy; }
        int ye = Math.min(h, (int) Math.ceil(y1));
        for (int y = ys; y < ye; y++) {
            int line = y * stride;
            float dy = Math.min(y + 1, y1) - Math.max(y, y0), xnext = x + dxdy * dy, d = dy * dir;
            float xa = Math.min(x, xnext), xb = Math.max(x, xnext);
            float xaFloor = (float) Math.floor(xa); int xai = (int) xaFloor;
            float xbCeil = (float) Math.ceil(xb); int xbi = (int) xbCeil;
            if (xai < 0) { x = xnext; continue; }
            if (xbi <= xai + 1) {
                float xmf = .5F * (x + xnext) - xaFloor;
                a[line + xai] += d - d * xmf; a[line + xai + 1] += d * xmf;
            } else {
                float s = 1 / (xb - xa), xaf = xa - xaFloor, a0 = .5F * s * (1 - xaf) * (1 - xaf), xbf = xb - xbCeil + 1, am = .5F * s * xbf * xbf;
                a[line + xai] += d * a0;
                if (xbi == xai + 2) { a[line + xai + 1] += d * (1 - a0 - am); }
                else {
                    float a1 = s * (1.5F - xaf); a[line + xai + 1] += d * (a1 - a0);
                    for (int xi = xai + 2; xi < xbi - 1; xi++) { a[line + xi] += d * s; }
                    float a2 = a1 + (xbi - xai - 3) * s; a[line + xbi - 1] += d * (1 - a2 - am);
                }
                a[line + xbi] += d * am;
            }
            x = xnext;
        }
    }
}
