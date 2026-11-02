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
    public static final int WIRING_H = 142;
    /** The board's own words: the star point's name and the three stages (Y, motor, delta). */
    public record WiringLabels(String star, String y, String motor, String delta) {
        public static final WiringLabels PLAIN = new WiringLabels("STAR", "Y", "M", "D");
    }
    /**
     * Terminals spread across the whole plate: U1 / V1 / W1 on top, W2 / U2 / V2 under them (the physical terminal
     * board), the star point centred under the middle column. Columns sit at 1/6, 1/2 and 5/6 of the plate.
     */
    public static int[][] wiringPoints(float x, float y, float width) {
        int x0 = Math.round(x + width / 6F), x1 = Math.round(x + width / 2F), x2 = Math.round(x + width * 5 / 6F), top = Math.round(y + 44), low = Math.round(y + 92);
        return new int[][] {{x0, top}, {x1, top}, {x2, top}, {x1, low}, {x2, low}, {x0, low}, {x1, Math.round(y + 124)}};
    }
    /**
     * Where a terminal's name goes so no wire can touch it: wires only run from the lower ends (U2 / V2 / W2) up to
     * the top row or down to the star, so top names sit above their terminal, lower names below and outward, and the
     * star's name under the star.
     */
    public static float[] wiringLabel(DeltaStarWiring.Terminal terminal, int[][] points, int textWidth) {
        var at = points[terminal.ordinal()]; float cx = at[0] + .5F, cy = at[1] + .5F;
        return switch (terminal) {
            case U1, V1, W1 -> new float[] {cx - textWidth / 2F, cy - 15, cx + textWidth / 2F, cy - 7};
            case W2, U2 -> new float[] {cx - 7 - textWidth, cy + 3, cx - 7, cy + 11};
            case V2 -> new float[] {cx + 7, cy + 3, cx + 7 + textWidth, cy + 11};
            case STAR -> new float[] {cx - textWidth / 2F, cy + 8, cx + textWidth / 2F, cy + 16};
        };
    }
    /** Back-compatible: no stage strip names. */
    public static void wiring(SaoSurface s, SaoPalette p, float x, float y, float width, int[] controls, int state, long now) {
        wiring(s, p, x, y, width, controls, state, state == 1 ? 1 : 0, WiringLabels.PLAIN, now);
    }
    /**
     * {@code state}: 0 open, 1 solved, 2 shorted. {@code stage}: 0 wiring Y, 1 Y done, 2 motor running (wiring delta),
     * 3 delta done. The stage strip on the plate reads Y → motor → delta: done stages green with a tick, the current one
     * amber (red when it shorted), later ones quiet.
     */
    public static void wiring(SaoSurface s, SaoPalette p, float x, float y, float width, int[] controls, int state, int stage, WiringLabels labels, long now) {
        wiring(s, p, x, y, width, controls, state, stage, labels, now, false);
    }
    /** Current interlocked KM1/KMY/KMD console: each value is an open/closed contactor, not a terminal selection. */
    public static void contactorWiring(SaoSurface s, SaoPalette p, float x, float y, float width, int[] controls, int state, int stage, WiringLabels labels, long now) {
        wiring(s, p, x, y, width, controls, state, stage, labels, now, true);
    }
    private static void wiring(SaoSurface s, SaoPalette p, float x, float y, float width, int[] controls, int state, int stage, WiringLabels labels, long now, boolean contactors) {
        if (controls.length != 3 || Arrays.stream(controls).anyMatch(v -> v < 0 || v > (contactors ? 1 : 3))) { return; }
        if (contactors && controls[1] == 1 && controls[2] == 1) { return; }
        plate(s, p, x, y, width, WIRING_H, now);
        stages(s, p, x + 8, y + 7, new String[] {labels.y(), labels.motor(), labels.delta()}, stage, state == 2);
        int[][] points = wiringPoints(x, y, width);
        int wire = state == 2 ? failed(p) : state == 1 ? solved(p) : pending(p);
        var values = Arrays.stream(controls).boxed().toList();
        for (var bridge : contactors ? DeltaStarWiring.contactorBridges(values) : DeltaStarWiring.bridges(values)) {
            var a = points[bridge.from().ordinal()]; var b = points[bridge.to().ordinal()];
            SaoPainter.line(s, a[0] + .5F, a[1] + .5F, b[0] + .5F, b[1] + .5F, 2.4F, SaoPalette.alpha(wire, .25F));
            SaoPainter.line(s, a[0] + .5F, a[1] + .5F, b[0] + .5F, b[1] + .5F, 1.1F, wire);
        }
        for (var terminal : DeltaStarWiring.Terminal.values()) {
            var at = points[terminal.ordinal()]; float cx = at[0] + .5F, cy = at[1] + .5F;
            String name = terminal == DeltaStarWiring.Terminal.STAR ? labels.star() : terminal.name();
            if (terminal == DeltaStarWiring.Terminal.STAR) {
                // The star point: a ring and a diamond, so the shared node reads at a glance.
                float glow = SaoPainter.pulse(now, 1800);
                SaoPainter.ring(s, cx, cy, 6.5F + glow * .8F, .7F, SaoPalette.alpha(p.amber(), .45F + .3F * glow));
                SaoPainter.diamond(s, cx, cy, 4.6F, p.amber());
                SaoPainter.diamond(s, cx, cy, 2, p.onAmber());
            } else {
                SaoPainter.disk(s, cx, cy, 3.6F, p.row());
                SaoPainter.ring(s, cx, cy, 3.6F, .8F, p.dark() ? 0xFF8A95AC : p.rule());
                SaoPainter.disk(s, cx, cy, 1.3F, wire);
            }
            float[] box = wiringLabel(terminal, points, s.textWidth(name));
            s.text(name, box[0], box[1], terminal == DeltaStarWiring.Terminal.STAR ? p.ink() : p.muted());
        }
    }
    /** The stage strip: chips joined by arrows. Returns its width. */
    public static float stages(SaoSurface s, SaoPalette p, float x, float y, String[] names, int stage, boolean failed) {
        float at = x;
        for (int i = 0; i < names.length; i++) {
            if (i > 0) { PuzzleCardPainter.arrow(s, p, at + 4.5F, y + SaoPainter.CHIP_H / 2F, 1); at += 10; }
            boolean done = i < stage, current = i == stage;
            int tick = done ? solved(p) : current ? (failed ? failed(p) : p.amber()) : SaoPalette.alpha(p.rule(), .8F);
            float w = s.textWidth(names[i]) + 8 + (done ? 8 : 0);
            int plate = current ? SaoPalette.alpha(tick, .22F) : done ? SaoPalette.alpha(tick, .16F) : p.dark() ? 0x26FFFFFF : 0x66FFFFFF;
            s.fill(at, y, at + w, y + SaoPainter.CHIP_H, plate);
            s.fill(at, y, at + 1.5F, y + SaoPainter.CHIP_H, tick);
            s.text(names[i], at + 5, y + 2, current || done ? p.ink() : p.muted());
            if (done) {
                // A drawn tick (no glyph): short stroke down, long stroke up.
                float tx = at + w - 7, ty = y + 6;
                SaoPainter.line(s, tx, ty, tx + 1.6F, ty + 1.8F, 1.1F, tick); SaoPainter.line(s, tx + 1.6F, ty + 1.8F, tx + 4.6F, ty - 2.2F, 1.1F, tick);
            }
            at += w;
        }
        return at - x;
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
            if (cell >= 12) { float[] box = mirrorLabel(cx, cy, r, s.textWidth(n)); s.text(n, box[0], box[1], p.muted()); }
        }
    }

    /** A mirror's number: above and right of its tile, clear of the beam lanes through the tile's centre. */
    public static float[] mirrorLabel(float cx, float cy, float r, int textWidth) {
        return new float[] {cx + r + 1.5F, cy - r - 9, cx + r + 1.5F + textWidth, cy - r - 1};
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

    public static final int SEALS_H = SEAL + 20;
    /** The seals on a plate across the board: three tiles spread evenly. */
    public static void sealsBoard(SaoSurface s, SaoPalette p, float x, float y, float width, boolean[] active, long now) {
        plate(s, p, x, y, width, SEALS_H, now);
        float pitch = Math.max(SEAL_PITCH, Math.min(width / 3F, 90)), left = x + (width - 2 * pitch - SEAL) / 2F;
        for (int i = 0; i < 3; i++) {
            boolean[] one = new boolean[3]; one[i] = i < active.length && active[i];
            seal(s, p, left + i * pitch, y + 10, i, one[i], now);
        }
    }
    private static void seal(SaoSurface s, SaoPalette p, float bx, float y, int i, boolean lit, long now) {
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

    // ---- balance / flow readout ----
    public static final int CELL_W = 40, CELL_H = 14;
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
    public static final int READOUT_H = 84;
    /** Balance / flow on a plate across the board: the controls line, its value chips, then current against target. */
    public static void readout(SaoSurface s, SaoPalette p, float x, float y, float width, String controls, String note, int[] settings,
                               String currentLabel, String targetLabel, int[] values, int[] targets, long now) {
        plate(s, p, x, y, width, READOUT_H, now);
        float inner = width - 16;
        SaoPainter.line(s, controls, x + 8, y + 8, inner, p.ink());
        float used = chips(s, p, x + 8, y + 21, inner, settings);
        if (!note.isEmpty()) { SaoPainter.line(s, note, x + 8 + used + 5, y + 24, Math.max(1, inner - used - 5), p.muted()); }
        compare(s, p, x + 8, y + 44, inner, currentLabel, targetLabel, values, targets);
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
