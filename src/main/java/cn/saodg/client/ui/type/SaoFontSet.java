package cn.saodg.client.ui.type;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * One size of the lettering as the game's font machinery sees it, on SAODG's own atlas pages (saodg:typeface/...). What
 * the SAO face has comes from it, per character, and the East Asian face sets the rest on the same baseline. Glyphs are
 * rasterised once for the device pixels they will cover, so one texel lands on one pixel. SAO advances are true, so its
 * glyphs carry a rasterisation per pen position inside a pixel; East Asian advances are whole pixels and their pen goes to
 * the nearest whole pixel after a Latin run. Vanilla batching and vertex code do the rest.
 */
final class SaoFontSet extends FontSet {
    /** A text height of 40 logical units has a capital of 38.4; the face's capital is .733 em. */
    private static final float EM_PER_SIZE = 38.4F / .733F / 40F;
    private static final ResourceLocation NAME = new ResourceLocation("saodg", "typeface");
    private static int serial;

    /** Scratch for the pen positions of one SAO glyph, which share a page. Client thread only. */
    private static final OutlineFace.Raster[] PENS = new OutlineFace.Raster[4];

    private final OutlineFace face;
    private final SdfFace sao;
    private final Function<Integer, FontSet> fallback;
    private final float size, metricFactor, rasterOverride;
    private final Int2ObjectOpenHashMap<GlyphInfo> infos = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<BakedGlyph> baked = new Int2ObjectOpenHashMap<>();
    private final List<Page> pages = new ArrayList<>();
    private final OutlineFace.Raster raster = new OutlineFace.Raster();
    private double seenScale = -1;
    private float metricK, rasterK, baseline, emPixels;
    private BakedGlyph white;

    /** {@code rasterOverride} 0 rasterises for the metric scale; otherwise device pixels per GUI unit of this sibling. */
    SaoFontSet(OutlineFace face, SdfFace sao, Function<Integer, FontSet> fallback, float size, float metricFactor, float rasterOverride) {
        super(Minecraft.getInstance().getTextureManager(), NAME);
        this.face = face; this.sao = sao; this.fallback = fallback; this.size = size; this.metricFactor = metricFactor; this.rasterOverride = rasterOverride;
    }

    private void sync() {
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        if (scale == seenScale) { return; }
        seenScale = scale; release();
        metricK = (float) scale * metricFactor; rasterK = rasterOverride > 0 ? rasterOverride : metricK;
        emPixels = size * EM_PER_SIZE * rasterK;
        // The em box's middle sits where the game font's letters sit in their nine-unit line.
        baseline = Math.round((3.75F + .38F * size * EM_PER_SIZE) * rasterK);
    }
    float rasterScale() { sync(); return rasterK; }
    void invalidate() { seenScale = -1; }

    @Override public GlyphInfo getGlyphInfo(int cp, boolean filter) {
        sync();
        GlyphInfo info = infos.get(cp); if (info != null) { return info; }
        int letter = sao == null ? -1 : sao.glyph(cp), glyph = letter >= 0 ? -1 : face.glyph(cp);
        if (letter >= 0) { info = new Info(sao.advance(letter) * size / SdfFace.TEXT_HEIGHT, 1 / metricK); }
        else if (glyph < 0) { info = fallback.apply(cp).getGlyphInfo(cp, filter); }
        else {
            float em = size * EM_PER_SIZE * metricK;
            info = new Info(Math.round(face.advance(glyph) * em / face.unitsPerEm()) / metricK, 1 / metricK);
        }
        infos.put(cp, info); return info;
    }

    @Override public BakedGlyph getGlyph(int cp) {
        sync();
        BakedGlyph known = baked.get(cp); if (known != null) { return known; }
        int letter = sao == null ? -1 : sao.glyph(cp), glyph = letter >= 0 ? -1 : face.glyph(cp);
        known = letter >= 0 ? letter(letter)
                : glyph < 0 ? fallback.apply(cp).getGlyph(cp)
                : face.raster(glyph, emPixels / face.unitsPerEm(), raster) ? east() : EmptyGlyph.INSTANCE;
        baked.put(cp, known); return known;
    }
    @Override public BakedGlyph getRandomGlyph(GlyphInfo info) { return getGlyph('?'); }
    @Override public BakedGlyph whiteGlyph() { sync(); if (white == null) { page(1, 1); } return white; }

