package cn.saodg.client.ui;

import cn.saodg.client.DungeonWindowLayout;
import cn.saodg.client.HudSettingsLayout;
import cn.saodg.client.RewardPanelLayout;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Geometry of the SAO restyle: nothing overlaps, everything stays on screen, and every painter stays inside its hit box. */
class SaoLayoutTest {
    /** The two GUI sizes that matter most: 720p at GUI 2 (640x360) and 720p at GUI 3 (427x240). */
    private static final int[][] SCREENS = {{640, 360}, {427, 240}, {960, 540}, {480, 270}};

    private record Box(float x0, float y0, float x1, float y1) {
        boolean overlaps(Box o) { return x0 < o.x1 && o.x0 < x1 && y0 < o.y1 && o.y0 < y1; }
        boolean inside(Box o) { return x0 >= o.x0 - 1e-3 && y0 >= o.y0 - 1e-3 && x1 <= o.x1 + 1e-3 && y1 <= o.y1 + 1e-3; }
    }

    /** Records every mark a painter makes. */
    private static final class Recorder implements SaoSurface {
        final List<Box> marks = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { if ((argb >>> 24) != 0 && x1 > x0 && y1 > y0) { marks.add(new Box(x0, y0, x1, y1)); } }
        @Override public void poly(int argb, float... xy) {
            float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            if ((argb >>> 24) != 0) { marks.add(new Box(a, b, c, d)); }
        }
        @Override public void text(String text, float x, float y, int argb) { if (!text.isEmpty()) { marks.add(new Box(x, y, x + textWidth(text), y + 8)); } }
        @Override public void text(String text, float x, float y, int argb, float scale) { if (!text.isEmpty()) { marks.add(new Box(x, y, x + textWidth(text) * scale, y + 8 * scale)); } }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
        @Override public void item(String id, int x, int y) { marks.add(new Box(x, y, x + 16, y + 16)); }
    }

    private static Box panel(int screenWidth, int screenHeight) {
        int w = Math.min(600, screenWidth - 16), h = Math.min(340, screenHeight - 16), x = (screenWidth - w) / 2, y = (screenHeight - h) / 2;
        return new Box(x, y, x + w, y + h);
    }

    @Test void tierCardsArrowsAndDetailNeverOverlapAtAnyPanelSize() {
        for (int width = 304; width <= 600; width += 4) {
            for (int height = 224; height <= 340; height += 4) {
                var layout = new RewardPanelLayout(width, height);
                Box column = new Box(layout.detailX(), 48, layout.detailX() + layout.detailWidth(), height - 30);
                Box state = new Box(layout.detailX(), layout.stateY(), layout.detailX() + layout.detailWidth(), layout.stateY() + 9);
                Box left = new Box(layout.detailX(), layout.arrowY(), layout.detailX() + layout.arrowWidth(), layout.arrowY() + 20);
                Box right = new Box(layout.rightArrowX(), layout.arrowY(), layout.rightArrowX() + layout.arrowWidth(), layout.arrowY() + 20);
                Box detail = new Box(layout.detailX(), layout.detailTop(), layout.detailX() + layout.detailWidth(), layout.detailBottom());
                assertTrue(left.inside(column) && right.inside(column), "tier arrows stay in the detail column");
                assertFalse(left.overlaps(right));
                assertTrue(layout.tierTop() >= layout.stateY() + 10, "state line clears the cards");
                assertTrue(layout.tierTop() + layout.tierHeight() <= layout.detailTop() - 4, "cards end above the reward preview");
                assertTrue(layout.tierTop() >= new DungeonWindowLayout(width, height).header() + 4, "cards sit below the tab band");
                assertFalse(state.overlaps(left) || state.overlaps(right));
                for (int count = 1; count <= 6; count++) {
                    int shown = Math.min(layout.visibleCards(count), count);
                    assertTrue(shown >= 1);
                    List<Box> cards = new ArrayList<>();
                    for (int slot = 0; slot < shown; slot++) {
                        int cx = layout.cardX(count, slot);
                        Box card = new Box(cx, layout.tierTop(), cx + layout.cardWidth(count), layout.tierTop() + layout.tierHeight());
                        assertTrue(card.inside(column), "card inside the column at " + width + "x" + height + " n=" + count);
                        assertFalse(card.overlaps(left) || card.overlaps(right), "card clear of the arrows");
                        assertFalse(card.overlaps(detail) || card.overlaps(state));
                        for (Box other : cards) { assertFalse(card.overlaps(other), "cards never overlap"); }
                        cards.add(card);
                    }
                    if (count <= 3) { assertEquals(count, shown, "the three chest tiers are all visible at " + width); }
                    for (int current = 0; current < count; current++) {
                        int first = layout.firstCard(count, current);
                        assertTrue(current >= first && current < first + shown, "the chosen tier stays in view");
                    }
                }
            }
        }
    }

