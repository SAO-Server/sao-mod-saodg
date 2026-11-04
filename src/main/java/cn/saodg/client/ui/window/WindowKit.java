package cn.saodg.client.ui.window;

import cn.saodg.client.ui.GuiSurface;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.ui.SaodgTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Parts of the SAO windows, one kit per frame: a see-through sheet, dark plates that turn amber, chips, section heads,
 * cards, gauges, switches and small vector marks. Everything is drawn in GUI units on {@link GuiSurface}; text is
 * {@link cn.saodg.client.ui.type.SaoType}. It takes no input: {@link Board} keeps each native widget under the plate painted for it.
 */
public final class WindowKit {
    public static final int PAD = 10, HEAD = 32, TAIL = 34, BUTTON = 21, CHIP_H = 16, LINE = 13;
    public static final int LARGE_W = 640, TALL_H = 360, SMALL_W = 340;
    public static final int PLATE_INK = 0xFFF4F6F8, PLATE_FADED = 0xB8F4F6F8, AMBER_INK = 0xFF2B2105, AMBER_DOWN = 0xFFCF8E05;
    public static final int GREEN = 0xFF74B818, RED = 0xFFE84F70, GLYPH_DISC = 0xFF565753;

    /** Eased bars keep their shown value between frames; one per window. */
    public static final class Motion {
        private final Map<String, Float> shown = new HashMap<>();
        private final Map<String, List<FormattedCharSequence>> wrapped = new HashMap<>();
        public float ease(String key, float target, boolean still) {
            target = Math.max(0, Math.min(1, target));
            float value = still ? target : shown.getOrDefault(key, 0F); value += (target - value) * .14F;
            if (Math.abs(value - target) < .002F) { value = target; }
            shown.put(key, value); return value;
        }
        List<FormattedCharSequence> wrap(Font font, Component text, int width) {
            if (wrapped.size() > 512) { wrapped.clear(); }
            return wrapped.computeIfAbsent(width + "\u0001" + text.getString(), ignored -> font.split(text, Math.max(8, width)));
        }
    }

    public final GuiGraphics g;
    public final GuiSurface s;
    public final Font font = cn.saodg.client.ui.type.SaoType.body();
    public final SaoPalette p;
    public final boolean dark, still;
    public final long now;
    public final Motion motion;
    public final int sheet, body, shade, card, tile, chip, track, plate;

    public WindowKit(GuiGraphics g, Motion motion) {
        this.g = g; this.motion = motion; s = new GuiSurface(g); p = SaodgTheme.palette(); dark = p.dark();
        still = SaodgTheme.reducedMotion(); now = net.minecraft.Util.getMillis();
        sheet = dark ? 0xE6262C3A : 0xE6F4F6F8; body = dark ? 0xE0222B3C : 0xE0D6D6D6; shade = dark ? 0xC0161C28 : 0xC0B9B9B7;
        card = dark ? 0xF01D2532 : 0xF4F6F7F9; tile = dark ? 0xFF2B3446 : 0xFFF0F1F3; chip = dark ? 0xFF2B3446 : 0xFFE4E4E1;
        track = dark ? 0xFF3C465A : 0xFFC4C5C2; plate = dark ? 0xF04E5155 : 0xF03A3C3F;
    }

