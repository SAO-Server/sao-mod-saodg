package cn.saodg.client.ui;

import cn.saodg.client.HudDock;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The docked dungeon HUD and its SYSTEM card against the SAO interface pack's default HUD, measured from the pack's
 * hudeditor defaults (party of five, boss bar on): {gui width, gui height, gui scale, party bottom, SP arc left ink,
 * armour top}. The pack pieces are written out here independently of HudDock's own table.
 */
class HudDockTest {
    private static final int[][] SCREENS = {
            {960, 540, 2, 147, 253, 469},   // 1080p GUI 2
            {640, 360, 3, 148, 92, 288},    // 1080p GUI 3
            {480, 270, 4, 146, 82, 197},    // 1080p GUI 4
            {640, 360, 2, 148, 92, 288},    // 720p GUI 2
            {427, 240, 3, 131, 128, 176},   // 720p GUI 3
    };
    private record Box(double x0, double y0, double x1, double y1) {
        boolean overlaps(Box o) { return x0 < o.x1 && o.x0 < x1 && y0 < o.y1 && o.y0 < y1; }
    }
    private static List<Box> pack(int w, int h, int partyBottom, int arcLeft, int armourTop) {
        var out = new ArrayList<Box>();
        out.add(new Box(0, 0, 250, partyBottom));                         // HP plate + party rows (+ FPS chip)
        out.add(new Box(arcLeft, 88, w / 2.0 - 8, h - 60));                 // SP arc and its numbers
        out.add(new Box(w / 2.0 + 8, 88, w - arcLeft, h - 60));             // MP arc
        out.add(new Box(w / 2.0 - 125, 0, w / 2.0 + 125, 100));             // compass, boss bar, Jade under it
        out.add(new Box(w - 160, 0, w, 140));                               // LV badge, minimap, readout
        out.add(new Box(w - 60, 135, w, h));                                // quest card and skill column
        out.add(new Box(0, armourTop, 48, h));                              // armour panel
        out.add(new Box(w / 2.0 - 100, h - 48, w / 2.0 + 100, h));          // hotbar and XP bar
        out.add(new Box(w / 2.0 - 48, h / 2.0 - 48, w / 2.0 + 48, h / 2.0 + 48)); // crosshair surround
        return out;
    }