    /** Every pen position of one SAO glyph, side by side on one page: the render type is chosen before the pen is known. */
    private BakedGlyph letter(int letter) {
        float device = size * rasterK; int pens = SdfFace.phases(device), total = 0, tallest = 0;
        for (int part = 0; part < pens; part++) {
            if (PENS[part] == null) { PENS[part] = new OutlineFace.Raster(); }
            if (!sao.raster(letter, device, part / (float) pens, PENS[part])) { return EmptyGlyph.INSTANCE; }
            total += PENS[part].width + 1; tallest = Math.max(tallest, PENS[part].height);
        }
        Page page = page(total, tallest); BakedGlyph[] parts = new BakedGlyph[pens];
        for (int part = 0; part < pens; part++) { parts[part] = stitch(page, PENS[part]); }
        return new PenGlyph(page.types, parts, rasterK);
    }
    private BakedGlyph east() { Page page = page(raster.width, raster.height); return new PenGlyph(page.types, new BakedGlyph[] {stitch(page, raster)}, rasterK); }

    private BakedGlyph stitch(Page page, OutlineFace.Raster raster) {
        int x = page.x, y = page.y, w = raster.width, h = raster.height;
        NativeImage image = page.texture.getPixels();
        for (int row = 0; row < h; row++) { for (int col = 0; col < w; col++) { image.setPixelRGBA(x + col, y + row, (raster.alpha[row * w + col] & 255) << 24 | 0xFFFFFF); } }
        page.texture.bind(); image.upload(0, x, y, x, y, w, h, false, false);
        page.x += w + 1; page.shelf = Math.max(page.shelf, h);
        // BakedGlyph.render draws at up - 3 and down - 3.
        float left = raster.left / rasterK, up = (baseline - raster.top) / rasterK + 3, s = page.size;
        return new BakedGlyph(page.types, x / s, (x + w) / s, y / s, (y + h) / s, left, left + w / rasterK, up, up + h / rasterK);
    }
    /** The open page with room for w x h, moved to a fresh shelf if needed. */
    private Page page(int w, int h) {
        Page page = pages.isEmpty() ? null : pages.get(pages.size() - 1);
        if (page != null && page.x + w > page.size) { page.x = 0; page.y += page.shelf + 1; page.shelf = 0; }
        if (page == null || page.y + h > page.size) { page = new Page(Math.max(64, Integer.highestOneBit(Math.max(w, h) * 2 - 1)), pageSide()); pages.add(page); }
        return page;
    }
    private int pageSide() { int side = 256; while (side < 2048 && side < emPixels * 24) { side *= 2; } return side; }

    private final class Page {
        final int size; final DynamicTexture texture; final ResourceLocation id; final GlyphRenderTypes types; int x, y, shelf;
        Page(int least, int side) {
            size = Math.max(least, side);
            texture = new DynamicTexture(size, size, true);
            id = new ResourceLocation("saodg", "typeface/" + serial++);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            types = GlyphRenderTypes.createForColorTexture(id);
            // Underlines and strikethrough: two solid texels, sampled at the middle of the first.
            NativeImage image = texture.getPixels();
            for (int i = 0; i < 2; i++) { for (int j = 0; j < 2; j++) { image.setPixelRGBA(i, j, 0xFFFFFFFF); } }
            texture.upload();
            x = 3; shelf = 2;
            if (white == null) { float t = 1F / size; white = new BakedGlyph(types, t * .5F, t * 1.5F, t * .5F, t * 1.5F, 0, 1, 0, 1); }
        }
    }

    private void release() {
        for (Page page : pages) { Minecraft.getInstance().getTextureManager().release(page.id); }
        pages.clear(); infos.clear(); baked.clear(); white = null;
    }
    @Override public void close() { release(); seenScale = -1; }

    /** Draws the rasterisation for where the pen stands inside its device pixel, from that pixel. No allocation. */
    private static final class PenGlyph extends BakedGlyph {
        private final BakedGlyph[] parts; private final float k;
        PenGlyph(GlyphRenderTypes types, BakedGlyph[] parts, float k) { super(types, 0, 0, 0, 0, 0, 0, 0, 0); this.parts = parts; this.k = k; }
        @Override public void render(boolean italic, float x, float y, Matrix4f matrix, VertexConsumer consumer, float red, float green, float blue, float alpha, int light) {
            float pen = x * k; int column = (int) Math.floor(pen), part = Math.round((pen - column) * parts.length);
            if (part == parts.length) { part = 0; column++; }
            parts[part].render(italic, column / k, y, matrix, consumer, red, green, blue, alpha, light);
        }
    }

    private record Info(float advance, float bold) implements GlyphInfo {
        @Override public float getAdvance() { return advance; }
        @Override public float getBoldOffset() { return bold; }
        @Override public float getShadowOffset() { return Math.max(.5F, bold); }
        @Override public BakedGlyph bake(Function<SheetGlyphInfo, BakedGlyph> stitcher) { return EmptyGlyph.INSTANCE; }
    }
}