    @Test void windowBandsHoldTheirControlsAndTheBodyKeepsTheRest() {
        for (int width = 304; width <= 600; width += 8) {
            for (int height = 224; height <= 340; height += 4) {
                var chrome = new DungeonWindowLayout(width, height); var reward = new RewardPanelLayout(width, height);
                assertTrue(chrome.tabY() + chrome.tabHeight() <= chrome.header(), "tabs inside the header band");
                assertTrue(3 + 20 <= chrome.tabY(), "display button above the tabs");
                assertTrue(height - 25 >= chrome.footerTop() && height - 5 <= height, "Done inside the footer band");
                assertTrue(height - 26 >= chrome.footerTop(), "result paging inside the footer band");
                assertTrue(reward.actionY() + 20 <= chrome.footerTop(), "claim row above the footer");
                assertTrue(height - 50 + 20 <= chrome.footerTop(), "lobby/guide action rows above the footer");
                assertTrue(reward.detailBottom() <= chrome.footerTop());
                assertTrue(68 >= chrome.header() + 4, "offer list starts below the header band");
            }
        }
    }

    @Test void everyScreenFitsAt720pGui2And3() {
        for (int[] screen : SCREENS) {
            Box p = panel(screen[0], screen[1]), view = new Box(0, 0, screen[0], screen[1]);
            assertTrue(p.inside(view), "dungeon window on screen at " + screen[0] + "x" + screen[1]);
            int w = (int) (p.x1 - p.x0), h = (int) (p.y1 - p.y0);
            var layout = new RewardPanelLayout(w, h);
            int count = 3;
            for (int slot = 0; slot < count; slot++) {
                Box card = new Box(p.x0 + layout.cardX(count, slot), p.y0 + layout.tierTop(), p.x0 + layout.cardX(count, slot) + layout.cardWidth(count), p.y0 + layout.tierTop() + layout.tierHeight());
                assertTrue(card.inside(p) && card.inside(view));
                assertTrue(layout.cardWidth(count) >= RewardPanelLayout.CARD_MIN, "tier cards keep room for the chest and name");
            }
            Box claim = new Box(p.x0 + layout.detailX(), p.y0 + layout.actionY(), p.x0 + layout.detailX() + layout.detailWidth(), p.y0 + layout.actionY() + 20);
            Box done = new Box(p.x1 - 82, p.y1 - 25, p.x1 - 8, p.y1 - 5);
            assertTrue(claim.inside(p) && done.inside(p) && !claim.overlaps(done));
            var settings = new HudSettingsLayout(screen[0], screen[1]);
            Box sp = new Box(settings.left(), settings.top(), settings.left() + settings.panelWidth(), settings.top() + settings.panelHeight());
            assertTrue(sp.inside(view), "display settings on screen");
            for (int i = 0; i < settings.visibleRows(); i++) {
                Box row = new Box(settings.left() + 12, settings.rowY(i), settings.left() + settings.panelWidth() - 12, settings.rowY(i) + 20);
                assertTrue(row.inside(sp));
                assertTrue(row.y0 >= settings.top() + settings.header(), "rows below the title band");
                assertTrue(row.y1 <= settings.top() + settings.panelHeight() - settings.footer(), "rows above the footer band");
            }
            Box reset = new Box(settings.left() + 12, settings.buttonY(), settings.left() + 12 + settings.buttonWidth(), settings.buttonY() + 20);
            Box ok = new Box(settings.left() + 16 + settings.buttonWidth(), settings.buttonY(), settings.left() + 16 + 2 * settings.buttonWidth(), settings.buttonY() + 20);
            assertTrue(reset.inside(sp) && ok.inside(sp) && !reset.overlaps(ok));
            assertTrue(reset.y0 >= settings.top() + settings.panelHeight() - settings.footer(), "footer buttons in the footer band");
        }
    }

