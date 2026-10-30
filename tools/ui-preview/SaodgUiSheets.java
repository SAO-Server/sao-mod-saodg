import cn.saodg.client.DungeonWindowLayout;
import cn.saodg.client.HudSettingsLayout;
import cn.saodg.client.MapPanelLayout;
import cn.saodg.client.RewardPanelLayout;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaoPainter.Role;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.ui.SaoSurface;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Headless BEFORE | AFTER sheets of SAODG's client UI. A Java2D stand-in for GuiGraphics: the AFTER side is drawn by
 * the mod's own SaoPainter and layout records (the same code the client runs), the BEFORE side repeats the old fills
 * and vanilla controls at the old positions. Lettering is a system CJK face set on Minecraft's advance widths (9 per
 * ideograph, about 6 per Latin letter) and item sprites are coloured stand-ins: judge shapes, colours and placement.
 *
 *   javac -d out -cp <pure classes> tools/ui-preview/SaodgUiSheets.java
 *   java -Djava.awt.headless=true -cp out SaodgUiSheets <repo> <output dir>
 */
public final class SaodgUiSheets {
    private static Map<String, String> lang = new HashMap<>();
    private static final int GW = 640, GH = 360;

    public static void main(String[] args) throws Exception {
        Path repo = Path.of(args.length > 0 ? args[0] : "."), out = Path.of(args.length > 1 ? args[1] : "build/ui-preview");
        Files.createDirectories(out);
        Matcher m = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(Files.readString(repo.resolve("src/main/resources/assets/saodg/lang/zh_cn.json"), StandardCharsets.UTF_8));
        while (m.find()) { lang.put(m.group(1), m.group(2).replace("\\\"", "\"")); }
        lang.put("gui.done", "完成"); lang.put("options.on", "开"); lang.put("options.off", "关");
        String[] scenes = {"reward", "reward-locked", "map", "settings", "hud"};
        for (String scene : scenes) {
            for (boolean dark : new boolean[] {false, true}) {
                for (int scale : new int[] {2, 3}) {
                    BufferedImage before = frame(scene, null, scale), after = frame(scene, SaoPalette.of(dark), scale);
                    int w = before.getWidth(), h = before.getHeight(), label = 18 * scale, gap = 8 * scale;
                    BufferedImage sheet = new BufferedImage(w * 2 + gap, h + label, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = sheet.createGraphics(); hints(g);
                    g.setColor(new Color(0x1B1F24)); g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
                    g.setColor(Color.WHITE); g.setFont(new Font("PingFang SC", Font.BOLD, 11 * scale));
                    g.drawString("BEFORE", 6 * scale, 13 * scale);
                    g.drawString("AFTER · " + (dark ? "Dark" : "Light") + " · " + (scale == 2 ? "720p GUI 2" : "1080p GUI 3") + " · " + scene, w + gap + 6 * scale, 13 * scale);
                    g.drawImage(before, 0, label, null); g.drawImage(after, w + gap, label, null); g.dispose();
                    String name = scene + "-" + (scale == 2 ? "720p-gui2" : "1080p-gui3") + "-" + (dark ? "dark" : "light") + ".png";
                    ImageIO.write(sheet, "png", out.resolve(name).toFile());
                    System.out.println("wrote " + name);
                }
            }
        }
    }

    static String t(String key, Object... args) {
        String v = lang.getOrDefault(key, key).replace("%%", "\u0000");
        for (Object a : args) { v = v.replaceFirst("%s", Matcher.quoteReplacement(String.valueOf(a))); }
        return v.replace("\u0000", "%");
    }
    static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    // ---- the stand-in surface ----
    static final class J2D implements SaoSurface {
        final Graphics2D g; final Font face = new Font("PingFang SC", Font.PLAIN, 1).deriveFont(8.4F);
        J2D(Graphics2D g) { this.g = g; }
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { if (x1 > x0 && y1 > y0) { g.setColor(new Color(argb, true)); g.fill(new Rectangle2D.Float(x0, y0, x1 - x0, y1 - y0)); } }
        @Override public void poly(int argb, float... xy) {
            Path2D.Float p = new Path2D.Float(); p.moveTo(xy[0], xy[1]); for (int i = 2; i + 1 < xy.length; i += 2) { p.lineTo(xy[i], xy[i + 1]); } p.closePath();
            g.setColor(new Color(argb, true)); g.fill(p);
        }
        @Override public void text(String text, float x, float y, int argb) { draw(text, x, y, argb, false); }
        void draw(String text, float x, float y, int argb, boolean shadow) {
            g.setFont(face); float pen = x;
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i); String ch = new String(Character.toChars(cp));
                if (shadow) { g.setColor(new Color(0x3F3F3F)); g.drawString(ch, pen + 1, y + 8); }
                g.setColor(new Color(argb | ((argb >>> 24) == 0 ? 0xFF000000 : 0), true)); g.drawString(ch, pen, y + 7.5F);
                pen += advance(cp); i += Character.charCount(cp);
            }
        }
        @Override public int textWidth(String text) { int w = 0; for (int i = 0; i < text.length(); ) { int cp = text.codePointAt(i); w += advance(cp); i += Character.charCount(cp); } return w; }
        static int advance(int cp) {
            if (cp >= 0x2E80 || cp >= 0xFF00) { return 9; }
            if ("i!.,:;|'·".indexOf(cp) >= 0) { return 2; } if (cp == 'l') { return 3; } if ("It[] ".indexOf(cp) >= 0) { return 4; } if ("fk<>()\"*".indexOf(cp) >= 0) { return 5; }
            return 6;
        }
        @Override public void item(String id, int x, int y) {
            int hue = Math.abs(id.hashCode()); Color c = Color.getHSBColor((hue % 360) / 360F, .55F, .9F);
            g.setColor(c.darker()); g.fill(new Rectangle2D.Float(x + 3, y + 3, 10, 10));
            g.setColor(c); g.fill(new Rectangle2D.Float(x + 4, y + 4, 8, 8));
            g.setColor(new Color(255, 255, 255, 170)); g.fill(new Rectangle2D.Float(x + 5, y + 5, 3, 2));
        }
        String fit(String text, int width) { return SaoPainter.fit(this, text, width); }
        /** Minecraft's font.split: whole characters to the width, a new line at the limit. */
        List<String> wrap(String text, int width) {
            List<String> lines = new ArrayList<>(); StringBuilder line = new StringBuilder(); int w = 0;
            for (int i = 0; i < text.length(); ) { int cp = text.codePointAt(i); int a = advance(cp);
                if (w + a > width && line.length() > 0) { lines.add(line.toString()); line.setLength(0); w = 0; }
                line.appendCodePoint(cp); w += a; i += Character.charCount(cp); }
            if (line.length() > 0) { lines.add(line.toString()); }
            return lines;
        }
    }

    // ---- one frame: the whole 640x360 GUI at the given scale ----
    static BufferedImage frame(String scene, SaoPalette p, int scale) {
        BufferedImage img = new BufferedImage(GW * scale, GH * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics(); hints(g); g.scale(scale, scale);
        world(g);
        J2D s = new J2D(g);
        switch (scene) {
            case "reward" -> dungeon(s, p, "reward", false);
            case "reward-locked" -> dungeon(s, p, "reward", true);
            case "map" -> dungeon(s, p, "map", false);
            case "settings" -> settings(s, p);
            default -> hud(s, p);
        }
        g.dispose(); return img;
    }
    static void world(Graphics2D g) {
        g.setPaint(new GradientPaint(0, 0, new Color(0x8DB7E8), 0, GH * .6F, new Color(0xC9DDF0))); g.fillRect(0, 0, GW, GH);
        g.setColor(new Color(0x5E8F3C)); g.fillRect(0, (int) (GH * .62), GW, GH);
        g.setColor(new Color(0x7A6A55)); for (int i = 0; i < 12; i++) { g.fillRect(i * 58 + 10, (int) (GH * .55) - (i % 3) * 14, 40, 60 + (i % 3) * 14); }
        g.setColor(new Color(0x4B7A2E)); for (int i = 0; i < 16; i++) { g.fillOval(i * 41 - 10, (int) (GH * .58), 46, 30); }
    }
    static void dim(J2D s) { s.g.setPaint(new GradientPaint(0, 0, new Color(16, 16, 16, 0xC0), 0, GH, new Color(16, 16, 16, 0xD0))); s.g.fillRect(0, 0, GW, GH); }

    // ---- BEFORE vanilla pieces ----
    static void vanillaButton(J2D s, int x, int y, int w, int h, String label, boolean active, boolean hover) {
        s.fill(x, y, x + w, y + h, 0xFF000000);
        s.fill(x + 1, y + 1, x + w - 1, y + h - 1, active ? (hover ? 0xFF7E86B8 : 0xFF6F6F6F) : 0xFF2E2E2E);
        if (active) { s.fill(x + 1, y + 1, x + w - 1, y + 2, hover ? 0xFFB9C3FF : 0xFFA9A9A9); s.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, 0xFF555555); }
        if (hover) { s.fill(x, y, x + w, y + 1, 0xFFFFFFFF); s.fill(x, y + h - 1, x + w, y + h, 0xFFFFFFFF); s.fill(x, y, x + 1, y + h, 0xFFFFFFFF); s.fill(x + w - 1, y, x + w, y + h, 0xFFFFFFFF); }
        String f = s.fit(label, w - 6); s.draw(f, x + (w - s.textWidth(f)) / 2F, y + (h - 8) / 2F, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
    }
    static void vanillaTooltip(J2D s, List<String> lines, int mx, int my) {
        int w = 0; for (String l : lines) { w = Math.max(w, s.textWidth(l)); }
        int h = lines.size() == 1 ? 8 : 10 + (lines.size() - 1) * 10, x = mx + 12, y = my - 12;
        s.fill(x - 3, y - 4, x + w + 3, y + h + 4, 0xF0100010); s.fill(x - 4, y - 3, x + w + 4, y + h + 3, 0xF0100010);
        s.fill(x - 3, y - 3, x + w + 3, y - 2, 0x505000FF); s.fill(x - 3, y + h + 2, x + w + 3, y + h + 3, 0x5028007F);
        s.fill(x - 3, y - 2, x - 2, y + h + 2, 0x505000FF); s.fill(x + w + 2, y - 2, x + w + 3, y + h + 2, 0x505000FF);
        for (int i = 0; i < lines.size(); i++) { s.draw(lines.get(i), x, y + (i == 0 ? 0 : 2 + i * 10), i == 0 ? 0xFFFFFFFF : 0xFFAAAAAA, true); }
    }
    static void hint(J2D s, SaoPalette p, List<String> lines, int mx, int my) {
        int w = 0; for (String l : lines) { w = Math.max(w, s.textWidth(l)); }
        int[] size = SaoPainter.hintSize(w, lines.size()), at = SaoPainter.hintPlace(mx, my, size[0], size[1], GW, GH);
        SaoPainter.hintCard(s, p, at[0], at[1], size[0], size[1], size[2]);
        int y = at[1] + SaoPainter.HINT_PAD;
        for (int i = 0; i < lines.size(); i++) { s.text(lines.get(i), at[0] + SaoPainter.HINT_PAD, y, i == 0 ? p.title() : p.ink()); y += SaoPainter.HINT_LINE + (i == 0 && lines.size() > 1 ? 3 : 0); }
    }
    static void pointer(J2D s, int mx, int my) { s.poly(0xFF000000, mx, my, mx, my + 11, mx + 3, my + 8, mx + 7, my + 8); s.poly(0xFFFFFFFF, mx + 1, my + 2, mx + 1, my + 9, mx + 3, my + 7, mx + 6, my + 7); }

    // ---- the dungeon window ----
    record Btn(int x, int y, int w, int h, String label, Role role, boolean active) {}

    static void dungeon(J2D s, SaoPalette p, String tab, boolean locked) {
        dim(s);
        int pw = Math.min(600, GW - 16), ph = Math.min(340, GH - 16), x = (GW - pw) / 2, y = (GH - ph) / 2;
        var chrome = new DungeonWindowLayout(pw, ph);
        List<Btn> buttons = new ArrayList<>();
        buttons.add(new Btn(x + pw - 78, y + 3, 70, 20, t("saodg.display.open"), Role.PLAIN, true));
        String[] tabs = {"guide", "lobby", "map", "room", "rewards", "results"}; int tabWidth = (pw - 16) / tabs.length;
        for (int i = 0; i < tabs.length; i++) { buttons.add(new Btn(x + 8 + i * tabWidth, y + 26, tabWidth - 3, 20, t("saodg.ui.tab." + tabs[i]), Role.TAB, !tabs[i].equals(tab.equals("reward") ? "rewards" : tab))); }
        buttons.add(new Btn(x + pw - 82, y + ph - 25, 74, 20, t("gui.done"), Role.CLOSE, true));
        int mx = -100, my = -100;
        if (p == null) { s.fill(x, y, x + pw, y + ph, 0xEE111B29); s.fill(x, y, x + pw, y + 1, 0xFF4D8CAB); s.fill(x, y + ph - 1, x + pw, y + ph, 0xFF4D8CAB); s.fill(x, y, x + 1, y + ph, 0xFF4D8CAB); s.fill(x + pw - 1, y, x + pw, y + ph, 0xFF4D8CAB);
            String title = t("saodg.ui.title"); s.draw(title, x + pw / 2F - s.textWidth(title) / 2F, y + 9, 0xFFEAF8FF, true); s.draw("0.41.57-dev", x + 10, y + 9, 0xFF93ACBD, true);
        } else {
            SaoPainter.window(s, p, x, y, pw, ph, chrome.header(), chrome.footer());
            String title = t("saodg.ui.title"); s.text(title, x + pw / 2 - s.textWidth(title) / 2, y + chrome.titleY(), p.title()); s.text("0.41.57-dev", x + 10, y + chrome.titleY(), p.muted());
        }
        List<String> tip = null;
        if (tab.equals("reward")) {
            var layout = new RewardPanelLayout(pw, ph); int left = x + 10, right = x + layout.detailX(), lw = layout.listWidth();
            buttons.add(new Btn(left, y + 68, lw, 21, t("saodg.reward.kind.base"), Role.SELECT, true));
            buttons.add(new Btn(left, y + 93, lw, 21, t("saodg.reward.kind.chest"), Role.SELECT, false));
            buttons.add(new Btn(left, y + layout.pagingY(), (lw - 4) / 2, 20, t("saodg.ui.previous"), Role.PLAIN, false));
            buttons.add(new Btn(left + (lw + 4) / 2, y + layout.pagingY(), (lw - 4) / 2, 20, t("saodg.ui.next"), Role.PLAIN, false));
            buttons.add(new Btn(left, y + layout.utilityY(), lw, 20, t("saodg.ui.return_items"), Role.PLAIN, false));
            buttons.add(new Btn(left, y + layout.actionY(), lw, 20, t("saodg.ui.leave"), Role.PLAIN, true));
            buttons.add(new Btn(right, y + layout.actionY(), layout.detailWidth(), 20, t("saodg.ui.confirm_claim"), Role.PRIMARY, true));
            String[] tiers = {"common", "fine", "treasured"}; String choice = locked ? "treasured" : "fine";
            String state = t(locked ? "saodg.reward.state.intent" : "saodg.reward.state.offered");
            String[][] items = locked ? new String[][] {{"saodg:relic_shard", "12", "1"}, {"saodg:sealed_core", "1", "1"}, {"minecraft:diamond", "2", "0"}, {"minecraft:enchanted_golden_apple", "1", "0"}, {"minecraft:experience_bottle", "16", "0"}}
                    : new String[][] {{"saodg:relic_shard", "6", "1"}, {"minecraft:emerald", "3", "0"}, {"minecraft:golden_apple", "1", "0"}, {"minecraft:experience_bottle", "8", "0"}};
            long xp = locked ? 240 : 120;
            int hovered = locked ? -1 : 1;
            if (p == null) {
                buttons.add(new Btn(right, y + 95, 40, 20, t("saodg.ui.previous"), Role.PLAIN, !locked));
                buttons.add(new Btn(right + layout.detailWidth() - 40, y + 95, 40, 20, t("saodg.ui.next"), Role.PLAIN, !locked));
                s.draw(state, right, y + 64, 0xFFA6D6E7, true);
                s.draw(t("saodg.reward.choice." + choice), right, y + 79, 0xFFF4D483, true);
                int iy = y + layout.detailTop();
                s.draw(t("saodg.ui.reward_cost", xp, 0), right, iy, 0xFFF4D483, true);
                for (int i = 0; i < items.length; i++) { String l = items[i][0] + " ×" + items[i][1] + (items[i][2].equals("1") ? " · " + t("saodg.ui.bound_reward") : ""); s.draw(s.fit(l, layout.detailWidth()), right, iy + 24 + i * 20, 0xFFDCEAF0, true); }
                for (Btn b : buttons) { vanillaButton(s, b.x, b.y, b.w, b.h, b.label, b.active, false); }
                if (hovered >= 0) { mx = right + 60; my = iy + 24 + hovered * 20 + 4; vanillaTooltip(s, List.of(items[hovered][0] + " ×" + items[hovered][1], "{}"), mx, my); }
            } else {
                buttons.add(new Btn(right, y + layout.arrowY(), layout.arrowWidth(), 20, "", Role.ARROW_LEFT, !locked));
                buttons.add(new Btn(x + layout.rightArrowX(), y + layout.arrowY(), layout.arrowWidth(), 20, "", Role.ARROW_RIGHT, !locked));
                s.text(state, right, y + layout.stateY(), p.text(0xA6D6E7));
                for (Btn b : buttons) { SaoPainter.button(s, p, b.x, b.y, b.w, b.h, b.label, b.role, b.active, false, false, !b.active); }
                int current = Arrays.asList(tiers).indexOf(choice), first = layout.firstCard(3, current), shown = Math.min(3, layout.visibleCards(3));
                for (int slot = 0; slot < shown; slot++) { String id = tiers[first + slot];
                    SaoPainter.tierCard(s, p, x + layout.cardX(3, slot), y + layout.tierTop(), layout.cardWidth(3), layout.tierHeight(), t("saodg.reward.choice." + id), id, id.equals(choice), !locked && id.equals("treasured"), !locked); }
                int iy = y + layout.detailTop();
                SaoPainter.chip(s, p, right, iy, layout.detailWidth(), 16);
                s.text(t("saodg.ui.reward_cost", xp, 0), right + 6, iy + 4, p.text(0xF4D483));
                for (int i = 0; i < items.length; i++) {
                    int rowY = iy + RewardPanelLayout.COST_HEIGHT + i * RewardPanelLayout.ROW_PITCH;
                    if (rowY + 16 > y + layout.detailBottom()) { break; }
                    SaoPainter.well(s, p, x + layout.wellX(), rowY - 4, true, i == hovered); s.item(items[i][0], x + layout.wellX(), rowY - 4);
                    String l = items[i][0] + " ×" + items[i][1] + (items[i][2].equals("1") ? " · " + t("saodg.ui.bound_reward") : "");
                    s.text(s.fit(l, layout.detailWidth() - 22), x + layout.itemLabelX(), rowY, p.text(0xDCEAF0));
                }
                if (hovered >= 0) { mx = right + 60; my = iy + RewardPanelLayout.COST_HEIGHT + hovered * 20 + 4; tip = List.of(items[hovered][0] + " ×" + items[hovered][1], "{}"); }
            }
        } else {
            var layout = new MapPanelLayout(pw, ph);
            if (p == null) { for (Btn b : buttons) { vanillaButton(s, b.x, b.y, b.w, b.h, b.label, b.active, false); } }
            else { for (Btn b : buttons) { SaoPainter.button(s, p, b.x, b.y, b.w, b.h, b.label, b.role, b.active, b.role == Role.TAB && b.label.equals(t("saodg.ui.tab.room")), false, !b.active); } }
            map(s, x + 16, y + layout.mapTop(), layout.cellSize());
            int tx = x + layout.memberX(), ty = y + layout.mapTop();
            String[] names = {"Kirito", "Asuna", "Klein"}; int[] colors = {0x8BE3AF, 0xE5B477, 0x8BE3AF};
            String[] status = {t("saodg.ui.member.online") + " 20/20", t("saodg.ui.member.downed"), t("saodg.ui.member.online") + " 9/20"};
            if (p == null) {
                s.draw("12:41 / 30:00", tx, ty, 0xFFDCEAF0, true); s.draw(t("saodg.ui.route_keys_secrets", 2, 1, 3), tx, ty + 18, 0xFFF4D483, true);
                s.draw(t("saodg.ui.map_members", 3), tx, y + 105, 0xFF93ACBD, true);
                for (int i = 0; i < 3; i++) { s.draw(t("saodg.ui.member", names[i], status[i]), tx, y + layout.memberTop() + i * 25, 0xFF000000 | colors[i], true); }
                int line = 0; for (String l : s.wrap(t("saodg.ui.map_visibility"), pw - 24)) { if (line < 2) { s.draw(l, x + 12, y + layout.legendTop() + line++ * 11, 0xFF93ACBD, true); } }
            } else {
                s.text("12:41 / 30:00", tx, ty, p.text(0xDCEAF0)); s.text(t("saodg.ui.route_keys_secrets", 2, 1, 3), tx, ty + 18, p.text(0xF4D483));
                s.text(t("saodg.ui.map_members", 3), tx, y + 105, p.text(0x93ACBD));
                for (int i = 0; i < 3; i++) { s.text(t("saodg.ui.member", names[i], status[i]), tx, y + layout.memberTop() + i * 25, p.text(colors[i])); }
                int line = 0; for (String l : s.wrap(t("saodg.ui.map_visibility"), pw - 24)) { if (line < 2) { s.text(l, x + 12, y + layout.legendTop() + line++ * 11, p.text(0x93ACBD)); } }
                mx = x + 8 + 3 * tabWidth + 20; my = y + 36; tip = null;
            }
        }
        if (tip != null) { hint(s, p, tip, mx, my); }
        if (mx > 0) { pointer(s, mx, my); }
    }

    /** The minimap as drawMap paints it (unchanged by the restyle): rooms, main route, links, members. */
    static void map(J2D s, int x, int y, int size) {
        s.fill(x - 2, y - 2, x + size * 6 + 2, y + size * 6 + 2, 0xAA050A10);
        int[][] rooms = {{0, 2, 0xFF508EAE}, {1, 2, 0xFF4C9C72}, {2, 2, 0xFF4C9C72}, {2, 1, 0xFF8865B4}, {3, 2, 0xFF63727D}, {3, 3, 0xFFB48D48}, {4, 2, 0xFF242C35}, {2, 3, 0xFF242C35}, {5, 2, 0xFFC14C55}};
        for (int[] r : rooms) { s.fill(x + r[0] * size + 1, y + r[1] * size + 1, x + (r[0] + 1) * size - 1, y + (r[1] + 1) * size - 1, r[2]); }
        for (int[] r : new int[][] {{1, 2}, {2, 2}, {3, 2}}) { SaoPainter.outline(s, x + r[0] * size + 1, y + r[1] * size + 1, size - 2, size - 2, 1, 0xFFFF8A3D); }
        SaoPainter.outline(s, x + 3 * size + 1, y + 2 * size + 1, size - 2, size - 2, 1, 0xFFF2E6AF);
        s.fill(x + 3 * size + size / 2F, y + 2 * size + size / 2F, x + 3 * size + size / 2F + 2, y + 2 * size + size / 2F + 2, 0xFFFFE28B);
    }

    // ---- display settings ----
    static void settings(J2D s, SaoPalette p) {
        dim(s);
        var layout = new HudSettingsLayout(GW, GH); int left = layout.left(), top = layout.top(), pw = layout.panelWidth(), ph = layout.panelHeight();
        String[] rows = {t("saodg.display.hud", t("options.on")), t("saodg.display.minimap", t("options.on")), t("saodg.display.team", t("options.off")),
                t("saodg.display.scale", 85), t("saodg.display.horizontal", 100), t("saodg.display.vertical", 32)};
        float[] values = {-1, -1, -1, (.85F - .5F) / 1.5F, 1, .32F};
        int mx = left + 60, my = layout.rowY(3) + 10;
        if (p == null) {
            s.fill(left, top, left + pw, top + ph, 0xF0101A25); SaoPainter.outline(s, left, top, pw, ph, 1, 0xBD508DAB);
            String title = t("saodg.display.title"); s.draw(title, left + pw / 2F - s.textWidth(title) / 2F, top + 13, 0xFFEAF8FF, true);
            for (int i = 0; i < layout.visibleRows(); i++) {
                int ry = layout.rowY(i); vanillaButton(s, left + 12, ry, pw - 24, 20, rows[i], true, i == 3);
                if (values[i] >= 0) { int bx = left + 12 + (int) (values[i] * (pw - 24 - 8)); s.fill(bx, ry, bx + 8, ry + 20, 0xFF000000); s.fill(bx + 1, ry + 1, bx + 7, ry + 19, 0xFFC6C6C6); s.draw(rows[i], left + 12 + (pw - 24 - s.textWidth(rows[i])) / 2F, ry + 6, 0xFFFFFFFF, true); }
            }
            int line = 0; for (String l : s.wrap(t("saodg.display.local_hint"), pw - 24)) { s.draw(l, left + 12, top + 177 + line++ * 9, 0xFFA6BDCB, true); }
            vanillaButton(s, left + 12, layout.buttonY(), layout.buttonWidth(), 20, t("saodg.display.reset"), true, false);
            vanillaButton(s, left + 16 + layout.buttonWidth(), layout.buttonY(), layout.buttonWidth(), 20, t("gui.done"), true, false);
        } else {
            SaoPainter.window(s, p, left, top, pw, ph, layout.header(), layout.footer());
            String title = t("saodg.display.title"); s.text(title, left + pw / 2 - s.textWidth(title) / 2, top + 11, p.title());
            for (int i = 0; i < layout.visibleRows(); i++) {
                int ry = layout.rowY(i);
                if (values[i] >= 0) { SaoPainter.slider(s, p, left + 12, ry, pw - 24, 20, rows[i], values[i], true, i == 3, false); }
                else { SaoPainter.button(s, p, left + 12, ry, pw - 24, 20, rows[i], Role.PLAIN, true, false, false, false); }
            }
            int line = 0; for (String l : s.wrap(t("saodg.display.local_hint"), pw - 24)) { s.text(l, left + 12, top + 177 + line++ * 9, p.muted()); }
            SaoPainter.button(s, p, left + 12, layout.buttonY(), layout.buttonWidth(), 20, t("saodg.display.reset"), Role.PLAIN, true, false, false, false);
            SaoPainter.button(s, p, left + 16 + layout.buttonWidth(), layout.buttonY(), layout.buttonWidth(), 20, t("gui.done"), Role.CLOSE, true, false, false, false);
        }
        pointer(s, mx, my);
    }

    // ---- HUD + notice (positions unchanged) ----
    static void hud(J2D s, SaoPalette p) {
        int blockWidth = 190, blockHeight = 208;
        double scale = Math.min(.85, Math.min((GW - 8.0) / blockWidth, (GH - 8.0) / blockHeight));
        int hx = 4 + (int) Math.floor((GW - 8 - blockWidth * scale) * 1.0), hy = 4 + (int) Math.floor((GH - 8 - blockHeight * scale) * .32);
        var g = s.g; var saved = g.getTransform(); g.translate(hx, hy); g.scale(scale, scale);
        String[] lines = {t("saodg.ui.phase.exploring"), t("saodg.ui.progress", 4, 9, "12:41"), t("saodg.ui.route_keys_secrets", 2, 1, 3), t("saodg.ui.hud_deaths", 0), t("saodg.objective.combat", 3, 1, 2)};
        int[] colors = {0x8DD9F2, 0xE6F1F6, 0xEED490, 0xC8D6DE, 0xDCEAF0};
        if (p == null) {
            s.fill(0, 0, blockWidth, blockHeight, 0xB8101A25); SaoPainter.outline(s, 0, 0, blockWidth, blockHeight, 1, 0xBD508DAB);
            for (int i = 0; i < lines.length; i++) { s.draw(s.fit(lines[i], blockWidth - 14), 7, 7 + i * 16, 0xFF000000 | colors[i], true); }
        } else {
            SaoPainter.hudPlate(s, p, 0, 0, blockWidth, blockHeight, SaoPainter.HUD_HEADER);
            for (int i = 0; i < lines.length; i++) { s.text(s.fit(lines[i], blockWidth - 14), 7, 7 + i * 16, i == 0 ? p.hudInk() : p.hudText(colors[i])); }
        }
        map(s, 53, 108, 14);
        g.setTransform(saved);
        int panelWidth = Math.min(300, GW - 24), left = (GW - panelWidth) / 2, top = Math.min(40, GH / 5);
        String heading = t("saodg.notice.title.clear"), body = t("saodg.notice.key", 2); int ph = 29 + 10, accent = 0x86DBAE;
        if (p == null) {
            s.fill(left, top, left + panelWidth, top + ph, 210 << 24 | 0x0B1723); s.fill(left, top, left + 2, top + ph, 0xFF000000 | accent);
            SaoPainter.outline(s, left, top, panelWidth, ph, 1, 130 << 24 | accent);
            s.text(heading, left + 12, top + 8, 0xFF000000 | accent); s.text(body, left + 12, top + 23, 0xFFE1EDF3);
        } else {
            SaoPainter.notice(s, p, left, top, panelWidth, ph, SaoPainter.NOTICE_HEADER, accent, 1);
            SaoPainter.diamond(s, left + 6, top + 12, 3, 0xFF000000 | p.text(accent));
            s.text(heading, left + 12, top + 8, p.title()); s.text(body, left + 12, top + 23, p.ink());
        }
    }
}
