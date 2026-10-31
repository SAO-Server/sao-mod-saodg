package cn.saodg.client.ui;

import cn.saodg.domain.puzzle.DeltaStarWiring;
import cn.saodg.domain.puzzle.PuzzleProgress;

import java.util.Arrays;

/**
 * The room tab's puzzle boards as SAO tiles: the light board, the three seals, the star-delta terminal board and the
 * balance / flow readouts. Each board sits on the HUD map tile's plate (body, thin rule edge, amber corner ticks);
 * wires and beams are crisp lines in the sheet's state colours (amber while open, green when solved, the sheet's red
 * when it shorted). Pure: the client draws it on GuiSurface, the preview sheets on Java2D.
 */
public final class PuzzleBoardPainter {
    private PuzzleBoardPainter() {}

    /** Wire / beam state colours. */
    public static int pending(SaoPalette p) { return p.amber(); }
    public static int solved(SaoPalette p) { return SaoPainter.HP_GREEN; }
    public static int failed(SaoPalette p) { return p.no(); }

    /** The board's plate: the HUD map tile's frame on the window body. */
    public static void plate(SaoSurface s, SaoPalette p, float x, float y, float w, float h, long now) {
        s.fill(x - 1, y, x + w + 1, y + h + 1.2F, 0x18000000);
        s.fill(x, y, x + w, y + h, p.chip());
        SaoPainter.outline(s, x, y, w, h, .5F, SaoPalette.alpha(p.rule(), .7F));
        int tick = SaoPalette.alpha(p.amber(), .7F + .3F * SaoPainter.pulse(now, 2400));
        s.fill(x, y, x + 6, y + 1, tick); s.fill(x, y, x + 1, y + 6, tick);
        s.fill(x + w - 6, y + h - 1, x + w, y + h, tick); s.fill(x + w - 1, y + h - 6, x + w, y + h, tick);
    }