    @Test void dockedHudClearsThePackHudAtEverySize() {
        for (boolean map : new boolean[] {true, false}) {
            for (int[] screen : SCREENS) {
                int w = screen[0], h = screen[1];
                var place = HudDock.place(w, h, screen[2], DungeonHudPainter.size(map, 0, false), DungeonHudPainter.size(map, 0, true), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
                int[] size = DungeonHudPainter.size(map, 0, place.horizontal());
                var hud = new Box(place.x(), place.y(), place.x() + size[0] * place.scale(), place.y() + size[1] * place.scale());
                String where = w + "x" + h + " GUI" + screen[2] + (map ? " map" : "");
                assertTrue(hud.x0 >= 0 && hud.y0 >= 0 && hud.x1 <= w && hud.y1 <= h, where + " on screen");
                for (var piece : pack(w, h, screen[3], screen[4], screen[5])) { assertFalse(hud.overlaps(piece), where + " overlaps " + piece + " with " + hud); }
                assertTrue(place.scale() * 8 * screen[2] >= 9.4, where + " lettering " + place.scale() * 8 * screen[2] + " px");
            }
        }
    }

    @Test void noticeCardSitsInTheSamePocket() {
        for (int[] screen : SCREENS) {
            int w = screen[0], h = screen[1];
            for (int lines = 1; lines <= 3; lines++) {
                int ch = DungeonHudPainter.noticeHeight(lines);
                var c = HudDock.card(w, h, screen[2], DungeonHudPainter.NOTICE_W, ch, .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
                var card = new Box(c.x(), c.y() - DungeonHudPainter.NOTICE_DROP * c.scale(), c.x() + c.width() * c.scale(), c.y() + ch * c.scale());
                for (var piece : pack(w, h, screen[3], screen[4], screen[5])) {
                    assertFalse(card.overlaps(piece), w + "x" + h + " GUI" + screen[2] + " " + lines + "-line notice overlaps " + piece + " with " + card);
                }
            }
        }
    }

    /** 1080p GUI 3, 720p GUI 3, 720p GUI 4. */
    private static final int[][] STACK_SCREENS = {{640, 360, 3}, {427, 240, 3}, {320, 180, 4}};

    private static void assertColumn(int w, int h, int gs, boolean map, int members, int cardH, double ax, double ay) {
        var place = HudDock.place(w, h, gs, DungeonHudPainter.size(map, members, false), DungeonHudPainter.size(map, members, true), .85, ax, ay);
        int[] size = DungeonHudPainter.size(map, members, place.horizontal());
        var stack = HudDock.stack(w, h, gs, place, size, cardH, .85, HudDock.docked(ax, ay));
        var hp = stack.hud(); var c = stack.card();
        String where = w + "x" + h + " GUI" + gs + (map ? " map" : "") + " team " + members + " card " + cardH + " @" + ax + "," + ay;
        var hud = new Box(hp.x(), hp.y(), hp.x() + size[0] * hp.scale(), hp.y() + size[1] * hp.scale());
        // The card's whole ease-in, from its drop start to its resting place.
        var card = new Box(c.x(), c.y() - DungeonHudPainter.NOTICE_DROP * c.scale(), c.x() + c.width() * c.scale(), c.y() + cardH * c.scale());
        assertFalse(hud.overlaps(card), where + ": card " + card + " covers HUD " + hud);
        // One column: same left edge, same width, same scale, the HUD's own gap between them.
        assertEquals(hp.x(), c.x(), 1e-9, where + " left edge");
        assertEquals(size[0], c.width(), where + " width");
        assertEquals(hp.scale(), c.scale(), 1e-9, where + " scale");
        double gap = c.y() >= hud.y1 ? c.y() - hud.y1 : hud.y0 - (c.y() + cardH * c.scale());
        assertEquals(DungeonHudPainter.GAP * hp.scale(), gap, 1e-6, where + " gap");
        assertEquals(place.horizontal(), hp.horizontal(), where + " arrangement");
        double floor = Math.min(.85, HudDock.readable(gs));
        assertTrue(hp.scale() >= floor - 1e-9, where + " readable: " + hp.scale());
        assertTrue(card.x0 >= 0 && card.y0 >= 0 && card.x1 <= w && card.y1 <= h, where + " card on screen " + card);
        assertTrue(hud.x0 >= 0 && hud.y0 >= 0 && hud.x1 <= w && hud.y1 <= h, where + " HUD on screen " + hud);
    }

    @Test void noticeCardStacksUnderTheDockedHud() {
        for (int[] screen : STACK_SCREENS) {
            for (boolean map : new boolean[] {true, false}) {
                for (int members = 0; members <= 4; members++) {
                    for (int lines : new int[] {1, 3}) { assertColumn(screen[0], screen[1], screen[2], map, members, DungeonHudPainter.noticeHeight(lines), HudDock.DEFAULT_X, HudDock.DEFAULT_Y); }
                }
            }
        }
    }

    @Test void noticeCardStacksWithAMovedHud() {
        for (int[] screen : STACK_SCREENS) {
            for (boolean map : new boolean[] {true, false}) {
                for (int members = 0; members <= 4; members++) {
                    for (int lines : new int[] {1, 3}) {
                        for (double[] anchor : new double[][] {{0, 0}, {0, .3}, {0, 1}, {.2, .45}, {1, .32}, {1, 1}, {.5, 0}}) {
                            assertColumn(screen[0], screen[1], screen[2], map, members, DungeonHudPainter.noticeHeight(lines), anchor[0], anchor[1]);
                        }
                    }
                }
            }
        }
    }

    @Test void withoutTheHudTheCardTakesTheHudsSpot() {
        for (int[] screen : STACK_SCREENS) {
            int w = screen[0], h = screen[1], ch = DungeonHudPainter.noticeHeight(3);
            var docked = HudDock.card(w, h, screen[2], DungeonHudPainter.NOTICE_W, ch, .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
            var zone = HudDock.zone(w, h);
            assertEquals(zone.x0(), docked.x()); assertEquals(zone.y0(), docked.y());
            assertEquals(DungeonHudPainter.CARD_W, docked.width());
            var hud = HudDock.place(w, h, screen[2], new int[] {DungeonHudPainter.NOTICE_W, ch}, new int[] {DungeonHudPainter.NOTICE_W, ch}, .85, 1, .32);
            var moved = HudDock.card(w, h, screen[2], DungeonHudPainter.NOTICE_W, ch, .85, 1, .32);
            assertEquals(hud.x(), moved.x()); assertEquals(hud.y(), moved.y()); assertEquals(hud.scale(), moved.scale(), 1e-9);
        }
    }

    @Test void dockedColumnKeepsTheHudOnTopAndTheCardUnderIt() {
        var place = HudDock.place(640, 360, 3, DungeonHudPainter.size(false, 0, false), DungeonHudPainter.size(false, 0, true), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
        int[] size = DungeonHudPainter.size(false, 0, place.horizontal());
        var stack = HudDock.stack(640, 360, 3, place, size, DungeonHudPainter.noticeHeight(3), .85, true);
        var zone = HudDock.zone(640, 360);
        assertEquals(zone.y0(), stack.hud().y());
        assertEquals(stack.hud().y() + (size[1] + DungeonHudPainter.GAP) * stack.hud().scale(), stack.card().y(), 1e-6);
        assertTrue(stack.card().y() + DungeonHudPainter.noticeHeight(3) * stack.card().scale() <= zone.y1() + 1e-6);
    }

    @Test void noticeCardWearsTheHudsBandAndBody() {
        var p = SaoPalette.of(true); var rec = new Recorder();
        DungeonHudPainter.notice(rec, p, 200, "系统通知", List.of("一", "二"), 0x8DD9F2, 1, 2000, 0, 1, 2000);
        assertTrue(rec.fills.stream().anyMatch(f -> f.argb() == p.hudBand() && f.y1() - f.y0() == DungeonHudPainter.HEADER && f.x1() == 200), "HUD band, HUD header height, HUD width");
        assertTrue(rec.fills.stream().anyMatch(f -> f.argb() == p.hudBody() && f.x1() == 200), "HUD body");
        assertTrue(rec.texts.stream().anyMatch(t -> t.text().equals("系统通知") && t.argb() == p.hudInk()), "heading in HUD ink");
    }

    @Test void movedHudKeepsTheFreePlacement() {
        var place = HudDock.place(640, 360, 3, DungeonHudPainter.size(true, 0, false), DungeonHudPainter.size(true, 0, true), .85, 1, .32);
        assertFalse(place.horizontal());
        int[] size = DungeonHudPainter.size(true, 0, false);
        assertEquals(640 - 4, place.x() + (int) Math.ceil(size[0] * place.scale()), 1);
    }

    @Test void notificationsNeverCoverTheVisibleDefaultOrMovedHud() {
        for (int[] screen : SCREENS) for (boolean map : new boolean[] {false, true}) for (int members : new int[] {0, 4}) {
            int w = screen[0], h = screen[1];
            for (double[] anchor : new double[][] {{0, .5}, {1, .32}, {0, 0}, {1, 1}, {.5, .5}}) {
                var hud = HudDock.place(w, h, screen[2], DungeonHudPainter.size(map, members, false), DungeonHudPainter.size(map, members, true), .85, anchor[0], anchor[1]);
                int[] size = DungeonHudPainter.size(map, members, hud.horizontal());
                for (int lines = 1; lines <= 3; lines++) {
                    int[] card = {DungeonHudPainter.NOTICE_W, DungeonHudPainter.noticeHeight(lines)};
                    var notice = HudDock.notice(w, h, screen[2], .85, card[0], card[1], hud, size);
                    String where = w + "x" + h + " map=" + map + " members=" + members + " anchor=" + java.util.Arrays.toString(anchor);
                    assertFalse(HudDock.overlaps(notice, card, hud, size), where);
                    assertTrue(notice.x() >= 4 && notice.y() >= 4 && notice.x() + card[0] * notice.scale() <= w - 3.99 && notice.y() + card[1] * notice.scale() <= h - 3.99, where);
                }
            }
        }
    }

    @Test void defaultHudAndNoticeTogetherStillClearThePackPanels() {
        for (int[] screen : SCREENS) for (boolean map : new boolean[] {false, true}) {
            int w = screen[0], h = screen[1];
            var hud = HudDock.place(w, h, screen[2], DungeonHudPainter.size(map, 0, false), DungeonHudPainter.size(map, 0, true), .85, 0, .5);
            int[] size = DungeonHudPainter.size(map, 0, hud.horizontal());
            var notice = HudDock.notice(w, h, screen[2], .85, DungeonHudPainter.NOTICE_W, DungeonHudPainter.noticeHeight(3), hud, size);
            var box = new Box(notice.x() - 8 * notice.scale(), notice.y(), notice.x() + DungeonHudPainter.NOTICE_W * notice.scale(), notice.y() + DungeonHudPainter.noticeHeight(3) * notice.scale());
            for (var piece : pack(w, h, screen[3], screen[4], screen[5])) { assertFalse(box.overlaps(piece), w + "x" + h + " notice overlaps " + piece); }
        }
    }

    @Test void productionColumnKeepsThePrsPackClearanceAndUsesItsFallback() {
        boolean joined = false, separate = false;
        for (int[] screen : SCREENS) for (boolean map : new boolean[] {false, true}) {
            int w = screen[0], h = screen[1], ch = DungeonHudPainter.noticeHeight(3);
            var hud = HudDock.place(w, h, screen[2], DungeonHudPainter.size(map, 0, false), DungeonHudPainter.size(map, 0, true), .85, 0, .5);
            int[] size = DungeonHudPainter.size(map, 0, hud.horizontal());
            var layout = HudDock.column(w, h, screen[2], hud, size, ch, DungeonHudPainter.NOTICE_W, ch, .85, true);
            var c = layout.card(); var hp = layout.hud();
            var box = new Box(c.x() - c.scale(), c.y() - DungeonHudPainter.NOTICE_DROP * c.scale(),
                    c.x() + (c.width() + 1) * c.scale(), c.y() + (ch + 1.2) * c.scale());
            var hudBox = new Box(hp.x(), hp.y(), hp.x() + size[0] * hp.scale(), hp.y() + size[1] * hp.scale());
            assertFalse(box.overlaps(hudBox), w + "x" + h + " production card overlaps HUD");
            for (var piece : pack(w, h, screen[3], screen[4], screen[5])) { assertFalse(box.overlaps(piece), w + "x" + h + " production card overlaps " + piece); }
            if (c.x() == hp.x() && c.width() == size[0] && c.scale() == hp.scale()) { joined = true; }
            else {
                separate = true;
                var expected = HudDock.notice(w, h, screen[2], .85, DungeonHudPainter.NOTICE_W, ch, hud, size);
                assertEquals(expected.x(), c.x()); assertEquals(expected.y(), c.y()); assertEquals(expected.scale(), c.scale());
            }
        }
        assertTrue(joined, "a roomy dock retains the shared column");
        assertTrue(separate, "a cramped dock retains the PR's separate placement");
    }

    @Test void impossibleCustomHudRetainsThePrsTemporaryHideSignal() {
        var hud = new HudDock.Placement(4, 4, 1, false); int[] size = {1000, 1000};
        var layout = HudDock.column(640, 360, 3, hud, size, 120, 132, 120, .85, false);
        var c = layout.card();
        assertTrue(HudDock.overlaps(new HudDock.Placement((int) c.x(), (int) c.y(), c.scale(), false), new int[] {c.width(), 120}, layout.hud(), size));
        assertTrue(c.x() >= 4 && c.y() >= 4 && c.x() + c.width() * c.scale() <= 636 && c.y() + 120 * c.scale() <= 356);
    }

    @Test void painterStaysInsideItsBlock() {
        var data = new DungeonHudPainter.Data("血房已完成 · 首领传送门开启", true, "房间 12/12 · 128:41", 1, 7721, "枯萎 12 · 首领 10 · 秘密 13",
                "确认阵亡 12 次", 12, "进入紫色传送门即传送本局在线未淘汰队员，结束探索并开启首领战。", "踏入即全队转场，结束探索", true,
                List.of(new DungeonHudPainter.Member("LongPlayerName_123", "待救援 12/20", 0xE5B477, .6F, true),
                        new DungeonHudPainter.Member("Asuna", "在线 20/20", 0x8BE3AF, 1, true)));
        for (boolean horizontal : new boolean[] {false, true}) {
            var rec = new Recorder(); int[] size = DungeonHudPainter.size(true, 2, horizontal);
            int[] map = DungeonHudPainter.paint(rec, SaoPalette.DARK, data, DungeonHudPainter.Motion.still(data), horizontal, 5000);
            for (var m : rec.marks) { assertTrue(m.x0 >= -1.01 && m.y0 >= -0.01 && m.x1 <= size[0] + 1.01 && m.y1 <= size[1] + 1.3, "mark " + m + " outside " + size[0] + "x" + size[1]); }
            assertNotNull(map);
            assertTrue(map[0] - 2 >= 0 && map[0] - 2 + DungeonHudPainter.MAP_TILE <= size[0] && map[1] - 2 + DungeonHudPainter.MAP_TILE <= size[1]);
        }
    }

    record Fill(float x0, float y0, float x1, float y1, int argb) {}
    record Txt(String text, float x, float y, int argb) {}
    private static final class Recorder implements SaoSurface {
        final List<Box> marks = new ArrayList<>();
        final List<Fill> fills = new ArrayList<>();
        final List<Txt> texts = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { fills.add(new Fill(x0, y0, x1, y1, argb)); if ((argb >>> 24) != 0 && x1 > x0 && y1 > y0) { marks.add(new Box(x0, y0, x1, y1)); } }
        @Override public void poly(int argb, float... xy) {
            double a = 1e9, b = 1e9, c = -1e9, d = -1e9;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            if ((argb >>> 24) != 0) { marks.add(new Box(a, b, c, d)); }
        }
        @Override public void text(String text, float x, float y, int argb) { texts.add(new Txt(text, x, y, argb)); if (!text.isEmpty()) { marks.add(new Box(x, y, x + textWidth(text), y + 8)); } }
        @Override public void text(String text, float x, float y, int argb, float scale) { texts.add(new Txt(text, x, y, argb)); if (!text.isEmpty()) { marks.add(new Box(x, y, x + textWidth(text) * scale, y + 8 * scale)); } }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    }
}