    @Test void puzzleBoardsStayOnTheirPlates() {
        for (SaoPalette palette : new SaoPalette[] {SaoPalette.LIGHT, SaoPalette.DARK}) {
            for (int route = 0; route < 64; route++) {
                int[] controls = {route & 3, route >> 2 & 3, route >> 4 & 3};
                for (int width : new int[] {183, 278}) {
                    var r = new Recorder(); PuzzleBoardPainter.wiring(r, palette, 300, 110, width, controls, route % 3, 1000);
                    Box plate = new Box(299, 110, 300 + width + 1, 110 + PuzzleBoardPainter.WIRING_H + 1.2F);
                    for (Box mark : r.marks) { assertTrue(mark.inside(plate), "wiring " + width + " paints off its plate: " + mark); }
                }
            }
            for (int mirrors = 0; mirrors < 8; mirrors++) {
                for (int cell : new int[] {7, 12, 20}) {
                    var r = new Recorder(); PuzzleBoardPainter.light(r, palette, 300, 107, cell, new int[] {mirrors & 1, mirrors >> 1 & 1, mirrors >> 2 & 1}, 1000);
                    Box plate = new Box(299, 107, 300 + cell * 7 + 1, 107 + cell * 7 + 1.2F);
                    for (Box mark : r.marks) { assertTrue(mark.inside(plate), "light board (cell " + cell + ") paints off its plate: " + mark); }
                }
            }
            var r = new Recorder(); PuzzleBoardPainter.seals(r, palette, 300, 119, new boolean[] {true, false, true}, 1000);
            Box seals = new Box(296, 115, 300 + 2 * PuzzleBoardPainter.SEAL_PITCH + PuzzleBoardPainter.SEAL + 4, 119 + PuzzleBoardPainter.SEAL + 4);
            for (Box mark : r.marks) { assertTrue(mark.inside(seals), "seals paint outside their row: " + mark); }
            var c = new Recorder(); int h = PuzzleBoardPainter.compare(c, palette, 300, 150, 183, "当前值", "目标值", new int[] {4, 6, 2}, new int[] {4, 5, 3});
            Box table = new Box(300, 150, 300 + 183, 150 + h);
            for (Box mark : c.marks) { assertTrue(mark.inside(table), "readout paints outside its width: " + mark); }
        }
    }

    @Test void longLinesKeepEveryCharacterInsideTheirWidth() {
        var r = new Recorder();
        float used = SaoPainter.line(r, "击败所有敌人 12/12 · 秘密 3/3", 10, 20, 60, 0xFF000000);
        assertEquals(1, r.marks.size());
        Box mark = r.marks.get(0);
        assertTrue(mark.x0 >= 10 && mark.x1 <= 70.01 && used <= 60.01, "shrunk into its width: " + mark);
        assertTrue(mark.y0 >= 20 && mark.y1 <= 29, "stays on its line: " + mark);
        var fits = new Recorder(); SaoPainter.line(fits, "秘密 3/3", 10, 20, 60, 0xFF000000);
        assertEquals(10 + fits.textWidth("秘密 3/3"), fits.marks.get(0).x1, 1e-6, "a label that fits is drawn as is");
    }

    @Test void paintersStayInsideTheHitBoxesTheyDraw() {
        for (SaoPalette palette : new SaoPalette[] {SaoPalette.LIGHT, SaoPalette.DARK}) {
            for (SaoPainter.Role role : SaoPainter.Role.values()) {
                for (int state = 0; state < 16; state++) {
                    var r = new Recorder(); Box hit = new Box(30, 40, 30 + 112, 40 + 20);
                    SaoPainter.button(r, palette, 30, 40, 112, 20, "确认领取所选档位", role, (state & 1) != 0, (state & 2) != 0, (state & 4) != 0, (state & 8) != 0);
                    for (Box mark : r.marks) { assertTrue(mark.inside(hit), role + " paints outside its button: " + mark); }
                }
            }
            for (String tier : new String[] {"common", "fine", "treasured", "base"}) {
                for (int state = 0; state < 8; state++) {
                    for (int w : new int[] {40, 45, 61, 96}) {
                        var r = new Recorder(); Box hit = new Box(100, 70, 100 + w, 70 + 48);
                        SaoPainter.tierCard(r, palette, 100, 70, w, 48, "精良档", tier, (state & 1) != 0, (state & 2) != 0, (state & 4) != 0);
                        for (Box mark : r.marks) { assertTrue(mark.inside(hit), "tier card paints outside its card at width " + w + ": " + mark); }
                    }
                }
            }
            var r = new Recorder();
            SaoPainter.slider(r, palette, 10, 10, 200, 20, "地牢 HUD 缩放：85%", .85F, true, true, true);
            for (Box mark : r.marks) { assertTrue(mark.inside(new Box(10, 10, 210, 30)), "slider bead and label stay in the row"); }
        }
    }