    // ---- star-delta terminal board ----
    public static final int WIRING_H = 137;
    /** 0 open, 1 solved, 2 shorted. */
    public static int[][] wiringPoints(float x, float y, float width) {
        int gap = (int) Math.max(24, Math.min(42, (width - 24) / 2)), x0 = Math.round(x), y0 = Math.round(y);
        // Top U1/V1/W1; bottom W2/U2/V2 follows the physical terminal board; STAR under them.
        return new int[][] {{x0 + 12, y0 + 16}, {x0 + 12 + gap, y0 + 16}, {x0 + 12 + 2 * gap, y0 + 16},
                {x0 + 12 + gap, y0 + 70}, {x0 + 12 + 2 * gap, y0 + 70}, {x0 + 12, y0 + 70}, {x0 + 12 + gap, y0 + 113}};
    }
    public static void wiring(SaoSurface s, SaoPalette p, float x, float y, float width, int[] controls, int state, long now) {
        if (controls.length != 3 || Arrays.stream(controls).anyMatch(v -> v < 0 || v > 3)) { return; }
        plate(s, p, x, y, width, WIRING_H, now);
        int[][] points = wiringPoints(x, y, width);
        int wire = state == 2 ? failed(p) : state == 1 ? solved(p) : pending(p);
        for (var bridge : DeltaStarWiring.bridges(Arrays.stream(controls).boxed().toList())) {
            var a = points[bridge.from().ordinal()]; var b = points[bridge.to().ordinal()];
            SaoPainter.line(s, a[0] + .5F, a[1] + .5F, b[0] + .5F, b[1] + .5F, 2.4F, SaoPalette.alpha(wire, .25F));
            SaoPainter.line(s, a[0] + .5F, a[1] + .5F, b[0] + .5F, b[1] + .5F, 1.1F, wire);
        }
        for (var terminal : DeltaStarWiring.Terminal.values()) {
            var at = points[terminal.ordinal()]; float cx = at[0] + .5F, cy = at[1] + .5F;
            if (terminal == DeltaStarWiring.Terminal.STAR) {
                SaoPainter.diamond(s, cx, cy, 5, p.amber());
                SaoPainter.diamond(s, cx, cy, 2.2F, p.onAmber());
            } else {
                SaoPainter.disk(s, cx, cy, 3.6F, p.row());
                SaoPainter.ring(s, cx, cy, 3.6F, .8F, p.dark() ? 0xFF8A95AC : p.rule());
                SaoPainter.disk(s, cx, cy, 1.3F, wire);
            }
            String name = terminal.name();
            s.text(name, cx - s.textWidth(name) / 2F, cy + 6.5F, p.muted());
        }
    }
    // ---- light board ----
    /** The 7x7 light board at {@code cell}: source, three mirrors drawn at their angle, the goal, and the beam. */
    public static void light(SaoSurface s, SaoPalette p, float bx, float by, float cell, int[] mirrors, long now) {
        if (mirrors.length != 3 || Arrays.stream(mirrors).anyMatch(v -> v < 0 || v > 1)) { return; }
        var trace = PuzzleProgress.beamTrace(mirrors);
        float size = cell * 7; plate(s, p, bx, by, size, size, now);
        int dot = SaoPalette.alpha(p.rule(), .45F);
        for (int gx = -1; gx <= 3; gx++) { for (int gz = -1; gz <= 3; gz++) {
            float cx = bx + (gx + 2.5F) * cell, cz = by + (gz + 2.5F) * cell; s.fill(cx - .5F, cz - .5F, cx + .5F, cz + .5F, dot);
        } }
        int beam = trace.connected() ? solved(p) : p.ok();
        for (int i = 1; i < trace.points().size(); i++) {
            var a = trace.points().get(i - 1); var b = trace.points().get(i);
            float ax = bx + (a.x() + 2.5F) * cell, ay = by + (a.z() + 2.5F) * cell, x1 = bx + (b.x() + 2.5F) * cell, y1 = by + (b.z() + 2.5F) * cell;
            SaoPainter.line(s, ax, ay, x1, y1, Math.max(2.4F, cell * .22F), SaoPalette.alpha(beam, .22F));
            SaoPainter.line(s, ax, ay, x1, y1, 1.1F, beam);
        }
        int[][] nodes = {{0, 2}, {0, 0}, {2, 0}, {-1, 2}, {2, 2}};
        float r = Math.max(3.5F, Math.min(7.5F, cell * .42F));
        for (int i = 0; i < nodes.length; i++) {
            float cx = bx + (nodes[i][0] + 2.5F) * cell, cy = by + (nodes[i][1] + 2.5F) * cell;
            if (i == 3) { SaoPainter.disk(s, cx, cy, r * .8F, p.ok()); SaoPainter.ring(s, cx, cy, r * .8F + 1.4F, .6F, SaoPalette.alpha(p.ok(), .6F)); continue; }
            if (i == 4) {
                int goal = trace.connected() ? solved(p) : p.amber(); float glow = trace.connected() ? SaoPainter.pulse(now, 1200) : 0;
                SaoPainter.diamond(s, cx, cy, r * (1.05F + .15F * glow), goal); SaoPainter.diamond(s, cx, cy, r * .45F, p.onAmber()); continue;
            }
            // A mirror tile: the row plate with the mirror drawn at its angle (0 turns the beam up, 1 down).
            s.fill(cx - r, cy - r, cx + r, cy + r, p.row());
            SaoPainter.outline(s, cx - r, cy - r, 2 * r, 2 * r, .5F, SaoPalette.alpha(p.rule(), .8F));
            float m = r * .72F;
            if (mirrors[i] == 0) { SaoPainter.line(s, cx - m, cy + m, cx + m, cy - m, 1.4F, p.ink()); }
            else { SaoPainter.line(s, cx - m, cy - m, cx + m, cy + m, 1.4F, p.ink()); }
            String n = Integer.toString(i + 1);
            if (cell >= 12) { s.text(n, cx + r + 1.5F, cy - r - 1, p.muted()); }
        }
    }

