package cn.saodg.client.ui;

/**
 * SAODG's own small painter for the SAO interface look: the anime sheet (pale header and footer bands around a gray
 * glass body), selection rows that turn amber, the round slot wells, cards and hint cards. It is a reimplementation
 * for SAODG only (no dependency on the SAO interface jar) and draws nothing that takes input: every control keeps the
 * bounds of the widget it paints.
 */
public final class SaoPainter {
    private SaoPainter() {}

    /**
     * PRIMARY confirms (blue O), DONE finishes a window (完成: the same blue O, never lit as a choice), CLOSE closes or
     * cancels (red X: 关闭, 取消).
     */
    public enum Role { PLAIN, PRIMARY, CLOSE, TAB, SELECT, ARROW_LEFT, ARROW_RIGHT, DONE }

    /** Heading bands: the dungeon HUD plate (phase line at +7) and the notice card (title at +8, body from +23). */
    public static final int HUD_HEADER = 18, NOTICE_HEADER = 19;
    public static final int HP_GREEN = 0xFF74B818, HP_YELLOW = 0xFFBBB41A, HP_RED = 0xFFBA164A;

    // ---- shapes ----
    public static void disk(SaoSurface s, float cx, float cy, float r, int color) {
        if (r <= 0 || (color >>> 24) == 0) { return; }
        int n = Math.max(16, Math.min(48, Math.round(r * 4.5F))); float[] p = new float[n * 2];
        for (int i = 0; i < n; i++) { double a = i * 2 * Math.PI / n; p[2 * i] = cx + (float) Math.cos(a) * r; p[2 * i + 1] = cy + (float) Math.sin(a) * r; }
        s.poly(color, p);
    }
    public static void ring(SaoSurface s, float cx, float cy, float r, float thickness, int color) {
        if (r <= 0 || thickness <= 0 || (color >>> 24) == 0) { return; }
        if (thickness >= r) { disk(s, cx, cy, r, color); return; }
        int n = Math.max(16, Math.min(48, Math.round(r * 4.5F))); float inner = r - thickness;
        for (int i = 0; i < n; i++) {
            double a0 = i * 2 * Math.PI / n, a1 = (i + 1) * 2 * Math.PI / n;
            s.poly(color, cx + (float) Math.cos(a0) * r, cy + (float) Math.sin(a0) * r, cx + (float) Math.cos(a1) * r, cy + (float) Math.sin(a1) * r,
                    cx + (float) Math.cos(a1) * inner, cy + (float) Math.sin(a1) * inner, cx + (float) Math.cos(a0) * inner, cy + (float) Math.sin(a0) * inner);
        }
    }
    public static void outline(SaoSurface s, float x, float y, float w, float h, float t, int color) {
        s.fill(x, y, x + w, y + t, color); s.fill(x, y + h - t, x + w, y + h, color);
        s.fill(x, y + t, x + t, y + h - t, color); s.fill(x + w - t, y + t, x + w, y + h - t, color);
    }
    static void line(SaoSurface s, float ax, float ay, float bx, float by, float w, int color) {
        float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy); if (len < .01F) { return; }
        float nx = -dy / len * w / 2, ny = dx / len * w / 2;
        s.poly(color, ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny);
    }

    // ---- window ----
    /** The anime's three-band sheet with its soft shadow, rim, lips and the white notch under the header. */
    public static void window(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float header, float footer) {
        for (int i = 4; i >= 1; i--) {
            float d = i * 1.1F;
            s.fill(x - d, y - d + 1, x + w + d, y + 1, p.shadow()); s.fill(x - d, y + h + 1 - 1, x + w + d, y + h + d, p.shadow());
            s.fill(x - d, y + 1, x, y + h, p.shadow()); s.fill(x + w, y + 1, x + w + d, y + h, p.shadow());
        }
        float bodyTop = y + Math.max(0, header), bodyBottom = Math.max(bodyTop, y + h - Math.max(0, footer)), body = bodyBottom - bodyTop;
        if (header > 0) { s.fill(x, y, x + w, bodyTop, p.band()); }
        if (footer > 0) { s.fill(x, bodyBottom, x + w, y + h, p.band()); }
        if (body > 0) {
            s.fill(x, bodyTop, x + w, bodyBottom, p.body());
            float lip = Math.min(body * .2F, Math.max(1.6F, Math.min(w, h) * .02F)); int steps = 5;
            for (int i = 0; i < steps; i++) {
                float t = 1 - i / (float) steps, strip = lip / steps;
                s.fill(x, bodyTop + i * strip, x + w, bodyTop + (i + 1) * strip, SaoPalette.alpha(p.lip(), t * .95F));
                if (footer > 0) { s.fill(x, bodyBottom - (i + 1) * strip, x + w, bodyBottom - i * strip, SaoPalette.alpha(p.lip(), t * .7F)); }
            }
            if (body > lip * 5) {
                float glossTop = bodyTop + lip * 1.9F, gloss = lip * 1.5F;
                for (int i = 0; i < 4; i++) { float t = 1 - Math.abs(i - 1.5F) / 2F; s.fill(x, glossTop + i * gloss / 4, x + w, glossTop + (i + 1) * gloss / 4, SaoPalette.alpha(p.gloss(), t * .55F)); }
            }
            s.fill(x, bodyTop - .5F, x + w, bodyTop, SaoPalette.alpha(p.edge(), .75F));
            if (footer > 0) { s.fill(x, bodyBottom, x + w, bodyBottom + .5F, SaoPalette.alpha(p.edge(), .75F)); }
        }
        int edge = SaoPalette.alpha(p.edge(), .9F);
        s.fill(x, y, x + w, y + .5F, edge); s.fill(x, y + h - .5F, x + w, y + h, edge);
        s.fill(x, y, x + .5F, y + h, edge); s.fill(x + w - .5F, y, x + w, y + h, edge);
        if (header > 0 && body > 6) {
            float nx = x + Math.max(14, w * .117F);
            s.poly(p.band() | 0xFF000000, nx - 4, bodyTop - .05F, nx + 4, bodyTop - .05F, nx, bodyTop + 5);
        }
    }
    /** Inset rule (the sheet's hairline between sections). */
    public static void rule(SaoSurface s, SaoPalette p, float x, float y, float w) { if (w > 0) { s.fill(x, y, x + w, y + .75F, p.rule()); } }

    /** Title centred in a band, in the title ink. */
    public static void title(SaoSurface s, SaoPalette p, String text, float cx, float y, float available) {
        String fitted = text; if (s.headingWidth(text) > available) { fitted = fit(s, text, available); }
        s.heading(fitted, Math.round(cx - s.headingWidth(fitted) / 2F), y, p.title());
    }
    /**
     * The whole label, counts included: drawn as is when it fits, else shrunk to {@code available} and centred on the
     * line it would have filled (the vanilla UiText line). Returns the width it took.
     */
    public static float line(SaoSurface s, String text, float x, float y, float available, int argb) {
        int w = s.textWidth(text);
        if (w <= available || w <= 0) { s.text(text, x, y, argb); return w; }
        float scale = Math.max(1, available) / w;
        s.text(text, x, y + (1 - scale) * 9 / 2F, argb, scale);
        return Math.max(1, available);
    }

    public static String fit(SaoSurface s, String text, float available) {
        if (s.textWidth(text) <= available) { return text; }
        String dots = "…"; int end = text.length();
        while (end > 0 && s.textWidth(text.substring(0, end) + dots) > available) { end--; }
        return end <= 0 ? "" : text.substring(0, end) + dots;
    }

    // ---- controls ----
    /** A row control: white, amber at once under the pointer or when chosen, faint when unavailable. */
    public static void button(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String label, Role role,
                              boolean active, boolean hovered, boolean focused, boolean selected) {
        button(s, p, x, y, w, h, label, role, active, hovered, focused, selected, null, 0);
    }
    /**
     * As above, with the caption cross-fading from {@code label} to {@code next} ({@code mix} 0..1): same plate, same
     * O / X, the pair placed for the wider of the two words so nothing moves while they swap.
     */
    public static void button(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String label, Role role,
                              boolean active, boolean hovered, boolean focused, boolean selected, String next, float mix) {
        if (next == null || mix <= 0) { next = null; mix = 0; }
        if (mix >= 1) { label = next; next = null; mix = 0; }
        boolean chosen = selected && (role == Role.TAB || role == Role.SELECT || role == Role.PRIMARY && active);
        // Chosen (current tab, current offer) and keyboard focus are the full amber; the pointer's hover is the pale
        // amber, so a hovered tab never reads as a second current tab.
        boolean lit = chosen || active && focused, warm = !lit && active && hovered;
        int fill = lit ? p.amber() : warm ? p.amberPale() : active ? p.row() : p.rowOff();
        s.fill(x, y, x + w, y + h, fill);
        if (!lit && active) {
            s.fill(x, y, x + w, y + .5F, p.rowRim());
            s.fill(x, y + h - .5F, x + w, y + h, p.dark() ? 0x50000000 : 0x338A8A8C);
            outline(s, x, y, w, h, .5F, SaoPalette.alpha(warm ? p.amber() : p.rule(), warm ? .9F : .3F));
        }
        if (focused && active && !chosen) {
            float bx = x + w - h * .14F, py = y + h * .5F;
            s.poly(p.onAmber(), bx, py - h * .22F, bx - h * .44F, py, bx, py + h * .22F);
        }
        float left = x, room = w;
        if (role == Role.SELECT && chosen) { s.poly(p.onAmber(), x + 2.5F, y + h * .3F, x + 2.5F + h * .2F, y + h * .5F, x + 2.5F, y + h * .7F); }
        if (role == Role.PRIMARY || role == Role.CLOSE || role == Role.DONE) {
            // The O / X sits just before its caption; the pair is centred in the row.
            float r = Math.min(h * .34F, 7), cy = y + h / 2F;
            float words = next == null ? s.textWidth(label) : Math.max(s.textWidth(label), s.textWidth(next));
            float group = 2 * r + 5 + Math.min(words, w - 2 * r - 15), cx = Math.max(x + 4, x + (w - group) / 2F) + r;
            boolean confirm = role != Role.CLOSE;
            int tone = confirm ? (active ? p.ok() : 0xFFA9C5DD) : (active ? p.no() : 0xFFF0ACBE);
            if (lit) { tone = 0xFFFFFFFF; }
            disk(s, cx, cy, r, tone);
            int glyph = lit ? p.amber() : 0xFFFFFFFF;
            if (confirm) { ring(s, cx, cy, r * .55F, r * .26F, glyph); }
            else { float arm = r * .42F; line(s, cx - arm, cy - arm, cx + arm, cy + arm, r * .3F, glyph); line(s, cx - arm, cy + arm, cx + arm, cy - arm, r * .3F, glyph); }
            left = cx + r + 3; room = x + w - left - 3;
            int inkTone = lit ? p.onAmber() : active ? p.ink() : SaoPalette.alpha(p.muted(), .6F);
            String fittedLabel = fit(s, label, Math.max(4, room));
            if (next == null) { s.text(fittedLabel, Math.round(left + 2), Math.round(y + (h - 7) / 2F), inkTone); return; }
            s.text(fittedLabel, Math.round(left + 2), Math.round(y + (h - 7) / 2F), SaoPalette.alpha(inkTone, 1 - mix));
            s.text(fit(s, next, Math.max(4, room)), Math.round(left + 2), Math.round(y + (h - 7) / 2F), SaoPalette.alpha(inkTone, mix));
            return;
        }
        if (role == Role.ARROW_LEFT || role == Role.ARROW_RIGHT) {
            float cx = x + w / 2F, cy = y + h / 2F, size = Math.min(h * .42F, w * .5F), half = size / 2, depth = size * .87F;
            int ink = lit ? p.onAmber() : active ? p.muted() : SaoPalette.alpha(p.rule(), .45F);
            if (role == Role.ARROW_LEFT) { s.poly(ink, cx + depth / 2, cy - half, cx + depth / 2, cy + half, cx - depth / 2, cy); }
            else { s.poly(ink, cx - depth / 2, cy - half, cx + depth / 2, cy, cx - depth / 2, cy + half); }
            return;
        }
        int ink = lit ? p.onAmber() : active || chosen ? p.ink() : SaoPalette.alpha(p.muted(), .6F);
        String fitted = fit(s, label, Math.max(4, room - 6));
        s.text(fitted, Math.round(left + (room - s.textWidth(fitted)) / 2F), Math.round(y + (h - 7) / 2F), ink);
    }

    /** Slider: a row with the rule track and an amber bead at {@code value}. */
    public static void slider(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String label, float value,
                              boolean active, boolean hovered, boolean focused) {
        s.fill(x, y, x + w, y + h, active ? p.row() : p.rowOff());
        s.fill(x, y, x + w, y + .5F, p.rowRim());
        float trackY = y + h - 5.5F, x0 = x + 4, x1 = x + w - 4, bead = x0 + (x1 - x0) * Math.max(0, Math.min(1, value));
        s.fill(x0, trackY, x1, trackY + 1, SaoPalette.alpha(p.rule(), .6F));
        s.fill(x0, trackY, bead, trackY + 1, p.amber());
        disk(s, bead, trackY + .5F, hovered || focused ? 2.9F : 2.4F, p.amber());
        if (hovered || focused) { ring(s, bead, trackY + .5F, 3.8F, .6F, SaoPalette.alpha(p.amber(), .7F)); }
        String fitted = fit(s, label, w - 8);
        s.text(fitted, Math.round(x + (w - s.textWidth(fitted)) / 2F), Math.round(y + 3), active ? p.ink() : p.muted());
    }

    // ---- wells, cards, chests ----
    /** A slot well at a 16x16 item origin: dark badge disc when it holds something, a ring when empty. */
    public static void well(SaoSurface s, SaoPalette p, float x, float y, boolean filled, boolean hover) {
        float cx = x + 8, cy = y + 8;
        if (hover) { disk(s, cx, cy, 8.5F, p.dark() ? 0xFF3A4660 : 0xFFF9F9F9); ring(s, cx, cy, 8.5F, 1, p.amber()); return; }
        if (filled) { disk(s, cx, cy, 8.5F, p.badge()); disk(s, cx, cy, 6.9F, SaoPalette.alpha(0xFFF9F9F9, p.dark() ? .10F : .15F)); if (p.dark()) { ring(s, cx, cy, 8.5F, .6F, p.wellRing()); } }
        else { ring(s, cx, cy, 8.5F, .6F, p.wellRing()); }
    }

    /** A tier card: tier stripe and glow, the chest, its name on the foot band; amber frame and foot when chosen. */
    public static void tierCard(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String label, String tier,
                                boolean chosen, boolean hover, boolean enabled) {
        tierCard(s, p, x, y, w, h, label, tier, chosen, hover, enabled, true, 0);
    }
    /** As above; {@code chestArt} false leaves the art area to the caller's item sprite, {@code glow} 0..1 breathes the chosen card. */
    public static void tierCard(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String label, String tier,
                                boolean chosen, boolean hover, boolean enabled, boolean chestArt, float glow) {
        int accent = p.tier(tier); float o = enabled || chosen ? 1 : .45F;
        s.fill(x, y, x + w, y + h, SaoPalette.alpha(p.row(), o));
        s.fill(x, y, x + w, y + .5F, SaoPalette.alpha(p.rowRim(), o));
        s.fill(x, y, x + w, y + 2, SaoPalette.alpha(accent, o * .95F));
        float foot = 11, artTop = y + 3, artBottom = y + h - foot, cx = x + w / 2F, cy = (artTop + artBottom) / 2F;
        float size = Math.max(8, Math.min(w - 10, (artBottom - artTop - 2) / .8F));
        disk(s, cx, cy + 1, Math.min(w, artBottom - artTop) * .46F, SaoPalette.alpha(accent, o * (chosen ? .2F + .14F * glow : .16F)));
        if (chosen) { ring(s, cx, cy + 1, Math.min(w, artBottom - artTop) * (.46F + .04F * glow), .75F, SaoPalette.alpha(p.amber(), .35F + .45F * glow)); }
        if (chestArt) { chest(s, p, cx, cy + 1, size, accent, o); }
        boolean lit = chosen || hover && enabled;
        if (chosen) { s.fill(x, y + h - foot, x + w, y + h, p.amber()); }
        else { s.fill(x + 3, y + h - foot - .5F, x + w - 3, y + h - foot, SaoPalette.alpha(p.rule(), o * .45F)); }
        if (lit) { outline(s, x, y, w, h, chosen ? 1 : .75F, p.amber()); }
        String fitted = fit(s, label, w - 4);
        s.text(fitted, Math.round(cx - s.textWidth(fitted) / 2F), Math.round(y + h - foot + 2), chosen ? p.onAmber() : SaoPalette.alpha(enabled ? p.ink() : p.muted(), o));
    }

    /** Line-art chest in the sheet's vocabulary: pale body, rule outline, tier-coloured straps and latch. */
    public static void chest(SaoSurface s, SaoPalette p, float cx, float cy, float size, int accent, float o) {
        float w = size, h = size * .78F, x0 = cx - w / 2, y0 = cy - h / 2, lid = h * .42F, seam = y0 + lid;
        int lidFill = SaoPalette.alpha(p.dark() ? 0xFF35405A : 0xFFFBFBF9, o), baseFill = SaoPalette.alpha(p.dark() ? 0xFF2B3449 : 0xFFE4E5E3, o);
        int stroke = SaoPalette.alpha(p.dark() ? 0xFF8A95AC : p.rule(), o), strap = SaoPalette.alpha(accent, o);
        float t = Math.max(.5F, size * .045F), round = w * .12F;
        s.poly(stroke, x0, seam, x0, y0 + round, x0 + round, y0, x0 + w - round, y0, x0 + w, y0 + round, x0 + w, seam);
        s.poly(lidFill, x0 + t, seam, x0 + t, y0 + round + t * .4F, x0 + round + t * .4F, y0 + t, x0 + w - round - t * .4F, y0 + t, x0 + w - t, y0 + round + t * .4F, x0 + w - t, seam);
        s.fill(x0, seam, x0 + w, y0 + h, stroke);
        s.fill(x0 + t, seam + t, x0 + w - t, y0 + h - t, baseFill);
        s.fill(x0, seam - t / 2, x0 + w, seam + t / 2, stroke);
        float sw = Math.max(1, w * .11F);
        for (float sx : new float[] {x0 + w * .2F, x0 + w * .8F}) { s.fill(sx - sw / 2, y0 + t, sx + sw / 2, y0 + h - t, strap); }
        float lw = w * .16F, lh = h * .28F;
        s.fill(cx - lw / 2, seam - lh * .45F, cx + lw / 2, seam + lh * .55F, strap);
        s.fill(cx - lw * .18F, seam - lh * .05F, cx + lw * .18F, seam + lh * .3F, SaoPalette.alpha(p.dark() ? 0xFF1D2432 : 0xFF3A3A38, o));
        s.fill(x0 + w * .3F, y0 + t * 2, x0 + w * .62F, y0 + t * 2 + Math.max(.5F, t * .8F), SaoPalette.alpha(0xFFFFFFFF, o * (p.dark() ? .35F : .9F)));
    }

    /** A small value chip on the body (the cost line): a recessed plate with an amber tick. */
    public static void chip(SaoSurface s, SaoPalette p, float x, float y, float w, float h) {
        s.fill(x, y, x + w, y + h, p.chip());
        s.fill(x, y, x + 1.5F, y + h, p.amber());
        s.fill(x, y + h - .5F, x + w, y + h, SaoPalette.alpha(p.rule(), .35F));
    }

    public static final int HINT_PAD = 5, HINT_LINE = 13;
    /** Hint card size for the widest line and the line count: {width, height, heading band}. */
    public static int[] hintSize(int widest, int lines) {
        int header = lines > 1 ? HINT_PAD + HINT_LINE + 1 : 0;
        return new int[] {widest + 2 * HINT_PAD, 2 * HINT_PAD + lines * HINT_LINE - 2 + (lines > 1 ? 3 : 0), header};
    }
    /** Top-left corner where vanilla puts a tooltip (right of and above the pointer), flipped and clamped on screen. */
    public static int[] hintPlace(int mouseX, int mouseY, int width, int height, int screenWidth, int screenHeight) {
        int x = mouseX + 12, y = mouseY - 12;
        if (x + width + 4 > screenWidth) { x = Math.max(4, mouseX - 16 - width); }
        if (y + height + 4 > screenHeight) { y = screenHeight - height - 4; }
        return new int[] {Math.max(4, x), Math.max(4, y)};
    }
    /** Hint card (SAO tooltip): pale heading band over the gray body, or one pale plate for a single line. */
    public static void hintCard(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float header) {
        for (int i = 3; i >= 1; i--) { float d = i * 1.1F; s.fill(x - d, y - d + 1, x + w + d, y + h + d, SaoPalette.alpha(p.shadow(), .9F)); }
        if (header > 0 && header < h) {
            s.fill(x, y, x + w, y + header, p.band());
            s.fill(x, y + header, x + w, y + h, p.dark() ? 0xF8283143 : 0xF8CDCECD);
            s.fill(x, y + header, x + w, y + header + 1.2F, SaoPalette.alpha(p.lip(), .8F));
        } else { s.fill(x, y, x + w, y + h, p.band()); }
        s.fill(x, y, x + w, y + .5F, p.edge());
        s.fill(x, y + h - .5F, x + w, y + h, p.dark() ? 0x50000000 : 0x50A0A19A);
    }

    // ---- HUD ----
    /** HUD plate: a band strip with the heading and the translucent body, as the SAO HUD's side plates. */
    public static void hudPlate(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float header) {
        s.fill(x - 1, y, x + w + 1, y + h + 1.2F, 0x18000000);
        s.fill(x, y, x + w, y + header, p.hudBand());
        s.fill(x, y + header, x + w, y + h, p.hudBody());
        s.fill(x, y + header, x + w, y + header + .75F, SaoPalette.alpha(p.rule(), .55F));
        s.fill(x, y, x + 1.5F, y + header, p.amber());
        s.fill(x, y, x + w, y + .5F, SaoPalette.alpha(0xFFFFFFFF, p.dark() ? .2F : .9F));
    }
    public static void hpBar(SaoSurface s, float x, float y, float w, float share, int track) {
        share = Math.max(0, Math.min(1, share));
        s.fill(x, y, x + w, y + 2, track);
        if (share > 0) { s.fill(x, y, x + Math.max(.5F, w * share), y + 2, share > .5F ? HP_GREEN : share > .2F ? HP_YELLOW : HP_RED); }
    }
    /** Notification card (E02 17:40): pale heading band with the title between two diamonds, gray body. */
    public static void notice(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float header, int accent, float opacity) {
        s.fill(x - 1, y - .5F, x + w + 1, y + h + 1.5F, SaoPalette.alpha(0x22000000, opacity));
        s.fill(x, y, x + w, y + header, SaoPalette.alpha(p.band(), opacity));
        s.fill(x, y + header, x + w, y + h, SaoPalette.alpha(p.dark() ? 0xF0283143 : 0xF0CDCECD, opacity));
        s.fill(x, y + header, x + w, y + header + 1.2F, SaoPalette.alpha(p.lip(), opacity * .8F));
        s.fill(x, y + h - 1.5F, x + w, y + h, SaoPalette.alpha(accent | 0xFF000000, opacity * .9F));
        s.fill(x, y, x + w, y + .5F, SaoPalette.alpha(p.edge(), opacity));
    }
    public static void diamond(SaoSurface s, float cx, float cy, float r, int color) { s.poly(color, cx - r, cy, cx, cy - r * .78F, cx + r, cy, cx, cy + r * .78F); }

    // ---- see-through backdrop and live bits ----
    /** Behind a window: a light flat scrim that only fades in. The world stays in view (see-through windows). */
    public static void backdrop(SaoSurface s, SaoPalette p, float w, float h, float opacity) { s.fill(0, 0, w, h, SaoPalette.alpha(p.scrim(), opacity)); }
    /** Fade-in share for a window opened {@code ageMs} ago (backgrounds only fade). */
    public static float fadeIn(long ageMs) { return Math.max(0, Math.min(1, ageMs / 160F)); }
    /** 0..1..0 breathing wave with the given period. */
    public static float pulse(long now, int periodMs) { return .5F - .5F * (float) Math.cos(Math.floorMod(now, (long) periodMs) * 2 * Math.PI / periodMs); }

    /** A HUD chip: recessed plate with a coloured tick, label in HUD ink; {@code flash} 0..1 warms it after a change. Returns its width. */
    public static float hudChip(SaoSurface s, SaoPalette p, float x, float y, String label, int accent, float flash) {
        float w = s.textWidth(label) + 8, h = CHIP_H;
        int plate = p.dark() ? 0x40FFFFFF : 0x8CFFFFFF;
        s.fill(x, y, x + w, y + h, SaoPalette.mix(plate, SaoPalette.alpha(p.amberPale(), 1), Math.max(0, Math.min(1, flash)) * .85F));
        s.fill(x, y, x + 1.5F, y + h, accent | 0xFF000000);
        s.fill(x, y + h - .5F, x + w, y + h, SaoPalette.alpha(p.rule(), .35F));
        s.text(label, x + 5, y + 2, flash > .5F && !p.dark() ? p.ink() : p.hudInk());
        return w;
    }
    public static final int CHIP_H = 11;
    /** A chip with a progress track under its label (room count); {@code share} is the eased fill. */
    public static float progressChip(SaoSurface s, SaoPalette p, float x, float y, float w, String label, float share, int accent) {
        int plate = p.dark() ? 0x40FFFFFF : 0x8CFFFFFF; float h = CHIP_H;
        s.fill(x, y, x + w, y + h, plate);
        s.fill(x, y, x + 1.5F, y + h, accent | 0xFF000000);
        float tx = x + 5 + s.textWidth(label) + 4, tx1 = x + w - 4, ty = y + h / 2F - .5F;
        s.text(label, x + 5, y + 2, p.hudInk());
        if (tx1 - tx > 6) {
            s.fill(tx, ty, tx1, ty + 1.5F, SaoPalette.alpha(p.rule(), .45F));
            s.fill(tx, ty, tx + (tx1 - tx) * Math.max(0, Math.min(1, share)), ty + 1.5F, accent | 0xFF000000);
            s.fill(tx + (tx1 - tx) * Math.max(0, Math.min(1, share)) - .5F, ty - 1, tx + (tx1 - tx) * Math.max(0, Math.min(1, share)) + .5F, ty + 2.5F, p.hudInk());
        }
        return w;
    }
    /** Clock face whose hand turns with the run's seconds. */
    public static void clock(SaoSurface s, SaoPalette p, float cx, float cy, float r, long seconds) {
        ring(s, cx, cy, r, .8F, p.hudInk());
        double a = (seconds % 60) / 60.0 * 2 * Math.PI;
        line(s, cx, cy, cx + (float) Math.sin(a) * (r - 1.2F), cy - (float) Math.cos(a) * (r - 1.2F), .8F, p.amber());
        line(s, cx, cy, cx, cy - r * .5F, .8F, p.hudInk());
    }
    /** Three beads chasing round a ring: a request in flight. */
    public static void spinner(SaoSurface s, int color, float cx, float cy, float r, long now) {
        for (int i = 0; i < 3; i++) {
            double a = now / 140.0 + i * .7; float t = 1 - i * .3F;
            disk(s, cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, 1.2F * t + .3F, SaoPalette.alpha(color, t));
        }
    }
    /** Section label on the body: muted caption with a hairline running to {@code x + w}. */
    public static void section(SaoSurface s, SaoPalette p, String label, float x, float y, float w) {
        s.fill(x, y + 1, x + 1.5F, y + 8, p.amber());
        s.text(label, x + 5, y, p.muted());
        float lx = x + 9 + s.textWidth(label); if (x + w - lx > 4) { s.fill(lx, y + 4, x + w, y + 4.75F, SaoPalette.alpha(p.rule(), .6F)); }
    }
    /** Empty state: a faint chest in a ring, the line under it. */
    public static void empty(SaoSurface s, SaoPalette p, float cx, float cy, String label) {
        ring(s, cx, cy, 15, .75F, SaoPalette.alpha(p.rule(), .7F));
        chest(s, p, cx, cy, 16, p.rule(), .55F);
        s.text(label, Math.round(cx - s.textWidth(label) / 2F), cy + 21, p.muted());
    }
}