    @Test void rewardRowsWellsAndHoverBandsLineUp() {
        var layout = new RewardPanelLayout(411, 224);
        int iy = layout.detailTop();
        for (int i = 0; i < 6; i++) {
            int rowY = iy + RewardPanelLayout.COST_HEIGHT + i * RewardPanelLayout.ROW_PITCH;
            var r = new Recorder(); Box band = new Box(layout.detailX(), rowY - 4, layout.detailX() + layout.detailWidth(), rowY + 16);
            SaoPainter.well(r, SaoPalette.LIGHT, layout.wellX(), rowY - 4, true, i == 2);
            r.item("minecraft:diamond", layout.wellX(), rowY - 4);
            r.text("minecraft:diamond ×3", layout.itemLabelX(), rowY, 0);
            for (Box mark : r.marks) { assertTrue(mark.inside(new Box(band.x0, band.y0 - .5F, band.x1 + 200, band.y1 + .5F)), "row " + i + " marks stay in its 20-unit band"); }
            assertTrue(layout.itemLabelX() >= layout.wellX() + 17, "label clears the well");
        }
        assertTrue(iy + 16 <= iy + RewardPanelLayout.COST_HEIGHT - 4, "cost chip ends above the first well");
    }

    @Test void hudPlateAndNoticeBandsHoldTheirHeadings() {
        assertTrue(7 + 8 <= SaoPainter.HUD_HEADER && 23 >= SaoPainter.HUD_HEADER + 2, "HUD phase line in the band, progress below it");
        assertTrue(8 + 8 <= SaoPainter.NOTICE_HEADER && 23 >= SaoPainter.NOTICE_HEADER + 2, "notice title in the band, body below it");
    }

    @Test void hintCardStaysOnScreen() {
        for (int[] screen : SCREENS) {
            for (int mx = 0; mx <= screen[0]; mx += 37) {
                for (int my = 0; my <= screen[1]; my += 29) {
                    int[] size = SaoPainter.hintSize(180, 3), at = SaoPainter.hintPlace(mx, my, size[0], size[1], screen[0], screen[1]);
                    assertTrue(at[0] >= 4 && at[1] >= 4 && at[0] + size[0] <= screen[0] - 4 + 1 && at[1] + size[1] <= screen[1] - 4 + 1, "hint on screen");
                }
            }
        }
        int[] one = SaoPainter.hintSize(50, 1), two = SaoPainter.hintSize(50, 2);
        assertEquals(0, one[2], "a single line is one plate"); assertTrue(two[2] > 0 && two[2] < two[1], "a heading band over the body");
    }

    @Test void inkReadsOnBothSheetsAndAutoFollowsThePackClock() {
        int[] legacy = {0xDCEAF0, 0x93ACBD, 0x8DD9F2, 0xF4D483, 0xEED490, 0xEFB978, 0xFFD18A, 0x8BE3AF, 0xA6D6E7, 0xC28484, 0xE5B477, 0xEF8080};
        for (SaoPalette palette : new SaoPalette[] {SaoPalette.LIGHT, SaoPalette.DARK}) {
            for (int color : legacy) {
                int ink = palette.text(color);
                assertTrue(SaoPalette.contrast(ink, palette.body()) >= 4.4, String.format("%06X on %s body", color, palette.dark() ? "Dark" : "Light"));
            }
            assertTrue(SaoPalette.contrast(palette.title(), palette.band()) >= 4.5, "title ink on the band");
            assertTrue(SaoPalette.contrast(palette.ink(), palette.row()) >= 4.5, "button ink on its row");
        }
        assertFalse(SaoPalette.clockDark(false, 12500)); assertTrue(SaoPalette.clockDark(false, 12600));
        assertTrue(SaoPalette.clockDark(true, 23300), "dark holds into dawn"); assertFalse(SaoPalette.clockDark(true, 23450));
        assertTrue(SaoPalette.clockDark(true, 12400), "dark holds through the dusk band");
    }
}