    public float seconds() { return (now & 0xFFFFFFFL) / 1000F; }
    public float pulse(float rate) { return still ? 1 : .55F + .45F * (float) Math.sin(seconds() * rate); }
    public static boolean inside(double mx, double my, float x, float y, float w, float h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    // ---- text ----
    public void text(Component value, float x, float y, int ink) { g.drawString(font, value.getVisualOrderText(), x, y, ink, false); }
    public void text(String value, float x, float y, int ink) { if (!value.isEmpty()) { g.drawString(font, value, x, y, ink, false); } }
    public void text(FormattedCharSequence value, float x, float y, int ink) { g.drawString(font, value, x, y, ink, false); }
    public int width(Component value) { return font.width(value); }
    public int width(String value) { return font.width(value); }
    public int titleWidth(Component value) { return cn.saodg.client.ui.type.SaoType.title().width(value); }
    /** One line that keeps every word: a line wider than {@code room} is drawn smaller rather than cut. */
    public void fit(String value, float x, float y, float room, int ink) {
        int w = font.width(value);
        if (w <= room || w == 0) { text(value, x, y, ink); return; }
        float k = Math.max(.5F, room / w);
        g.pose().pushPose(); g.pose().translate(x, y + (1 - k) * 4, 0); g.pose().scale(k, k, 1);
        text(value, 0, 0, ink); g.pose().popPose();
    }
    public static int mid(float y, float h) { return Math.round(y + (h - 8) / 2F); }
    public List<FormattedCharSequence> wrap(Component value, float width) { return motion.wrap(font, value, Math.round(width)); }
    /** Wrapped lines from {@code y}; returns the height used. */
    public float lines(Component value, float x, float y, float width, int ink) {
        var lines = wrap(value, width); float at = y;
        for (var line : lines) { text(line, x, at, ink); at += LINE; }
        return at - y;
    }
    /** Short facts on their own line, a small amber diamond before each; returns the height used. */
    public float fact(Component value, float x, float y, float width, int ink) {
        SaoPainter.diamond(s, x + 2.5F, y + 3.5F, 2.2F, p.amber());
        return lines(value, x + 8, y, width - 8, ink);
    }
    private static final Pattern SENTENCE = Pattern.compile("(?<=[。！？])\\s*|[；;]\\s*");
    /** A long line split at its own sentence marks. Every word stays; only a trailing ； goes with the split. */
    public static List<String> sentences(String text) {
        var out = new ArrayList<String>();
        for (String part : SENTENCE.split(text.strip())) { if (!part.isBlank()) { out.add(part.strip()); } }
        if (out.isEmpty()) { out.add(text); } return out;
    }
    private static final Pattern FACT_SEP = Pattern.compile("\\s+[·・]\\s+|[；;]\\s*");
    /** Short facts on one line, split at the line's own separators. */
    public static List<String> parts(String line) {
        var out = new ArrayList<String>();
        for (String part : FACT_SEP.split(line.strip())) {
            String value = part.strip(); while (value.endsWith("。") || value.endsWith(".")) { value = value.substring(0, value.length() - 1); }
            if (!value.isEmpty()) { out.add(value); }
        }
        return out;
    }
    public static boolean shortPart(String value) {
        int weight = 0; for (int i = 0; i < value.length(); i++) { weight += value.charAt(i) > 0x2E80 ? 2 : 1; } return weight <= 30;
    }

    // ---- window ----
    /** Sheet, recessed body and footer; the world stays in view behind them. Nothing here moves. */
    public void window(float x, float y, float w, float h, float head, float tail) {
        s.fill(x - 1.2F, y - .6F, x + w + 1.2F, y + h + 2, 0x18202422);
        s.fill(x, y, x + w, y + h, sheet);
        float top = y + head, bottom = y + h - tail;
        if (bottom > top) {
            s.fill(x, top, x + w, bottom, body);
            for (int i = 0; i < 6; i++) { float t = i / 6F; s.fill(x, top + 4.5F * t, x + w, top + 4.5F * (t + 1F / 6), SaoPalette.alpha(shade, .62F * (1 - t) * (1 - t))); }
            s.fill(x, bottom - .5F, x + w, bottom, dark ? 0x30FFFFFF : 0x70FFFFFF);
        }
        s.fill(x, y, x + w, y + .5F, dark ? 0x40FFFFFF : 0x90FFFFFF);
    }
    public void title(String icon, Component title, float x, float y, float head) {
        badge(icon, x + 7, y + head / 2F, 7, false);
        g.drawString(cn.saodg.client.ui.type.SaoType.title(), title.getVisualOrderText(), x + 19, mid(y, head), p.title(), false);
    }
    public void scrollbar(float x, float top, float bottom, float offset, float content) {
        float view = bottom - top; if (content <= view + .5F) { return; }
        float h = Math.max(12, view * view / content), at = top + (view - h) * offset / (content - view);
        s.fill(x, top, x + 1.5F, bottom, SaoPalette.alpha(p.rule(), .3F));
        s.fill(x, at, x + 1.5F, at + h, p.amber());
    }

    // ---- controls ----
    /** Dark plate at rest, amber lit, faded disabled. Icon and caption sit centred as one group. */
    public void plate(Component label, String icon, float x, float y, float w, float h, boolean lit, boolean enabled, boolean down) {
        if (down && lit) { s.fill(x, y, x + w, y + h, AMBER_DOWN); }
        else if (lit) { s.fill(x, y, x + w, y + h, p.amber()); }
        else { s.fill(x, y, x + w, y + h, enabled ? plate : SaoPalette.alpha(plate, .7F)); }
        int ink = lit ? AMBER_INK : enabled ? PLATE_INK : PLATE_FADED;
        float r = icon == null ? 0 : Math.min(6.2F, h * .3F), words = font.width(label), group = words + (icon == null ? 0 : 2 * r + 4), gx = x + Math.max(3, (w - group) / 2);
        if (icon != null) { badge(icon, gx + r, y + h / 2, r, lit); gx += 2 * r + 4; }
        fit(label.getString(), gx, mid(y, h), x + w - gx - 3, ink);
    }
    public int plateWidth(Component label, String icon) { return (int) Math.ceil(font.width(label) + (icon == null ? 20 : 34)); }
    public float chip(String value, float x, float y, int fill, int ink) {
        float w = chipWidth(value);
        s.fill(x + 1, y, x + w - 1, y + CHIP_H, fill); s.fill(x, y + 1, x + w, y + CHIP_H - 1, fill);
        text(value, x + 5, mid(y, CHIP_H), ink); return w;
    }
    public float chipWidth(String value) { return font.width(value) + 10; }
    /** Chips that wrap at {@code width}; returns the height used. */
    public float chips(List<String> values, float x, float y, float width, int ink) {
        float at = 0, row = 0;
        for (String value : values) {
            float w = chipWidth(value); if (at > 0 && at + w > width) { at = 0; row += CHIP_H + 3; }
            chip(value, x + at, y + row, chip, ink); at += w + 3;
        }
        return row + CHIP_H;
    }
    public float chipsHeight(List<String> values, float width) {
        float at = 0, row = 0;
        for (String value : values) { float w = chipWidth(value); if (at > 0 && at + w > width) { at = 0; row += CHIP_H + 3; } at += w + 3; }
        return row + CHIP_H;
    }
    /** Section label: an amber tab, the label, a hairline to the edge. Fifteen units tall. */
    public void section(String label, float x, float y, float w) {
        s.fill(x, y + 3, x + 2.2F, y + 12, p.amber());
        text(label, x + 7, mid(y, 15), p.ink());
        float tx = x + 13 + font.width(label); if (tx < x + w) { s.fill(tx, y + 7.5F, x + w, y + 8.1F, p.rule()); }
    }
    /** An amber stripe beside what the page wants read: warnings, help. */
    public float stripe(Component value, float x, float y, float width, int ink) {
        var lines = wrap(value, width - 8); float h = lines.size() * LINE + 3;
        s.fill(x, y, x + 2.2F, y + h, p.amber());
        float at = y + 2; for (var line : lines) { text(line, x + 8, at, ink); at += LINE; }
        return h;
    }
    public void card(float x, float y, float w, float h) {
        s.fill(x, y, x + w, y + h, card);
        s.fill(x, y, x + w, y + .6F, dark ? 0x30FFFFFF : 0xFFFFFFFF);
        s.fill(x, y + h - .6F, x + w, y + h, dark ? 0x30808B8B : 0x40808B8B);
    }
    /** A live bar. The rim sweeps while it rises. */
    public void gauge(String key, float x, float y, float w, float h, float ratio, int color) {
        float value = motion.ease(key, ratio, still); ratio = Math.max(0, Math.min(1, ratio));
        s.fill(x, y, x + w, y + h, track); if (value > 0) { s.fill(x, y, x + w * value, y + h, color); }
        if (value < ratio - .002F) { float at = x + w * value; s.fill(Math.max(x, at - 2), y, at, y + h, 0xFFFFE9B0); }
    }
    /** On/off switch whose right edge is {@code right}: knob right on amber with a tick; hollow with a bar when off. */
    public void toggle(float right, float cy, boolean on, boolean hot, boolean enabled) {
        float w = 30, h = 15, x = right - w, y = cy - h / 2, r = h / 2, o = enabled ? 1 : .45F;
        pill(x, y, w, h, SaoPalette.alpha(on ? p.amber() : hot ? 0xFF8E8F8C : 0xFFA9AAA7, o));
        if (!on) { pill(x + 1.2F, y + 1.2F, w - 2.4F, h - 2.4F, SaoPalette.alpha(dark ? 0xFF2B3446 : 0xFFEEEEEB, o)); }
        float kx = on ? x + w - r : x + r;
        SaoPainter.disk(s, kx, cy, r - 1.6F, SaoPalette.alpha(on ? 0xFFFFFFFF : hot ? 0xFF6D6E6B : 0xFF8A8B88, o));
        int mark = SaoPalette.alpha(on ? 0xFFB7810F : 0xFFFFFFFF, o);
        if (on) { stroke(kx - 2.4F, cy + .1F, kx - .7F, cy + 1.8F, 1.3F, mark); stroke(kx - .7F, cy + 1.8F, kx + 2.6F, cy - 1.8F, 1.3F, mark); }
        else { s.fill(kx - 2.2F, cy - .65F, kx + 2.2F, cy + .65F, mark); }
    }
    public void slider(float x0, float x1, float cy, float value, boolean hot, boolean enabled) {
        float o = enabled ? 1 : .45F, k = x0 + (x1 - x0) * Math.max(0, Math.min(1, value));
        s.fill(x0, cy - 1.5F, x1, cy + 1.5F, SaoPalette.alpha(track, o));
        if (k > x0) { s.fill(x0, cy - 1.5F, k, cy + 1.5F, SaoPalette.alpha(p.amber(), o)); }
        SaoPainter.disk(s, k, cy, hot ? 5.2F : 4.6F, SaoPalette.alpha(p.amber(), o));
        SaoPainter.disk(s, k, cy, hot ? 2.4F : 2, SaoPalette.alpha(0xFFFFFFFF, o));
    }
    /** A form row; hover lights an amber stripe on its left edge. */
    public void row(float x, float y, float w, float h, boolean hot, boolean enabled) {
        s.fill(x, y, x + w, y + h, enabled ? SaoPalette.alpha(card, .8F) : SaoPalette.alpha(card, .45F));
        if (hot && enabled) { s.fill(x, y + 2, x + 2.2F, y + h - 2, p.amber()); }
    }
    /** A value well: stays dark in both themes so the host's own field colours read. */
    public void well(float x, float y, float w, float h, boolean focused, boolean enabled) {
        s.fill(x, y, x + w, y + h, enabled ? 0xF01D2532 : 0x901D2532);
        SaoPainter.outline(s, x, y, w, h, focused ? 1 : .6F, focused ? p.amber() : SaoPalette.alpha(p.rule(), .8F));
    }
    private void pill(float x, float y, float w, float h, int color) {
        float r = h / 2; s.fill(x + r, y, x + w - r, y + h, color);
        SaoPainter.disk(s, x + r, y + r, r, color); SaoPainter.disk(s, x + w - r, y + r, r, color);
    }
    public void stroke(float ax, float ay, float bx, float by, float w, int color) {
        float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy); if (len < .01F) { return; }
        float nx = -dy / len * w / 2, ny = dx / len * w / 2;
        s.poly(color, ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny);
    }

