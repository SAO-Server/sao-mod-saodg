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
            int w = screen[0], h = screen[1]; var zone = HudDock.zone(w, h);
            for (int lines = 1; lines <= 3; lines++) {
                int ch = DungeonHudPainter.noticeHeight(lines);
                double scale = Math.max(Math.min(.85, Math.min(zone.width() / (double) DungeonHudPainter.NOTICE_W, zone.height() / (double) ch)), Math.min(.85, HudDock.readable(screen[2])));
                var card = new Box(zone.x0() - 8 * scale, zone.y0(), zone.x0() + DungeonHudPainter.NOTICE_W * scale, zone.y0() + ch * scale);
                for (var piece : pack(w, h, screen[3], screen[4], screen[5])) {
                    assertFalse(card.overlaps(piece), w + "x" + h + " GUI" + screen[2] + " " + lines + "-line notice overlaps " + piece + " with " + card);
                }
            }
        }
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

    private static final class Recorder implements SaoSurface {
        final List<Box> marks = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { if ((argb >>> 24) != 0 && x1 > x0 && y1 > y0) { marks.add(new Box(x0, y0, x1, y1)); } }
        @Override public void poly(int argb, float... xy) {
            double a = 1e9, b = 1e9, c = -1e9, d = -1e9;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            if ((argb >>> 24) != 0) { marks.add(new Box(a, b, c, d)); }
        }
        @Override public void text(String text, float x, float y, int argb) { if (!text.isEmpty()) { marks.add(new Box(x, y, x + textWidth(text), y + 8)); } }
        @Override public void text(String text, float x, float y, int argb, float scale) { if (!text.isEmpty()) { marks.add(new Box(x, y, x + textWidth(text) * scale, y + 8 * scale)); } }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    }
}