    // ---- seals ----
    public static final int SEAL = 34, SEAL_PITCH = 44;
    /** Seal accents (the in-world colours: red, green, blue terracotta). */
    public static final int[] SEAL_ACCENTS = {0xFF9F4C50, 0xFF346F53, 0xFF426CA0};
    public static void seals(SaoSurface s, SaoPalette p, float x, float y, boolean[] active, long now) {
        for (int i = 0; i < 3; i++) {
            float bx = x + i * SEAL_PITCH; boolean lit = i < active.length && active[i];
            s.fill(bx - .5F, y + .5F, bx + SEAL + .5F, y + SEAL + 1.5F, 0x18000000);
            s.fill(bx, y, bx + SEAL, y + SEAL, lit ? p.amber() : p.row());
            if (!lit) {
                SaoPainter.outline(s, bx, y, SEAL, SEAL, .5F, SaoPalette.alpha(p.rule(), .5F));
                s.fill(bx, y + SEAL - 3, bx + SEAL, y + SEAL, SEAL_ACCENTS[i]);
            } else {
                float glow = SaoPainter.pulse(now + i * 300L, 1400);
                SaoPainter.outline(s, bx - 1 - glow, y - 1 - glow, SEAL + 2 + 2 * glow, SEAL + 2 + 2 * glow, .6F, SaoPalette.alpha(p.amber(), .7F - .4F * glow));
            }
            SaoPainter.diamond(s, bx + SEAL / 2F, y + 11, 3, lit ? p.onAmber() : SEAL_ACCENTS[i]);
            String n = Integer.toString(i + 1);
            s.text(n, bx + (SEAL - s.textWidth(n)) / 2F, y + 17, lit ? p.onAmber() : p.ink());
        }
    }

    // ---- balance / flow readout ----
    public static final int CELL_W = 26, CELL_H = 14;
    /**
     * Current against target, one column per value: the two rows of value cells under their labels; a column whose
     * value meets its target turns green. Returns the height used.
     */
    public static int compare(SaoSurface s, SaoPalette p, float x, float y, float width, String currentLabel, String targetLabel, int[] values, int[] targets) {
        float labelW = Math.min(width * .4F, Math.max(s.textWidth(currentLabel), s.textWidth(targetLabel)) + 6);
        int n = Math.max(values.length, targets.length); if (n == 0) { return 0; }
        float cellW = Math.max(16, Math.min(CELL_W, (width - labelW - 2 * (n - 1)) / n));
        SaoPainter.line(s, currentLabel, x, y + 3, labelW - 4, p.muted());
        SaoPainter.line(s, targetLabel, x, y + CELL_H + 6, labelW - 4, p.muted());
        for (int i = 0; i < n; i++) {
            float cx = x + labelW + i * (cellW + 2);
            boolean has = i < values.length && i < targets.length, met = has && values[i] == targets[i];
            int accent = met ? solved(p) : p.amber();
            cell(s, p, cx, y, cellW, i < values.length ? Integer.toString(values[i]) : "", accent, true);
            cell(s, p, cx, y + CELL_H + 3, cellW, i < targets.length ? Integer.toString(targets[i]) : "", accent, false);
        }
        return 2 * CELL_H + 3;
    }
    /** The settings row: one value chip per control. Returns the width used. */
    public static float chips(SaoSurface s, SaoPalette p, float x, float y, float width, int[] values) {
        int n = values.length; if (n == 0) { return 0; }
        float cellW = Math.max(16, Math.min(CELL_W, (width - 2 * (n - 1)) / n));
        for (int i = 0; i < n; i++) { cell(s, p, x + i * (cellW + 2), y, cellW, Integer.toString(values[i]), p.amber(), true); }
        return n * cellW + 2 * (n - 1);
    }
    private static void cell(SaoSurface s, SaoPalette p, float x, float y, float w, String value, int accent, boolean strong) {
        s.fill(x, y, x + w, y + CELL_H, strong ? p.row() : p.chip());
        s.fill(x, y + CELL_H - 1.2F, x + w, y + CELL_H, accent);
        if (!strong) { SaoPainter.outline(s, x, y, w, CELL_H, .5F, SaoPalette.alpha(p.rule(), .4F)); }
        String v = SaoPainter.fit(s, value, w - 2);
        s.text(v, x + (w - s.textWidth(v)) / 2F, y + 3, strong ? p.ink() : p.muted());
    }
}