    // ---- marks ----
    /** White glyph on a dark disc in both themes; amber glyph on a white disc when its plate is lit. */
    public void badge(String kind, float cx, float cy, float r, boolean lit) {
        SaoPainter.disk(s, cx, cy, r, lit ? 0xFFFFFFFF : GLYPH_DISC);
        icon(kind, cx, cy, r * .66F, lit ? p.amber() : 0xFFFFFFFF);
    }
    /** A mark in a square of half-size {@code r}, drawn on a 20-unit grid. */
    public void icon(String kind, float cx, float cy, float r, int ink) {
        float u = r / 10;
        switch (kind) {
            case "team" -> {
                SaoPainter.disk(s, cx, cy - 4 * u, 3.6F * u, ink); box(cx, cy, u, -7, 1, 7, 8, ink);
                SaoPainter.disk(s, cx - 7 * u, cy - 2.5F * u, 2.6F * u, ink); box(cx, cy, u, -10, 2, -8, 8, ink);
                SaoPainter.disk(s, cx + 7 * u, cy - 2.5F * u, 2.6F * u, ink); box(cx, cy, u, 8, 2, 10, 8, ink);
            }
            case "map" -> { box(cx, cy, u, -9, -8, -3, 8, ink); box(cx, cy, u, -2, -8, 3, 8, ink); box(cx, cy, u, 4, -8, 9, 8, ink); }
            case "claim" -> {
                box(cx, cy, u, -9, -2, 9, 8, ink); box(cx, cy, u, -9, -8, 9, -4, ink);
                box(cx, cy, u, -2, -5, 2, 2, ink);
            }
            case "guide" -> { s.poly(ink, cx - 10 * u, cy - 7 * u, cx - u, cy - 4 * u, cx - u, cy + 9 * u, cx - 10 * u, cy + 6 * u); s.poly(ink, cx + u, cy - 4 * u, cx + 10 * u, cy - 7 * u, cx + 10 * u, cy + 6 * u, cx + u, cy + 9 * u); }
            case "inspect" -> { SaoPainter.disk(s, cx, cy - 7 * u, 2.2F * u, ink); box(cx, cy, u, -2, -3, 2, 9, ink); }
            case "home" -> s.poly(ink, cx - 9 * u, cy, cx, cy - 9 * u, cx + 9 * u, cy, cx + 7 * u, cy, cx + 7 * u, cy + 9 * u, cx - 7 * u, cy + 9 * u, cx - 7 * u, cy);
            case "report" -> { SaoPainter.outline(s, cx - 7 * u, cy - 9 * u, 14 * u, 18 * u, 2 * u, ink); box(cx, cy, u, -4, -5, 4, -3, ink); box(cx, cy, u, -4, -1, 4, 1, ink); box(cx, cy, u, -4, 3, 1, 5, ink); }
            case "refresh" -> { SaoPainter.ring(s, cx, cy, 7 * u, 3 * u, ink); s.poly(ink, cx + 2 * u, cy - 9 * u, cx + 10 * u, cy - 9 * u, cx + 10 * u, cy - u); }
            case "hud" -> { box(cx, cy, u, -10, -7, 10, -3, ink); box(cx, cy, u, -10, 0, -5, 7, ink); box(cx, cy, u, -2, 0, 3, 7, ink); box(cx, cy, u, 6, 0, 10, 7, ink); }
            case "settings" -> { for (int i = 0; i < 3; i++) { box(cx, cy, u, -8, -7 + i * 6, 8, -5 + i * 6, ink); SaoPainter.disk(s, cx + (-4 + i * 4) * u, cy + (-6 + i * 6) * u, 2.6F * u, ink); } }
            case "confirm" -> { stroke(cx - 7 * u, cy, cx - 2 * u, cy + 6 * u, 3 * u, ink); stroke(cx - 2 * u, cy + 6 * u, cx + 8 * u, cy - 6 * u, 3 * u, ink); }
            case "next" -> chevron(cx, cy, u, 1, ink);
            case "previous", "back" -> chevron(cx, cy, u, -1, ink);
            case "add" -> { box(cx, cy, u, -8, -1.5F, 8, 1.5F, ink); box(cx, cy, u, -1.5F, -8, 1.5F, 8, ink); }
            case "remove" -> { stroke(cx - 6 * u, cy - 6 * u, cx + 6 * u, cy + 6 * u, 3 * u, ink); stroke(cx - 6 * u, cy + 6 * u, cx + 6 * u, cy - 6 * u, 3 * u, ink); }
            case "exit" -> { s.poly(ink, cx, cy - 10 * u, cx + 8 * u, cy, cx, cy + 10 * u, cx - 8 * u, cy); }
            case "boss" -> { s.poly(ink, cx - 9 * u, cy - 7 * u, cx - 4 * u, cy - 3 * u, cx, cy - 9 * u, cx + 4 * u, cy - 3 * u, cx + 9 * u, cy - 7 * u, cx + 7 * u, cy + 6 * u, cx - 7 * u, cy + 6 * u); box(cx, cy, u, -6, 8, 6, 10, ink); }
            case "clue" -> { SaoPainter.outline(s, cx - 8 * u, cy - 9 * u, 16 * u, 18 * u, 2 * u, ink); box(cx, cy, u, -4, -5, 4, -3, ink); box(cx, cy, u, -4, 0, 4, 2, ink); }
            case "lock" -> { box(cx, cy, u, -6, -1, 6, 8, ink); SaoPainter.ring(s, cx, cy - 3 * u, 4.4F * u, 1.8F * u, ink); }
            default -> SaoPainter.disk(s, cx, cy, 3 * u, ink);
        }
    }
    private void box(float cx, float cy, float u, float x0, float y0, float x1, float y1, int ink) { s.fill(cx + x0 * u, cy + y0 * u, cx + x1 * u, cy + y1 * u, ink); }
    private void chevron(float cx, float cy, float u, int side, int ink) {
        stroke(cx - 3 * u * side, cy - 7 * u, cx + 4 * u * side, cy, 3.4F * u, ink);
        stroke(cx + 4 * u * side, cy, cx - 3 * u * side, cy + 7 * u, 3.4F * u, ink);
    }
    public void flush() { s.flush(); }
}
