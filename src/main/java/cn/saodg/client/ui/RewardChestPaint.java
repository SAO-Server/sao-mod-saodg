package cn.saodg.client.ui;

import java.util.List;

/** The reward chest window's SAO parts (地牢奖励箱: offer tabs, tier cards, preview, claim). Pure, shared with the preview sheets. */
public final class RewardChestPaint {
    private RewardChestPaint() {}
    public static final int HEADER = 30, FOOTER = 66;

    public static void window(SaoSurface s, SaoPalette p, float x, float y, float w, float h) { SaoPainter.window(s, p, x, y, w, h, HEADER, FOOTER); }

    /** "选择宝箱档位" between two diamonds. */
    public static void subtitle(SaoSurface s, SaoPalette p, String text, float cx, float y) {
        float w = s.textWidth(text); s.text(text, Math.round(cx - w / 2), y, p.muted());
        SaoPainter.diamond(s, cx - w / 2 - 7, y + 3.5F, 2.4F, p.amber()); SaoPainter.diamond(s, cx + w / 2 + 7, y + 3.5F, 2.4F, p.amber());
    }

    public static void section(SaoSurface s, SaoPalette p, String label, float x, float y, float w) { SaoPainter.section(s, p, label, x, y, w); }

    /** Cost, XP and Kol as a centred row of chips (the old " · " line). */
    public static void summary(SaoSurface s, SaoPalette p, List<String> chips, float cx, float y) {
        float total = -4; for (String c : chips) { total += s.textWidth(c) + 12 + 4; }
        float x = Math.round(cx - total / 2);
        for (String c : chips) {
            float w = s.textWidth(c) + 12; SaoPainter.chip(s, p, x, y, w, 13);
            s.text(c, x + 7, y + 3, p.text(0xD8BE86)); x += w + 4;
        }
    }

    /** The screen's notice lines in the footer; a spinner runs beside them while a request is in flight. */
    public static void notice(SaoSurface s, SaoPalette p, List<String> lines, float cx, float y, boolean pending, long now) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i); float w = s.textWidth(line), x = Math.round(cx - w / 2);
            s.text(line, x, y + i * 10, p.text(0xE7CA80));
            if (i == 0 && pending) { SaoPainter.spinner(s, p.amber(), x - 8, y + 3.5F, 3, now); }
        }
    }

    /** The armed claim row (second press opens): a breathing amber halo. */
    public static void confirmHalo(SaoSurface s, SaoPalette p, float x, float y, float w, float h, long now) {
        float t = SaoPainter.pulse(now, 1000), d = 1 + t * 1.5F;
        SaoPainter.outline(s, x - d, y - d, w + 2 * d, h + 2 * d, .75F, SaoPalette.alpha(p.amber(), .8F - .55F * t));
    }
}
