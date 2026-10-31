import cn.saodg.client.DungeonWindowLayout;
import cn.saodg.client.HudDock;
import cn.saodg.client.ui.DungeonHudPainter;
import cn.saodg.client.ui.RewardChestPaint;
import cn.saodg.client.ui.RewardOpening;
import cn.saodg.client.ui.HoldToOpen;
import cn.saodg.client.ui.ChestStage;
import cn.saodg.client.ui.ItemCount;
import cn.saodg.client.ui.PuzzleBoardPainter;
import cn.saodg.client.ui.RoomColumnPainter;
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
    private static int GW = 640, GH = 360;
    /** The two sizes asked for: 1080p and 720p at GUI 3. */
    private static final int[][] VIEWS = {{640, 360, 3}, {427, 240, 3}};

    public static void main(String[] args) throws Exception {
        Path repo = Path.of(args.length > 0 ? args[0] : "."), out = Path.of(args.length > 1 ? args[1] : "build/ui-preview");
        Files.createDirectories(out);
        Matcher m = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(Files.readString(repo.resolve("src/main/resources/assets/saodg/lang/zh_cn.json"), StandardCharsets.UTF_8));
        while (m.find()) { lang.put(m.group(1), m.group(2).replace("\\\"", "\"")); }
        lang.put("gui.done", "完成"); lang.put("options.on", "开"); lang.put("options.off", "关");
        if (args.length > 2 && args[2].equals("anim")) { anim(out, Path.of(args[3])); return; }
        if (args.length > 2 && args[2].equals("chest2")) { chestSheets(Path.of(args[3]), out); return; }
        if (args.length > 2 && args[2].equals("column")) { columnSheets(out); return; }
        if (args.length > 2 && args[2].equals("puzzlecard")) { puzzleCardSheets(out); return; }
        String[] scenes = args.length > 2 ? args[2].split(",") : new String[] {"reward", "reward-locked", "map", "settings", "hud", "notice",
                "chest-tier", "chest-confirm", "chest-pending", "chest-base", "chest-empty"};
        for (String scene : scenes) {
            for (boolean dark : new boolean[] {false, true}) {
                for (int[] view : VIEWS) {
                    GW = view[0]; GH = view[1]; int scale = view[2];
                    BufferedImage before = frame(scene, null, scale), after = frame(scene, SaoPalette.of(dark), scale);
                    int w = before.getWidth(), h = before.getHeight(), label = 18 * scale, gap = 8 * scale;
                    BufferedImage sheet = new BufferedImage(w * 2 + gap, h + label, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = sheet.createGraphics(); hints(g);
                    String res = GH == 360 ? "1080p-gui3" : "720p-gui3";
                    g.setColor(new Color(0x1B1F24)); g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
                    g.setColor(Color.WHITE); g.setFont(new Font("PingFang SC", Font.BOLD, 11 * scale));
                    g.drawString("BEFORE", 6 * scale, 13 * scale);
                    g.drawString("AFTER · " + (dark ? "Dark" : "Light") + " · " + (GH == 360 ? "1080p GUI 3" : "720p GUI 3") + " · " + scene, w + gap + 6 * scale, 13 * scale);
                    g.drawImage(before, 0, label, null); g.drawImage(after, w + gap, label, null); g.dispose();
                    String name = scene + "-" + res + "-" + (dark ? "dark" : "light") + ".png";
                    ImageIO.write(sheet, "png", out.resolve(name).toFile());
                    System.out.println("wrote " + name);
                }
            }
        }
        dockSheet(out);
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
        @Override public void text(String text, float x, float y, int argb, float scale) {
            if (scale >= 1) { text(text, x, y, argb); return; }
            var saved = g.getTransform(); g.translate(x, y); g.scale(scale, scale); text(text, 0, 0, argb); g.setTransform(saved);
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
            case "hud" -> hud(s, p, false);
            case "notice" -> hud(s, p, true);
            case "notice-long" -> noticeLong(s, p);
            default -> { if (scene.startsWith("room-")) { room(s, p, scene.substring("room-".length())); } else { chest(s, p, scene.substring("chest-".length())); } }
        }
        g.dispose(); return img;
    }
    static void world(Graphics2D g) {
        g.setPaint(new GradientPaint(0, 0, new Color(0x8DB7E8), 0, GH * .6F, new Color(0xC9DDF0))); g.fillRect(0, 0, GW, GH);
        g.setColor(new Color(0x5E8F3C)); g.fillRect(0, (int) (GH * .62), GW, GH);
        g.setColor(new Color(0x7A6A55)); for (int i = 0; i < 12; i++) { g.fillRect(i * 58 + 10, (int) (GH * .55) - (i % 3) * 14, 40, 60 + (i % 3) * 14); }
        g.setColor(new Color(0x4B7A2E)); for (int i = 0; i < 16; i++) { g.fillOval(i * 41 - 10, (int) (GH * .58), 46, 30); }
    }
    static void dim(J2D s, SaoPalette p) { if (p == null) { dim(s); } else { SaoPainter.backdrop(s, p, GW, GH, 1); } }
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
        dim(s, p);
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
                if (hovered >= 0 && iy + RewardPanelLayout.COST_HEIGHT + hovered * 20 + 16 <= y + layout.detailBottom()) { mx = right + 60; my = iy + RewardPanelLayout.COST_HEIGHT + hovered * 20 + 4; tip = List.of(items[hovered][0] + " ×" + items[hovered][1], "{}"); }
            }
        } else {
            var layout = new MapPanelLayout(pw, ph);
            if (p == null) { for (Btn b : buttons) { vanillaButton(s, b.x, b.y, b.w, b.h, b.label, b.active, false); } }
            else { for (Btn b : buttons) { SaoPainter.button(s, p, b.x, b.y, b.w, b.h, b.label, b.role, b.active, b.role == Role.TAB && b.label.equals(t("saodg.ui.tab.room")), false, !b.active); } }
            map(s, x + 16, y + layout.mapTop(), layout.cellSize());
            int tx = x + layout.memberX(), ty = y + layout.mapTop(), rowsShown = Math.min(3, layout.memberRows());
            String heading = 3 > layout.memberRows() ? t("saodg.ui.map_members_scroll", 1, rowsShown, 3) : t("saodg.ui.map_members", 3);
            String[] names = {"Kirito", "Asuna", "Klein"}; int[] colors = {0x8BE3AF, 0xE5B477, 0x8BE3AF};
            String[] status = {t("saodg.ui.member.online") + " 20/20", t("saodg.ui.member.downed"), t("saodg.ui.member.online") + " 9/20"};
            if (p == null) {
                s.draw("12:41 / 30:00", tx, ty, 0xFFDCEAF0, true); s.draw(t("saodg.ui.route_keys_secrets", 2, 1, 3), tx, ty + 18, 0xFFF4D483, true);
                s.draw(heading, tx, y + 105, 0xFF93ACBD, true);
                for (int i = 0; i < rowsShown; i++) { s.draw(t("saodg.ui.member", names[i], status[i]), tx, y + layout.memberTop() + i * 25, 0xFF000000 | colors[i], true); }
                int line = 0; for (String l : s.wrap(t("saodg.ui.map_visibility"), pw - 24)) { if (line < 2) { s.draw(l, x + 12, y + layout.legendTop() + line++ * 11, 0xFF93ACBD, true); } }
            } else {
                s.text("12:41 / 30:00", tx, ty, p.text(0xDCEAF0)); s.text(t("saodg.ui.route_keys_secrets", 2, 1, 3), tx, ty + 18, p.text(0xF4D483));
                s.text(heading, tx, y + 105, p.text(0x93ACBD));
                for (int i = 0; i < rowsShown; i++) { s.text(t("saodg.ui.member", names[i], status[i]), tx, y + layout.memberTop() + i * 25, p.text(colors[i])); }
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

    // ---- room tab (0.41.66 puzzles) ----
    /** The SAO sheet's wrapped(): whole lines, the last of a cut text ending in "…"; returns true when it was cut. */
    static boolean wrapped(J2D s, SaoPalette p, String text, int x, int y, int width, int lines, int color) {
        var parts = s.wrap(text, width); int count = Math.min(lines, parts.size()); boolean cut = parts.size() > count;
        for (int i = 0; i < count; i++) {
            String l = parts.get(i);
            if (cut && i == count - 1) { while (!l.isEmpty() && s.textWidth(l + "…") > width) { l = l.substring(0, l.length() - 1); } l += "…"; }
            if (p == null) { s.draw(parts.get(i), x, y + i * 11, 0xFF000000 | color, true); } else { s.text(l, x, y + i * 11, p.text(color)); }
        }
        if (p == null && cut && count > 0) { s.fill(x + width - 10, y + count * 11 - 11, x + width, y + count * 11, 0xFF111B29); s.draw("…", x + width - 9, y + count * 11 - 11, 0xFF000000 | color, true); }
        return cut;
    }
    /** UiText.line: the whole text, shrunk into the width (vanilla shadowed on BEFORE, sheet ink on AFTER). */
    static void uiLine(J2D s, SaoPalette p, String text, int x, int y, int width, int color) {
        if (p != null) { SaoPainter.line(s, text, x, y, width, p.text(color)); return; }
        float w = s.textWidth(text); if (w <= width) { s.draw(text, x, y, 0xFF000000 | color, true); return; }
        float k = width / w; var saved = s.g.getTransform(); s.g.translate(x, y + (1 - k) * 4.5F); s.g.scale(k, k); s.draw(text, 0, 0, 0xFF000000 | color, true); s.g.setTransform(saved);
    }
    static void room(J2D s, SaoPalette p, String kind) {
        dim(s, p);
        int pw = Math.min(600, GW - 16), ph = Math.min(340, GH - 16), x = (GW - pw) / 2, y = (GH - ph) / 2;
        var chrome = new DungeonWindowLayout(pw, ph); long now = 1200;
        List<Btn> buttons = new ArrayList<>();
        buttons.add(new Btn(x + pw - 78, y + 3, 70, 20, t("saodg.display.open"), Role.PLAIN, true));
        String[] tabs = {"guide", "lobby", "map", "room", "rewards", "results"}; int tabWidth = (pw - 16) / tabs.length;
        for (int i = 0; i < tabs.length; i++) { buttons.add(new Btn(x + 8 + i * tabWidth, y + 26, tabWidth - 3, 20, t("saodg.ui.tab." + tabs[i]), Role.TAB, !tabs[i].equals("room"))); }
        buttons.add(new Btn(x + pw - 82, y + ph - 25, 74, 20, t("gui.done"), Role.CLOSE, true));
        String puzzle = kind.startsWith("circuit") ? "circuit" : kind; boolean shorted = kind.equals("circuit-short"), motor = kind.equals("circuit-motor");
        int bw = Math.min(120, Math.max(40, (pw - 36) / 3)), by0 = y + ph - 50;
        buttons.add(new Btn(x + 12, by0, bw, 20, t("saodg.ui.puzzle_hint"), Role.PLAIN, true));
        buttons.add(new Btn(x + 18 + bw, by0, bw, 20, t(motor ? "saodg.ui.motor_start" : "saodg.ui.puzzle_reset"), Role.PLAIN, !shorted));
        buttons.add(new Btn(x + 24 + 2 * bw, by0, bw, 20, t("saodg.ui.exit_hint"), Role.PLAIN, true));
        if (p == null) { s.fill(x, y, x + pw, y + ph, 0xEE111B29); SaoPainter.outline(s, x, y, pw, ph, 1, 0xFF4D8CAB);
            String title = t("saodg.ui.title"); s.draw(title, x + pw / 2F - s.textWidth(title) / 2F, y + 9, 0xFFEAF8FF, true); s.draw("0.41.66-dev", x + 10, y + 9, 0xFF93ACBD, true);
            for (Btn b : buttons) { vanillaButton(s, b.x, b.y, b.w, b.h, b.label, b.active, false); }
        } else {
            SaoPainter.window(s, p, x, y, pw, ph, chrome.header(), chrome.footer());
            String title = t("saodg.ui.title"); s.text(title, x + pw / 2 - s.textWidth(title) / 2, y + chrome.titleY(), p.title()); s.text("0.41.66-dev", x + 10, y + chrome.titleY(), p.muted());
            for (Btn b : buttons) { SaoPainter.button(s, p, b.x, b.y, b.w, b.h, b.label, b.role, b.active, false, false, b.role == Role.TAB && !b.active); }
        }
        var clip = s.g.getClip();
        if (ph < 340) { uiLine(s, p, t("saodg.ui.room_scroll"), x + 12, y + 48, pw - 24, 0x93ACBD); }
        s.g.clipRect(x + 10, y + 58, pw - 20, Math.max(1, ph - 148));
        uiLine(s, p, t("saodg.ui.room_heading", 7, t("saodg.room.kind.puzzle")), x + 12, y + 60, pw - 24, 0x8DD9F2);
        boolean ydone = kind.equals("circuit-y"), delta = kind.equals("circuit-delta");
        String objective = shorted ? t("saodg.objective.puzzle_failed") : motor ? t("saodg.ui.motor_running") : ydone ? t("saodg.ui.motor_ready") : delta ? t("saodg.ui.motor_bonus_done")
                : t("saodg.objective.puzzle", t("saodg.puzzle.type." + puzzle));
        int width = Math.max(80, pw / 2 - 24);
        boolean cut = false;
        if (p == null) {
            // BEFORE: the 0.8e column, as the clip shows it (status repeats the objective once the circuit is cleared).
            wrapped(s, p, objective, x + 12, y + 80, pw - 24, 2, 0xDCEAF0);
            uiLine(s, p, t("saodg.ui.room_secrets", 1, 2), x + 12, y + 102, pw - 24, 0xEED490);
            String status = shorted ? t("saodg.puzzle.short_failed") : motor || ydone || delta ? objective : switch (puzzle) {
                case "light" -> t("saodg.ui.light_adjust"); case "balance" -> t("saodg.ui.balance_adjust");
                case "flow" -> t("saodg.ui.flow_matched", 1); case "circuit" -> t("saodg.ui.circuit_connected", 2);
                default -> t("saodg.ui.puzzle_progress", 2); };
            uiLine(s, p, status, x + 12, y + 116, width, 0xDCEAF0);
            uiLine(s, p, t("saodg.ui.puzzle_failures", shorted ? 1 : 0), x + 12, y + 136, pw - 24, 0xEFB978);
            if (puzzle.equals("seals")) { wrapped(s, p, t("saodg.ui.puzzle_actors", 2, 3), x + 12, y + 157, width, 2, 0xDCEAF0); uiLine(s, p, t("saodg.ui.puzzle_window", "4.5"), x + 12, y + 186, pw - 24, 0x8BE3AF); }
            cut = wrapped(s, p, t("saodg.ui.puzzle_in_world"), x + 12, y + 212, width, 3, 0x93ACBD);
        } else {
            var stats = new ArrayList<RoomColumnPainter.Stat>();
            stats.addAll(stats("saodg.ui.room_secrets", RoomColumnPainter.Tone.SECRET, 1, 2));
            if (motor || ydone || delta) { stats.add(new RoomColumnPainter.Stat(objective, "", "", RoomColumnPainter.Tone.GOOD)); }
            else if (shorted) { stats.addAll(stats("saodg.puzzle.short_failed", RoomColumnPainter.Tone.WARN)); }
            else switch (puzzle) {
                case "light" -> stats.addAll(stats("saodg.ui.light_adjust", RoomColumnPainter.Tone.PLAIN));
                case "balance" -> stats.addAll(stats("saodg.ui.balance_adjust", RoomColumnPainter.Tone.PLAIN));
                case "flow" -> stats.addAll(stats("saodg.ui.flow_matched", RoomColumnPainter.Tone.PLAIN, 1));
                case "circuit" -> stats.addAll(stats("saodg.ui.circuit_connected", RoomColumnPainter.Tone.PLAIN, 2));
                default -> stats.addAll(stats("saodg.ui.puzzle_progress", RoomColumnPainter.Tone.PLAIN, 2));
            }
            stats.addAll(stats("saodg.ui.puzzle_failures", RoomColumnPainter.Tone.WARN, shorted ? 1 : 0));
            if (puzzle.equals("seals")) { stats.addAll(stats("saodg.ui.puzzle_actors", RoomColumnPainter.Tone.PLAIN, 2, 3)); stats.addAll(stats("saodg.ui.puzzle_window", RoomColumnPainter.Tone.GOOD, "4.5")); }
            int boardW = pw / 2 - 20, boardBottom = y + 78 + switch (puzzle) {
                case "light" -> Math.max(7, Math.min(20, boardW / 7)) * 7; case "circuit" -> PuzzleBoardPainter.WIRING_H;
                case "balance", "flow" -> PuzzleBoardPainter.READOUT_H; default -> PuzzleBoardPainter.SEALS_H + 26; };
            RoomColumnPainter.column(s, p, x + 12, y + 78, width, objective, stats, t("saodg.ui.puzzle_in_world"), boardBottom);
        }
        int bx = x + pw / 2 + 10;
        if (p != null) { roomBoard(s, p, puzzle, kind, x + pw / 2 + 8, y + 78, pw / 2 - 20, now); }
        else switch (puzzle) {
            case "light" -> { int cell = Math.max(7, Math.min(20, (pw / 2 - 24) / 7)); oldLight(s, bx, y + 107, cell, new int[] {0, 1, 0}); }
            case "circuit" -> { int[] controls = shorted ? new int[] {3, 1, 1} : motor ? new int[] {0, 0, 2} : new int[] {2, 2, 0};
                oldWiring(s, x + pw / 2 + 8, y + 110, pw / 2 - 20, controls, shorted ? 0xFFE35247 : 0xFFE6BA4C); }
            case "balance", "flow" -> { int w = pw / 2 - 22;
                int[] controls = puzzle.equals("balance") ? new int[] {1, 0, 2} : new int[] {0, 2, 1};
                int[] values = puzzle.equals("balance") ? new int[] {12} : new int[] {3, 1, 2}, targets = puzzle.equals("balance") ? new int[] {13} : new int[] {3, 2, 1};
                wrapped(s, null, t("saodg.ui." + puzzle + "_controls", Arrays.toString(controls)), bx, y + 115, w, 3, 0xDCEAF0);
                wrapped(s, null, t("saodg.ui.puzzle_values", Arrays.toString(values), Arrays.toString(targets)), bx, y + 160, w, 4, 0xEED490); }
            default -> { boolean[] lit = {true, false, true}; int[] old = {0xFF9F4C50, 0xFF346F53, 0xFF426CA0};
                for (int c = 0; c < 3; c++) { int sx = x + pw / 2 + 12 + c * 44; s.fill(sx, y + 119, sx + 34, y + 153, lit[c] ? 0xFF57B67D : old[c]); s.draw(Integer.toString(c + 1), sx + 14, y + 131, 0xFFFFFFFF, true); }
                wrapped(s, p, t("saodg.ui.puzzle_owned", "1 / 3"), x + pw / 2 + 12, y + 166, pw / 2 - 24, 2, 0x8BE3AF); }
        }
        s.g.setClip(clip);
        // The pointer on the cut in-world note: its whole text in the hint (SAO card on AFTER, vanilla on BEFORE).
        if (cut && y + 212 + 11 < y + ph - 90) {
            int mx = x + 60, my = y + 220; List<String> tip = s.wrap(t("saodg.ui.puzzle_in_world"), Math.max(80, Math.min(360, GW - 24)));
            if (p == null) { vanillaTooltip(s, tip, mx, my); } else { hint(s, p, tip, mx, my); }
            pointer(s, mx, my);
        }
    }
    static List<RoomColumnPainter.Stat> stats(String key, RoomColumnPainter.Tone tone, Object... args) {
        Object[] marked = new Object[args.length]; for (int i = 0; i < args.length; i++) { marked[i] = "\u0001" + args[i] + "\u0002"; }
        var out = new ArrayList<RoomColumnPainter.Stat>(); for (String part : t(key, marked).split(" · ")) { out.add(RoomColumnPainter.stat(part, tone)); } return out;
    }
    /** The room tab's board as the game draws it: the board's half of the panel, top on the body grid. */
    static void roomBoard(J2D s, SaoPalette p, String puzzle, String kind, int bx, int by, int bw, long now) {
        boolean shorted = kind.equals("circuit-short"), motor = kind.equals("circuit-motor"), ydone = kind.equals("circuit-y"), delta = kind.equals("circuit-delta");
        switch (puzzle) {
            case "light" -> { int cell = Math.max(7, Math.min(20, bw / 7)); PuzzleBoardPainter.light(s, p, bx + (bw - cell * 7) / 2, by, cell, new int[] {0, 1, 0}, now); }
            case "circuit" -> {
                int[] controls = shorted ? new int[] {3, 1, 1} : motor ? new int[] {0, 1, 2} : delta ? new int[] {0, 0, 0} : ydone ? new int[] {2, 2, 2} : new int[] {2, 2, 0};
                int state = shorted ? 2 : ydone || delta ? 1 : 0, stage = delta ? 3 : motor ? 2 : ydone ? 1 : 0;
                PuzzleBoardPainter.wiring(s, p, bx, by, bw, controls, state, stage,
                        new PuzzleBoardPainter.WiringLabels(t("saodg.ui.wiring.star"), t("saodg.ui.wiring.y"), t("saodg.ui.wiring.motor"), t("saodg.ui.wiring.delta")), now); }
            case "balance", "flow" -> {
                int[] controls = puzzle.equals("balance") ? new int[] {1, 0, 2} : new int[] {0, 2, 1};
                int[] values = puzzle.equals("balance") ? new int[] {12} : new int[] {3, 1, 2}, targets = puzzle.equals("balance") ? new int[] {13} : new int[] {3, 2, 1};
                String[] control = t("saodg.ui." + puzzle + "_controls", "\u0001").split("\u0001", -1);
                String[] parts = t("saodg.ui.puzzle_values", "\u0001", "\u0002").split("[\u0001\u0002]", -1);
                PuzzleBoardPainter.readout(s, p, bx, by, bw, control[0].trim(), control.length > 1 ? control[1].trim() : "", controls,
                        parts[0].trim(), parts.length > 1 ? parts[1].replaceAll("^[；;,，\\s]+", "").trim() : "", values, targets, now); }
            default -> {
                PuzzleBoardPainter.sealsBoard(s, p, bx, by, bw, new boolean[] {true, false, true}, now);
                wrapped(s, p, t("saodg.ui.puzzle_owned", "1 / 3"), bx + 4, by + PuzzleBoardPainter.SEALS_H + 6, bw - 8, 2, 0x8BE3AF); }
        }
    }
    static void oldLight(J2D s, int bx, int by, int cell, int[] mirrors) {
        var trace = cn.saodg.domain.puzzle.PuzzleProgress.beamTrace(mirrors);
        s.fill(bx, by, bx + cell * 7, by + cell * 7, 0xB8051018);
        for (int i = 1; i < trace.points().size(); i++) { var a = trace.points().get(i - 1); var b = trace.points().get(i);
            oldLine(s, bx + (int) ((a.x() + 2.5) * cell), by + (int) ((a.z() + 2.5) * cell), bx + (int) ((b.x() + 2.5) * cell), by + (int) ((b.z() + 2.5) * cell), trace.connected() ? 0xFF65DEA0 : 0xFF65BFE0); }
        int[][] nodes = {{0, 2}, {0, 0}, {2, 0}, {-1, 2}, {2, 2}};
        for (int i = 0; i < nodes.length; i++) { int px = bx + (int) ((nodes[i][0] + 2.5) * cell), py = by + (int) ((nodes[i][1] + 2.5) * cell);
            int color = i == 3 ? 0xFF69B6E8 : i == 4 ? 0xFFE6BA4C : mirrors[i] == 0 ? 0xFFE9EEEE : 0xFF384351; s.fill(px - 7, py - 7, px + 8, py + 8, color);
            if (i < 3) { String n = Integer.toString(i + 1); s.draw(n, px - s.textWidth(n) / 2F, py - 4, mirrors[i] == 0 ? 0xFF17232A : 0xFFFFFFFF, mirrors[i] != 0); } }
    }
    static void oldWiring(J2D s, int x, int y, int width, int[] controls, int color) {
        int[][] points = PuzzleBoardPainter.wiringPoints(x, y, width);
        s.fill(x, y, x + width, y + 137, 0xB8051018);
        for (var b : cn.saodg.domain.puzzle.DeltaStarWiring.bridges(Arrays.stream(controls).boxed().toList())) { var a = points[b.from().ordinal()]; var c = points[b.to().ordinal()]; oldLine(s, a[0], a[1], c[0], c[1], color); }
        for (var term : cn.saodg.domain.puzzle.DeltaStarWiring.Terminal.values()) { var q = points[term.ordinal()]; s.fill(q[0] - 3, q[1] - 3, q[0] + 4, q[1] + 4, 0xFF91B7C8); s.draw(term.name(), q[0] - s.textWidth(term.name()) / 2F, q[1] + 7, 0xFFFFFFFF, true); }
    }
    static void oldLine(J2D s, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.min(512, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= steps; i++) { double k = steps == 0 ? 0 : i / (double) steps; int px = x0 + (int) Math.round((x1 - x0) * k), py = y0 + (int) Math.round((y1 - y0) * k); s.fill(px, py, px + 2, py + 2, color); }
    }

    // ---- a long notice, paged three lines at a time (page 2) ----
    static void noticeLong(J2D s, SaoPalette p) {
        pack(s, GW, GH);
        String heading = t("saodg.notice.title.system"), body = t("saodg.puzzle.circuit", "U2→STAR · V2→STAR · W2→V1"); int accent = 0x8DD9F2;
        if (p == null) {
            int panelWidth = Math.min(300, GW - 24), left = (GW - panelWidth) / 2, top = Math.min(40, GH / 5); var all = s.wrap(body, panelWidth - 24);
            int visible = Math.min(all.size(), Math.max(1, (GH - top - 37) / 10)), pages = Math.max(1, (all.size() + visible - 1) / visible), page = Math.min(1, pages - 1), first = page * visible;
            int shown = Math.min(visible, all.size() - first), ph = 29 + shown * 10;
            s.fill(left, top, left + panelWidth, top + ph, 210 << 24 | 0x0B1723); s.fill(left, top, left + 2, top + ph, 0xFF000000 | accent);
            SaoPainter.outline(s, left, top, panelWidth, ph, 1, 130 << 24 | accent);
            s.text(heading, left + 12, top + 8, 0xFF000000 | accent); for (int i = 0; i < shown; i++) { s.text(all.get(first + i), left + 12, top + 23 + i * 10, 0xFFE1EDF3); }
            return;
        }
        var all = s.wrap(body, DungeonHudPainter.NOTICE_W - 2 * DungeonHudPainter.NOTICE_PAD);
        int visible = Math.min(3, all.size()), pages = (all.size() + visible - 1) / visible, page = 1, first = page * visible;
        var lines = new ArrayList<String>(); for (int i = first; i < first + visible; i++) { lines.add(i < all.size() ? all.get(i) : ""); }
        var card = HudDock.card(GW, GH, 3, DungeonHudPainter.NOTICE_W, DungeonHudPainter.noticeHeight(visible), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
        var g = s.g; var saved = g.getTransform(); g.translate(card.x(), card.y()); g.scale(card.scale(), card.scale());
        DungeonHudPainter.notice(s, p, card.width(), heading, lines, accent, 1, 2000, page, pages, 1000); g.setTransform(saved);
    }

    // ---- display settings ----
    static void settings(J2D s, SaoPalette p) {
        dim(s, p);
        var layout = new HudSettingsLayout(GW, GH); int left = layout.left(), top = layout.top(), pw = layout.panelWidth(), ph = layout.panelHeight();
        String[] rows = {t("saodg.display.hud", t("options.on")), t("saodg.display.minimap", t("options.on")), t("saodg.display.team", t("options.off")),
                t("saodg.display.scale", 85), t("saodg.display.horizontal", 0), t("saodg.display.vertical", 50)};
        float[] values = {-1, -1, -1, (.85F - .5F) / 1.5F, 0, .5F};
        int mx = left + 60, my = layout.rowY(3) + 10;
        if (p == null) {
            s.fill(left, top, left + pw, top + ph, 0xF0101A25); SaoPainter.outline(s, left, top, pw, ph, 1, 0xBD508DAB);
            String title = t("saodg.display.title"); s.draw(title, left + pw / 2F - s.textWidth(title) / 2F, top + 13, 0xFFEAF8FF, true);
            int upstreamRows = Math.max(0, Math.min(6, (ph - 92) / 23)); // 0.41.66 keeps 92 units for its note
            for (int i = 0; i < upstreamRows; i++) {
                int ry = layout.rowY(i); vanillaButton(s, left + 12, ry, pw - 24, 20, rows[i], true, i == 3);
                if (values[i] >= 0) { int bx = left + 12 + (int) (values[i] * (pw - 24 - 8)); s.fill(bx, ry, bx + 8, ry + 20, 0xFF000000); s.fill(bx + 1, ry + 1, bx + 7, ry + 19, 0xFFC6C6C6); s.draw(rows[i], left + 12 + (pw - 24 - s.textWidth(rows[i])) / 2F, ry + 6, 0xFFFFFFFF, true); }
            }
            if (upstreamRows < 6 && ph >= 76) { s.draw(t("saodg.display.scroll", 1, upstreamRows), left + 12, top + 24, 0xFFA6BDCB, true); }
            if (upstreamRows == 6 && ph >= 230) { int line = 0; for (String l : s.wrap(t("saodg.display.local_hint"), pw - 24)) { s.draw(l, left + 12, layout.hintY() + line++ * 9, 0xFFA6BDCB, true); } }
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
            if (layout.showHint()) { int line = 0; for (String l : s.wrap(t("saodg.display.local_hint"), pw - 24)) { s.text(l, left + 12, layout.hintY() + line++ * 9, p.muted()); } }
            SaoPainter.button(s, p, left + 12, layout.buttonY(), layout.buttonWidth(), 20, t("saodg.display.reset"), Role.PLAIN, true, false, false, false);
            SaoPainter.button(s, p, left + 16 + layout.buttonWidth(), layout.buttonY(), layout.buttonWidth(), 20, t("gui.done"), Role.CLOSE, true, false, false, false);
        }
        pointer(s, mx, my);
    }

    // ---- the SAO interface pack's HUD, as grey silhouettes (measured defaults: party of five, boss bar on) ----
    /** {width, height} -> {party bottom, SP arc left ink, armour top}, per GUI size; see HudDockTest. */
    static int[] packNumbers(int w, int h) {
        if (h <= 240) { return new int[] {131, 128, 176}; }
        if (h <= 270) { return new int[] {146, 82, 197}; }
        if (h <= 360) { return new int[] {148, 92, 288}; }
        return new int[] {147, 253, 469};
    }
    static void pack(J2D s, int w, int h) {
        int[] n = packNumbers(w, h); int ink = 0x8CF2F4F7, rim = 0xC0FFFFFF;
        java.util.function.Consumer<float[]> box = r -> { s.fill(r[0], r[1], r[2], r[3], ink); SaoPainter.outline(s, r[0], r[1], r[2] - r[0], r[3] - r[1], .5F, rim); };
        box.accept(new float[] {4, 4, 30, 14});                                  // FPS chip
        box.accept(new float[] {52, 28, 242, 50}); float rowH = (n[0] - 52) / 4F; for (int i = 0; i < 4; i++) { box.accept(new float[] {52, 52 + i * rowH + 2, 160, 52 + (i + 1) * rowH}); }
        float cx = w / 2F, cy = h / 2F; int arcTop = Math.max(90, (int) cy - 80), arcBottom = Math.min(h - 70, (int) cy + 80);
        box.accept(new float[] {n[1] + 12, arcTop, n[1] + 30, arcBottom}); box.accept(new float[] {w - n[1] - 30, arcTop, w - n[1] - 12, arcBottom});
        box.accept(new float[] {cx - 120, 4, cx + 120, 10}); box.accept(new float[] {cx - 110, 16, cx + 90, 26});   // compass, boss bar
        box.accept(new float[] {cx - 60, 34, cx + 60, 58});                         // Jade under the boss bar
        box.accept(new float[] {w - 90, 2, w - 2, 88}); box.accept(new float[] {w - 125, 28, w - 95, 62});      // minimap, LV badge
        box.accept(new float[] {w - 115, 90, w - 2, 134});                          // readout
        box.accept(new float[] {w - 32, 140, w - 2, Math.min(h - 4, 140 + 8 * 19)});     // skill column
        box.accept(new float[] {w - 150, 140, w - 36, 168});                        // quest card
        box.accept(new float[] {2, n[2], 42, h - 2});                               // armour
        box.accept(new float[] {cx - 91, h - 22, cx + 91, h - 2}); box.accept(new float[] {cx - 91, h - 29, cx + 91, h - 25});
        s.fill(cx - .5F, cy - 4, cx + .5F, cy + 4, 0xFFFFFFFF); s.fill(cx - 4, cy - .5F, cx + 4, cy + .5F, 0xFFFFFFFF);
    }

    // ---- HUD + notice ----
    static DungeonHudPainter.Data hudData() {
        return new DungeonHudPainter.Data(t("saodg.ui.phase.exploring"), false, t("saodg.ui.progress", 4, 9, "12:41"), 4 / 9F, 761,
                t("saodg.ui.route_keys_secrets", 2, 1, 3), t("saodg.ui.hud_deaths", 0), 0, t("saodg.objective.combat", 3, 1, 2), t("saodg.focus.control", 2), true, List.of());
    }
    static void hud(J2D s, SaoPalette p, boolean notice) {
        pack(s, GW, GH);
        String heading = t("saodg.notice.title.portal"), body = t("saodg.notice.portal"); int accent = 0xB77BE8;
        if (p == null) {
            int blockWidth = 190, blockHeight = 208;
            double scale = Math.min(.85, Math.min((GW - 8.0) / blockWidth, (GH - 8.0) / blockHeight));
            int hx = 4 + (int) Math.floor((GW - 8 - blockWidth * scale) * 1.0), hy = 4 + (int) Math.floor((GH - 8 - blockHeight * scale) * .32);
            var g = s.g; var saved = g.getTransform(); g.translate(hx, hy); g.scale(scale, scale);
            String[] lines = {t("saodg.ui.phase.exploring"), t("saodg.ui.progress", 4, 9, "12:41"), t("saodg.ui.route_keys_secrets", 2, 1, 3), t("saodg.ui.hud_deaths", 0), t("saodg.objective.combat", 3, 1, 2), t("saodg.focus.control", 2)};
            int[] colors = {0x8DD9F2, 0xE6F1F6, 0xEED490, 0xC8D6DE, 0xDCEAF0, 0xF0D693};
            s.fill(0, 0, blockWidth, blockHeight, 0xB8101A25); SaoPainter.outline(s, 0, 0, blockWidth, blockHeight, 1, 0xBD508DAB);
            for (int i = 0; i < lines.length; i++) { s.draw(s.fit(lines[i], blockWidth - 14), 7, 7 + i * 16, 0xFF000000 | colors[i], true); }
            map(s, 53, 108, 14); g.setTransform(saved);
            if (notice) {
                int panelWidth = Math.min(300, GW - 24), left = (GW - panelWidth) / 2, top = Math.min(40, GH / 5); var wrapped = s.wrap(body, panelWidth - 24); int ph = 29 + wrapped.size() * 10;
                s.fill(left, top, left + panelWidth, top + ph, 210 << 24 | 0x0B1723); s.fill(left, top, left + 2, top + ph, 0xFF000000 | accent);
                SaoPainter.outline(s, left, top, panelWidth, ph, 1, 130 << 24 | accent);
                s.text(heading, left + 12, top + 8, 0xFF000000 | accent); for (int i = 0; i < wrapped.size(); i++) { s.text(wrapped.get(i), left + 12, top + 23 + i * 10, 0xFFE1EDF3); }
            }
            return;
        }
        var lines = s.wrap(body, DungeonHudPainter.NOTICE_W - 2 * DungeonHudPainter.NOTICE_PAD); if (lines.size() > 3) { lines = lines.subList(0, 3); }
        hudAndNotice(s, p, hudData(), 3, notice ? lines : null, heading, accent, 0, 1, true);
    }

    /**
     * The docked HUD with a SYSTEM card: {@code stacked} places them as the game does now (HudDock.stack); otherwise
     * the card sits at the dock's top left over the HUD, as in 0.8e.
     */
    static void hudAndNotice(J2D s, SaoPalette p, DungeonHudPainter.Data data, int guiScale, List<String> lines, String heading, int accent,
                             int page, int pages, boolean hudShown) {
        int members = Math.min(4, data.team().size());
        var place = HudDock.place(GW, GH, guiScale, DungeonHudPainter.size(data.map(), members, false), DungeonHudPainter.size(data.map(), members, true), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
        int[] size = DungeonHudPainter.size(data.map(), members, place.horizontal());
        HudDock.Card card = null;
        if (lines != null) {
            int ch = DungeonHudPainter.noticeHeight(lines.size());
            if (hudShown) { var stack = HudDock.stack(GW, GH, guiScale, place, size, ch, .85, true); place = stack.hud(); card = stack.card(); }
            else { card = HudDock.card(GW, GH, guiScale, DungeonHudPainter.NOTICE_W, ch, .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y); }
        }
        var g = s.g; var saved = g.getTransform();
        if (hudShown) {
            g.translate(place.x(), place.y()); g.scale(place.scale(), place.scale());
            int[] at = DungeonHudPainter.paint(s, p, data, DungeonHudPainter.Motion.still(data), place.horizontal(), 900);
            if (at != null) { map(s, at[0], at[1], DungeonHudPainter.MAP_CELL); }
            g.setTransform(saved);
        }
        if (card != null) {
            g.translate(card.x(), card.y()); g.scale(card.scale(), card.scale());
            DungeonHudPainter.notice(s, p, card.width(), heading, lines, accent, 1, 2000, page, pages, 1000); g.setTransform(saved);
        }
    }

    /** The dock column: the HUD with a SYSTEM card under it (team of two, minimap on), and the card alone with the HUD off. */
    static void columnSheets(Path out) throws Exception {
        String heading = t("saodg.notice.title.clear"), body = t("saodg.room.completed", 9); int accent = 0x86DBAE;
        var base = hudData();
        var team = List.of(new DungeonHudPainter.Member("Kirito", "18/20", 0x8FE388, .9F, true), new DungeonHudPainter.Member("Asuna", "12/20", 0xE5B477, .6F, true));
        var data = new DungeonHudPainter.Data(base.phase(), base.alert(), base.progress(), base.roomShare(), base.seconds(), base.keys(), base.deaths(),
                base.deathCount(), base.objective(), base.focus(), true, team);
        String longBody = t("saodg.puzzle.circuit", "U2→STAR · V2→STAR · W2→V1");
        for (boolean dark : new boolean[] {false, true}) {
            for (int[] view : VIEWS) {
                GW = view[0]; GH = view[1]; int scale = view[2];
                for (String mode : new String[] {"hud", "long", "off"}) {
                    BufferedImage img = new BufferedImage(GW * scale, GH * scale, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = img.createGraphics(); hints(g); g.scale(scale, scale); world(g); J2D s = new J2D(g); pack(s, GW, GH);
                    int members = Math.min(4, data.team().size()); var place = HudDock.place(GW, GH, 3, DungeonHudPainter.size(true, members, false), DungeonHudPainter.size(true, members, true), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
                    int cw = mode.equals("off") ? DungeonHudPainter.NOTICE_W : DungeonHudPainter.size(true, members, place.horizontal())[0];
                    var all = s.wrap(mode.equals("long") ? longBody : body, cw - 2 * DungeonHudPainter.NOTICE_PAD);
                    int visible = Math.min(3, all.size()), pages = (all.size() + visible - 1) / visible, page = mode.equals("long") ? Math.min(1, pages - 1) : 0;
                    var lines = new ArrayList<String>(); for (int i = page * visible; i < page * visible + visible; i++) { lines.add(i < all.size() ? all.get(i) : ""); }
                    hudAndNotice(s, SaoPalette.of(dark), data, 3, lines, mode.equals("long") ? t("saodg.notice.title.system") : heading, mode.equals("long") ? 0x8DD9F2 : accent, page, pages, !mode.equals("off"));
                    g.dispose();
                    String name = "column-" + mode + "-" + (GH == 360 ? "1080p-gui3" : "720p-gui3") + "-" + (dark ? "dark" : "light") + ".png";
                    ImageIO.write(img, "png", out.resolve(name).toFile()); System.out.println("wrote " + name);
                }
            }
        }
    }

    /** Chat as Minecraft draws it: lines wrapped to the chat width over a dark band, bottom left above the hotbar. */
    static void chat(J2D s, List<String> messages) {
        int width = Math.min(320, GW - 8); var lines = new ArrayList<String>();
        for (String m : messages) { lines.addAll(s.wrap(m, width - 4)); }
        int bottom = GH - 40, top = bottom - lines.size() * 9;
        s.fill(2, top, 2 + width, bottom, 0x80000000);
        for (int i = 0; i < lines.size(); i++) { s.draw(lines.get(i), 4, top + 1 + i * 9, 0xFFFFFFFF, true); }
    }
    static String chatLine(J2D s, String line) {
        int room = Math.min(320, GW - 8) - 4;
        if (s.textWidth(line) <= room) { return line; }
        var out = new StringBuilder(); int w = s.textWidth("…");
        for (int i = 0; i < line.length(); ) { int cp = line.codePointAt(i); int a = s.advance(cp); if (w + a > room) { break; } out.appendCodePoint(cp); w += a; i += Character.charCount(cp); }
        return out + "…";
    }

    /** The puzzle instructions: BEFORE as a wall of chat, AFTER as the card in the HUD column with one chat line each. */
    static void puzzleCardSheets(Path out) throws Exception {
        String routes = "U2 → STAR | V2 → STAR | W2 → 断开";
        String[][] states = {
                {"circuit-p1", "saodg.puzzle.circuit", "0"}, {"circuit-p2", "saodg.puzzle.circuit", "1"},
                {"motor-ready", "saodg.puzzle.motor_ready", "0"}, {"short", "saodg.puzzle.short_circuit", "0"}, {"light", "saodg.puzzle.light", "0"}};
        var base = hudData();
        var team = List.of(new DungeonHudPainter.Member("Kirito", "18/20", 0x8FE388, .9F, true), new DungeonHudPainter.Member("Asuna", "12/20", 0xE5B477, .6F, true));
        var data = new DungeonHudPainter.Data(t("saodg.ui.phase.exploring"), false, base.progress(), base.roomShare(), base.seconds(), base.keys(), base.deaths(),
                base.deathCount(), t("saodg.objective.puzzle", t("saodg.puzzle.type.circuit")), base.focus(), true, team);
        for (boolean dark : new boolean[] {false, true}) {
            for (int[] view : VIEWS) {
                GW = view[0]; GH = view[1]; int scale = view[2];
                for (String[] state : states) {
                    String key = state[1]; int page = Integer.parseInt(state[2]);
                    String text = switch (key) {
                        case "saodg.puzzle.circuit" -> t(key, routes);
                        case "saodg.puzzle.short_circuit" -> t(key, 9);
                        case "saodg.puzzle.light" -> t(key, "/", "\\", "/");
                        default -> t(key); };
                    String headingKey = key.equals("saodg.puzzle.short_circuit") ? "saodg.room.kind.puzzle" : key.equals("saodg.puzzle.light") ? "saodg.puzzle.type.light" : "saodg.puzzle.type.circuit";
                    String heading = t(headingKey);
                    var history = new ArrayList<String>(); if (!key.equals("saodg.puzzle.circuit") && key.startsWith("saodg.puzzle.motor")) { history.add(t("saodg.puzzle.circuit", routes)); }
                    history.add(text);
                    BufferedImage[] sides = new BufferedImage[2];
                    for (int k = 0; k < 2; k++) {
                        sides[k] = new BufferedImage(GW * scale, GH * scale, BufferedImage.TYPE_INT_RGB);
                        Graphics2D g = sides[k].createGraphics(); hints(g); g.scale(scale, scale); world(g); J2D s = new J2D(g); pack(s, GW, GH);
                        var palette = SaoPalette.of(dark);
                        if (k == 0) { hudAndNotice(s, palette, data, 3, null, "", 0, 0, 1, true); chat(s, history); }
                        else {
                            int members = Math.min(4, data.team().size());
                            var place = HudDock.place(GW, GH, 3, DungeonHudPainter.size(true, members, false), DungeonHudPainter.size(true, members, true), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
                            int[] size = DungeonHudPainter.size(true, members, place.horizontal());
                            var blocks = cn.saodg.client.notice.PuzzleNoticeText.parse(text, heading);
                            var layout = cn.saodg.client.ui.PuzzleCardPainter.layout(blocks, size[0], s::textWidth);
                            int ch = DungeonHudPainter.noticeHeightFor(layout.pageHeight());
                            var stack = HudDock.stack(GW, GH, 3, place, size, ch, .85, true); place = stack.hud(); var card = stack.card();
                            var saved = g.getTransform(); g.translate(place.x(), place.y()); g.scale(place.scale(), place.scale());
                            int[] at = DungeonHudPainter.paint(s, palette, data, DungeonHudPainter.Motion.still(data), place.horizontal(), 900);
                            if (at != null) { map(s, at[0], at[1], DungeonHudPainter.MAP_CELL); }
                            g.setTransform(saved); g.translate(card.x(), card.y()); g.scale(card.scale(), card.scale());
                            boolean warn = blocks.stream().anyMatch(b -> b.tone() == cn.saodg.client.notice.PuzzleNoticeText.Tone.WARN);
                            float top = DungeonHudPainter.noticeFrame(s, palette, card.width(), ch, heading, warn ? 0xF08C8C : 0x8DD9F2, 1, 2000, Math.min(page, layout.pages() - 1), layout.pages());
                            cn.saodg.client.ui.PuzzleCardPainter.paint(s, palette, layout.page(Math.min(page, layout.pages() - 1)), card.width(), top + DungeonHudPainter.HEADER + 4, 1, 0);
                            g.setTransform(saved);
                            var lines = new ArrayList<String>();
                            for (String m : history) {
                                String h = m == text ? heading : t("saodg.puzzle.type.circuit");
                                lines.add(chatLine(s, cn.saodg.client.notice.PuzzleNoticeText.shortForm(h, cn.saodg.client.notice.PuzzleNoticeText.parse(m, h))));
                            }
                            int width = Math.min(320, GW - 8), bottom = GH - 40, topY = bottom - lines.size() * 9;
                            s.fill(2, topY, 2 + width, bottom, 0x80000000);
                            for (int i = 0; i < lines.size(); i++) { s.draw(lines.get(i), 4, topY + 1 + i * 9, 0xFFAAAAAA, true); }
                        }
                        g.dispose();
                    }
                    int w = sides[0].getWidth(), h = sides[0].getHeight(), label = 18 * scale, gap = 8 * scale;
                    BufferedImage sheet = new BufferedImage(w * 2 + gap, h + label, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = sheet.createGraphics(); hints(g);
                    String res = GH == 360 ? "1080p-gui3" : "720p-gui3";
                    g.setColor(new Color(0x1B1F24)); g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
                    g.setColor(Color.WHITE); g.setFont(new Font("PingFang SC", Font.BOLD, 11 * scale));
                    g.drawString("BEFORE (0.8e) · chat wall", 6 * scale, 13 * scale);
                    g.drawString("AFTER · " + (dark ? "Dark" : "Light") + " · " + (GH == 360 ? "1080p GUI 3" : "720p GUI 3") + " · " + state[0], w + gap + 6 * scale, 13 * scale);
                    g.drawImage(sides[0], 0, label, null); g.drawImage(sides[1], w + gap, label, null); g.dispose();
                    String name = "puzzle-" + state[0] + "-" + res + "-" + (dark ? "dark" : "light") + ".png";
                    ImageIO.write(sheet, "png", out.resolve(name).toFile()); System.out.println("wrote " + name);
                }
            }
        }
    }

    /** Docked HUD and notice at every size asked for, over the pack's HUD silhouettes. */
    static void dockSheet(Path out) throws Exception {
        int[][] views = {{960, 540, 2, 1920, 1080}, {640, 360, 3, 1920, 1080}, {480, 270, 4, 1920, 1080}, {640, 360, 2, 1280, 720}, {427, 240, 3, 1280, 720}};
        for (boolean dark : new boolean[] {false, true}) {
            int cellW = 960, cellH = 540, label = 26; BufferedImage sheet = new BufferedImage(cellW * 3 + 16, (cellH + label) * 4 + 8, BufferedImage.TYPE_INT_RGB);
            Graphics2D sg = sheet.createGraphics(); hints(sg); sg.setColor(new Color(0x1B1F24)); sg.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            int k = 0;
            for (int[] v : views) {
                for (boolean notice : new boolean[] {false, true}) {
                    GW = v[0]; GH = v[1];
                    BufferedImage img = new BufferedImage(v[3], v[4], BufferedImage.TYPE_INT_RGB); Graphics2D g = img.createGraphics(); hints(g); g.scale(v[2], v[2]);
                    world(g); J2D s = new J2D(g); hud(s, SaoPalette.of(dark), notice); g.dispose();
                    int col = k % 3, row = k / 3; k++;
                    if (row > 3) { continue; }
                    int x = col * (cellW + 8), y = row * (cellH + label);
                    sg.setColor(Color.WHITE); sg.setFont(new Font("PingFang SC", Font.BOLD, 16));
                    sg.drawString(v[3] + "x" + v[4] + " GUI " + v[2] + (notice ? " · notice in dock" : " · HUD docked") + " · " + (dark ? "Dark" : "Light"), x + 6, y + 19);
                    sg.drawImage(img.getScaledInstance(cellW, cellH * v[4] / v[4], Image.SCALE_SMOOTH), x, y + label, cellW, cellH, null);
                }
            }
            sg.dispose(); ImageIO.write(sheet, "png", out.resolve("hud-dock-all-sizes-" + (dark ? "dark" : "light") + ".png").toFile());
            System.out.println("wrote hud-dock-all-sizes-" + (dark ? "dark" : "light"));
        }
    }

    // ---- RewardChestScreen (地牢奖励箱): the screen's own positions, old paint | SAO paint ----
    static void chest(J2D s, SaoPalette p, String state) {
        dim(s, p);
        boolean chest = !state.equals("base"), empty = state.equals("empty"), idle = state.equals("confirm-idle"), confirm = state.equals("confirm") || idle, waiting = state.equals("pending") || state.equals("pending-anim");
        int offers = empty ? 0 : state.equals("pending") ? 1 : 2;
        int panelWidth = 320, panelHeight = chest && !empty ? 304 : 238;
        float scale = Math.max(.1F, Math.min(1, Math.min((GW - 12) / (float) panelWidth, (GH - 12) / (float) panelHeight)));
        int left = (int) ((GW / scale - panelWidth) / 2), top = (int) ((GH / scale - panelHeight) / 2), center = left + panelWidth / 2;
        var g = s.g; var saved = g.getTransform(); g.scale(scale, scale);
        String title = t("saodg.reward.chest_title");
        if (p == null) {
            g.setPaint(new GradientPaint(0, top, new Color(0x1A2B3D, false), 0, top + panelHeight, new Color(0x08101C))); g.setComposite(AlphaComposite.SrcOver.derive(.94F)); g.fillRect(left, top, panelWidth, panelHeight); g.setComposite(AlphaComposite.SrcOver);
            SaoPainter.outline(s, left, top, panelWidth, panelHeight, 1, 0xFF446376); s.fill(left + 18, top + 1, left + panelWidth - 18, top + 2, 0xFF7DD9F0);
            s.draw(title, center - s.textWidth(title) / 2F, top + 16, 0xFFEAFBFF, true);
        } else {
            // -Dskip: once 选择 has sent, the screen shows no waiting line (ChestStage.claimNoticeShown), so no step
            int windowHeight = RewardChestPaint.claimWindowHeight(panelHeight, state.equals("notice-long") ? 2 : state.startsWith("pending") && !(SKIP && state.equals("pending-anim")) ? 1 : 0);
            RewardChestPaint.window(s, p, left, top, panelWidth, windowHeight, top + panelHeight - 66, AGE, NOW);
            RewardChestPaint.titleMarks(s, p, center, top + 12, s.textWidth(title));
            s.text(title, center - s.textWidth(title) / 2, top + 12, p.title());
            if (chest && !empty) {
                RewardChestPaint.tick(s, p, left + 10, top + 11, QUICK, false); s.text(t("saodg.reward.skip_anim"), left + 23, top + 12, p.muted());
                RewardChestPaint.balance(s, p, left + panelWidth - 8, top + 8, List.of(String.format("%,d", XP_BEFORE)), List.of(RewardChestPaint.Chip.XP));
            }
        }
        List<Btn> buttons = new ArrayList<>(); List<Boolean> selected = new ArrayList<>();
        java.util.function.BiConsumer<Btn, Boolean> add = (b, sel) -> { buttons.add(b); selected.add(sel); };
        if (offers > 1) {
            String[] kinds = {"base", "chest"}; int tabWidth = 92;
            for (int i = 0; i < 2; i++) { add.accept(new Btn(left + (panelWidth - 2 * (tabWidth + 8) + 8) / 2 + i * (tabWidth + 8), top + 38, tabWidth, 20, t("saodg.reward.kind." + kinds[i]), Role.TAB, true), chest == (i == 1)); }
        } else if (offers == 1) {
            String sub = t("saodg.reward.choose_tier");
            if (p == null) { s.draw(sub, center - s.textWidth(sub) / 2F, top + 43, 0xFF86ABB9, true); } else { RewardChestPaint.subtitle(s, p, sub, center, top + 43); }
        }
        String[] tiers = {"common", "fine", "treasured"}; String choice = state.equals("pending") || RARE && state.endsWith("-idle") || RARE && state.equals("pending-anim") ? "treasured" : "fine";
        int hoverTier = state.equals("tier") ? 2 : -1;
        if (p != null && chest && !empty) { RewardChestPaint.stage(s, p, left + 6, top + 62, panelWidth - 12, 66, RewardChestPaint.glow(choice), NOW); }
        if (chest && !empty) {
            int stride = 72; OTHERS.clear();
            for (int i = 0; i < 3; i++) {
                int bx = left + (panelWidth - 3 * stride + 8) / 2 + i * stride, by = top + 68; boolean sel = tiers[i].equals(choice), act = !waiting;
                String label = t("saodg.reward.choice." + tiers[i]);
                if (p == null) {
                    s.fill(bx, by, bx + 64, by + 56, sel ? 0x604C4230 : 0xB00A1724); SaoPainter.outline(s, bx, by, 64, 56, 1, sel ? 0xFFE7CA80 : i == hoverTier ? 0xFF87DFF2 : 0xFF344E61);
                    var t2 = g.getTransform(); g.translate(bx + 16, by + 4); g.scale(2, 2); s.item("saodg:reward_chest_" + tiers[i], 0, 0); g.setTransform(t2);
                    s.draw(label, bx + 32 - s.textWidth(label) / 2F, by + 43, sel ? 0xFFE7CA80 : 0xFFB9D6E2, true);
                } else {
                    if (!(HIDE_CHOSEN && sel)) {
                        RewardChestPaint.tierCard(s, p, bx, by, 64, 56, label, tiers[i], sel, i == hoverTier && act, act || sel, NOW, 1);
                        if (sel && !STAGED) { RewardChestPaint.tierCharge(s, p, bx, by, 64, 56, tiers[i], HOLD_K, NOW); }
                        float[] art = RewardChestPaint.tierArt(bx, by, 64, 56, sel, i == hoverTier && act, NOW);
                        Chest3D.draw(g, tiers[i], false, art[0] + 16, art[1] + 16, 32, Math.sin(NOW / 1700.0 + tiers[i].length()) * 9);
                    }
                    if (sel) { CARD = new float[] {bx, by, 64, 56}; } else { OTHERS.add(new RewardOpening.Card(tiers[i], label, bx, by, 64, 56)); }
                }
            }
        }
        WELLS.clear(); WELL_ITEMS.clear();
        String[][] items = !chest ? new String[][] {{"minecraft:emerald", "4"}, {"minecraft:bread", "8"}, {"minecraft:experience_bottle", "4"}}
                : choice.equals("treasured") ? new String[][] {{"saodg:relic_shard", "12"}, {RARE ? "saodg:seal_core" : "saodg:sealed_core", "1"}, {"minecraft:diamond", "2"}, {"minecraft:enchanted_golden_apple", "1"}, {"minecraft:experience_bottle", "16"}, {"minecraft:netherite_scrap", "1"}}
                : new String[][] {{"saodg:relic_shard", "6"}, {"minecraft:emerald", "3"}, {"minecraft:golden_apple", "1"}, {"minecraft:experience_bottle", "8"}, {"minecraft:iron_ingot", "12"}, {"minecraft:arrow", "32"}, {"minecraft:gold_ingot", "5"}, {"minecraft:lapis_lazuli", "9"}, {"minecraft:name_tag", "1"}};
        if (empty) { items = new String[0][]; }
        if (ROUND == 2 && items.length > 3) { var r = new ArrayList<>(List.of(items)); java.util.Collections.rotate(r, 3); items = r.toArray(new String[0][]); }
        int visible = items.length, rows = (visible + 6) / 7, areaTop = top + (chest ? 140 : 72), slot = 26, hovered = state.equals("confirm") ? 2 : -1, mx = -100, my = -100;
        long xp = choice.equals("treasured") ? 240 : chest ? 120 : 40, kol = chest ? -150 : 0;
        if (p != null && !empty) {
            int acc = RewardChestPaint.glow(chest ? choice : "");
            int rowsT = (visible + 6) / 7, cols0 = Math.min(7, visible), y0 = areaTop + (78 - rowsT * slot) / 2;
            RewardChestPaint.tray(s, p, left + (panelWidth - cols0 * slot) / 2 - 4, y0 + 1, left + (panelWidth + cols0 * slot) / 2 + 4, y0 + rowsT * slot - 1, acc);
        }
        if (!empty) {
            String preview = t("saodg.reward.preview");
            if (p == null) { s.draw(preview, center - s.textWidth(preview) / 2F, top + (chest ? 128 : 60), 0xFF86ABB9, true); } else { RewardChestPaint.section(s, p, preview, left + 16, top + (chest ? 128 : 60), panelWidth - 32); }
            for (int i = 0; i < visible; i++) {
                int row = i / 7, columns = Math.min(7, visible - row * 7);
                int bx = left + (panelWidth - columns * slot) / 2 + i % 7 * slot, by = areaTop + (78 - rows * slot) / 2 + row * slot;
                if (p == null) { s.fill(bx, by, bx + slot, by + slot, 0xB00A1724); SaoPainter.outline(s, bx, by, slot, slot, 1, i == hovered ? 0xFF87DFF2 : 0xFF344E61); }
                else { float k = RewardChestPaint.wellLight(i, AGE);
                    if (RARE && items[i][0].equals("saodg:seal_core")) { RewardChestPaint.goldWell(s, p, bx + 5, by + 5, k, i == hovered); }
                    else { RewardChestPaint.well(s, p, bx + 5, by + 5, k, i == hovered, RewardChestPaint.ink(chest ? choice : "", p)); }
                    if (k < .35F) { continue; } }
                s.item(items[i][0], bx + 5, by + 5);
                if (!items[i][1].equals("1")) { if (p == null) { String c = items[i][1]; s.draw(c, bx + 5 + 17 - s.textWidth(c), by + 5 + 9, 0xFFFFFFFF, true); } else { ItemCount.paint(s, bx + 5, by + 5, items[i][1], 1); } }
                if (i == hovered) { mx = bx + 14; my = by + 14; }
                WELLS.add(new float[] {bx + 5, by + 5}); WELL_ITEMS.add(items[i]);
            }
            String cost = kol < 0 ? t("saodg.reward.chest_cost", -kol) : t("saodg.reward.chest_free"), xpLine = t("saodg.reward.chest_xp", xp);
            if (p == null) { String line = cost + " · " + xpLine; s.draw(line, center - s.textWidth(line) / 2F, top + panelHeight - 80, 0xFFD8BE86, true); }
            else { RewardChestPaint.summary(s, p, List.of(cost, xpLine), List.of(RewardChestPaint.Chip.COST, RewardChestPaint.Chip.XP), center, top + panelHeight - 84, 1); }
            String action = chest ? t("saodg.reward.chest_select") : confirm || waiting ? t("saodg.ui.confirm_claim") : t("saodg.reward.claim_base");
            add.accept(new Btn(left + 46, top + panelHeight - 60, 140, 24, action, Role.PRIMARY, !waiting), confirm && !chest);
            add.accept(new Btn(left + 198, top + panelHeight - 60, 76, 24, t("saodg.reward.close"), Role.CLOSE, true), false);
        } else {
            String e = t("saodg.reward.chest_empty");
            if (p == null) { s.draw(e, center - s.textWidth(e) / 2F, top + 110, 0xFFB9D6E2, true); } else { SaoPainter.empty(s, p, center, top + 96, e); }
            add.accept(new Btn(left + 110, top + panelHeight - 60, 100, 24, t("saodg.reward.close"), Role.CLOSE, true), false);
        }
        String notice = waiting && ChestStage.claimNoticeShown(SKIP && state.equals("pending-anim"), true, false) ? t("saodg.ui.action_pending") : "";
        // A notice longer than two lines (stand-in text: no server notice is that long today): cut with "…", whole in the hint.
        if (state.equals("notice-long")) {
            String text = t("saodg.guide.reward_flow"); var all = s.wrap(text, panelWidth - 48); var two = new ArrayList<>(all.subList(0, Math.min(2, all.size())));
            int nx = left + 60, ny = top + panelHeight - 24;
            if (p == null) { for (int i = 0; i < two.size(); i++) { s.draw(two.get(i), center - s.textWidth(two.get(i)) / 2F, top + panelHeight - 30 + i * 10, 0xFFE7CA80, true); } s.draw("…", left + panelWidth - 20, top + panelHeight - 20, 0xFFE7CA80, true); }
            else { String last = two.get(1); while (!last.isEmpty() && s.textWidth(last + "…") > panelWidth - 48) { last = last.substring(0, last.length() - 1); } two.set(1, last + "…"); RewardChestPaint.notice(s, p, two, center, top + panelHeight - 30, false, NOW); }
            for (int i = 0; i < buttons.size(); i++) { Btn b = buttons.get(i); if (p == null) { s.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), 0xB00A1724); SaoPainter.outline(s, b.x(), b.y(), b.w(), b.h(), 1, 0xFF344E61); s.draw(b.label(), b.x() + b.w() / 2F - s.textWidth(b.label()) / 2F, b.y() + (b.h() - 8) / 2F, 0xFFEAFBFF, true); } else { SaoPainter.button(s, p, b.x(), b.y(), b.w(), b.h(), b.label(), b.role(), b.active(), false, false, false); } }
            g.setTransform(saved);
            int sx = Math.round(nx * scale), sy = Math.round(ny * scale); List<String> tip = s.wrap(text, Math.max(80, Math.min(360, GW - 24)));
            if (p == null) { vanillaTooltip(s, tip, sx, sy); } else { hint(s, p, tip, sx, sy); }
            pointer(s, sx, sy); return;
        }
        for (int i = 0; i < buttons.size(); i++) {
            Btn b = buttons.get(i); boolean sel = selected.get(i);
            if (p == null) {
                s.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), sel ? 0x604C4230 : 0xB00A1724); SaoPainter.outline(s, b.x(), b.y(), b.w(), b.h(), 1, sel ? 0xFFE7CA80 : 0xFF344E61);
                s.draw(b.label(), b.x() + b.w() / 2F - s.textWidth(b.label()) / 2F, b.y() + (b.h() - 8) / 2F, b.active() ? 0xFFEAFBFF : 0xFF637D8F, true);
            } else {
                SaoPainter.button(s, p, b.x(), b.y(), b.w(), b.h(), b.label(), b.role(), b.active(), false, false, sel);
                if (sel && b.role() == Role.PRIMARY) { RewardChestPaint.confirmHalo(s, p, b.x(), b.y(), b.w(), b.h(), NOW); }
                if (chest && !STAGED && b.role() == Role.PRIMARY) { RewardChestPaint.holdRing(s, p, b.x(), b.y(), b.w(), b.h(), HOLD_K, choice); }
            }
        }
        if (!notice.isEmpty()) {
            if (p == null) { s.draw(notice, center - s.textWidth(notice) / 2F, top + panelHeight - 30, 0xFFE7CA80, true); }
            else { RewardChestPaint.notice(s, p, List.of(notice), center, top + panelHeight - 30, true, NOW); }
        }
        g.setTransform(saved);
        if (mx > 0) {
            int sx = Math.round(mx * scale), sy = Math.round(my * scale); List<String> tip = List.of(items[hovered][0] + " ×" + items[hovered][1], t("saodg.reward.chest_bound"));
            if (p == null) { vanillaTooltip(s, tip, sx, sy); } else { hint(s, p, tip, sx, sy); }
            pointer(s, sx, sy);
        } else if (hoverTier >= 0) {
            int bx = left + (panelWidth - 3 * 72 + 8) / 2 + hoverTier * 72 + 40, by = top + 100; pointer(s, Math.round(bx * scale), Math.round(by * scale));
        }
    }

    // ---- chest opening: frames, strip, MP4 ----
    static long AGE = 10_000, NOW = 900; static boolean HIDE_CHOSEN; static float[] CARD;
    static final List<float[]> WELLS = new ArrayList<>(); static final List<RewardOpening.Card> OTHERS = new ArrayList<>(); static final List<String[]> WELL_ITEMS = new ArrayList<>();
    /** -Dskip: 跳过动画 on: 选择 click → straight into the flash → result → click the chest → confirm → 开启 → flash → result. */
    static final boolean SKIP = Boolean.getBoolean("skip");
    static boolean STAGED = Boolean.getBoolean("staged") && !SKIP;
    /** -Dstaged: 选择 clicked at CLICK, the card lifts and waits (WAIT), the pointer holds the chest from PRESS for 1 s, the grant follows PENDING later. */
    static final long IDLE = 1300, HOLD = HoldToOpen.HOLD, PENDING = STAGED ? 120 : 200, CLICK = IDLE, WAIT = 1300, PRESS = CLICK + RewardOpening.LIFT + WAIT,
            START = SKIP ? IDLE + PENDING : STAGED ? PRESS + HOLD + PENDING : IDLE + HOLD + PENDING; static boolean STRIP_ONLY = Boolean.getBoolean("stripOnly"), RARE = Boolean.getBoolean("rare"), QUICK = Boolean.getBoolean("quick") || SKIP, REOPEN = Boolean.getBoolean("reopen") || SKIP;
    static final boolean CONFIRM = Boolean.getBoolean("confirmAgain") || SKIP; static long AGAIN_AT = Long.MAX_VALUE;
    static float HOLD_K, AGAIN_K; static RewardOpening.Spec PRIOR; static List<String[]> PRIOR_ITEMS = List.of(); static long XP_BEFORE = 12_360; static int ROUND = 1;
    static float held(long ms) { float r = Math.max(0, Math.min(1, ms / (float) HOLD)); return RewardChestPaint.ease(r); }

    /** One 1920x1080 frame (1080p GUI 3): idle, 长按打开宝箱 held 0.8 s, grant, opening, result (and, with -Dreopen, 长按再开一次 and a second opening). */
    static BufferedImage take(SaoPalette p, long ms) {
        GW = 640; GH = 360; int scale = 3;
        BufferedImage img = new BufferedImage(GW * scale, GH * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics(); hints(g); g.scale(scale, scale); world(g); J2D s = new J2D(g);
        NOW = ms; AGE = ms + 200; ROUND = 1; XP_BEFORE = 12_360; HOLD_K = 0; AGAIN_K = 0;
        int px = 640 / 2 - 160 + 46 + 70, py = (360 - 304) / 2 + 304 - 48;
        if (STAGED && ms >= CLICK && ms < START) { return stagedFrame(img, g, s, p, ms, px, py); }
        if (ms < START) {
            HOLD_K = SKIP || ms < IDLE ? 0 : ms < IDLE + HOLD ? held(ms - IDLE) : 0;
            long idleEnd = SKIP ? IDLE : IDLE + HOLD; // -Dskip: a single click on 选择 sends it
            chest(s, p, ms < idleEnd ? "confirm-idle" : "pending-anim");
            pointer(s, ms < IDLE - 500 ? px + (int) ((IDLE - 500 - ms) / 12) : px, py);
            if (ms >= IDLE && ms < (SKIP ? IDLE + 90 : IDLE + HOLD)) { pressed(s, px, py); }
        } else {
            long t = ms - START;
            chest(s, p, "confirm-idle"); var first = round1(160, 28, 304); long end = RewardOpening.end(first);
            // -DconfirmAgain: 跳过动画 on, so 再开一次 is a click → confirm → click 开启 (ACT ms later) instead of the 1 s hold
            long act = CONFIRM ? 900 : HOLD, again = end + 600, second = again + act + PENDING; AGAIN_AT = again;
            if (REOPEN && t >= second) {
                // the round-1 result the second opening carries on from (its layout, before the round-2 relayout)
                int ph0 = 304; PRIOR = round1((GW - 320) / 2, (GH - ph0) / 2, ph0); PRIOR_ITEMS = new ArrayList<>(WELL_ITEMS);
                ROUND = 2; XP_BEFORE += RARE ? 240 : 120; chest(s, p, "confirm-idle"); t -= second;
            }
            else if (REOPEN && t >= again) { AGAIN_K = CONFIRM ? 0 : Math.min(1, (t - again) / (float) HOLD); } // linear: full exactly at 1 s
            g.dispose(); img = new BufferedImage(GW * scale, GH * scale, BufferedImage.TYPE_INT_RGB); g = img.createGraphics(); hints(g); g.scale(scale, scale); world(g); s = new J2D(g);
            opening(s, p, t, ms);
            if (REOPEN && ROUND == 1 && t >= again - 400) {
                int ph = 304, left = (GW - 320) / 2, top = (GH - ph) / 2; var sp = spec(left, top, ph);
                int ex = Math.round(sp.cx()), ey = Math.round(sp.cy() + 4);
                if (CONFIRM && t >= again) { // over to 开启, click it
                    var ok = RewardOpening.confirmBox(sp).ok(); int ox = Math.round(ok[0] + ok[2] / 2), oy = Math.round(ok[1] + ok[3] / 2);
                    float k = RewardChestPaint.ease((t - again - 200) / 400F); int x = Math.round(ex + (ox - ex) * k), y = Math.round(ey + (oy - ey) * k);
                    pointer(s, x, y); if (t < again + 90 || t >= again + act - 90 && t < again + act) { pressed(s, x, y); }
                } else {
                    pointer(s, t < again ? ex + (int) ((again - t) / 8) : ex, ey);
                    if (t >= again && t < again + act) { pressed(s, ex, ey); }
                }
            }
        }
        s.draw("item icons: preview stand-ins · chests: Angry's models redrawn", 6, GH - 12, 0xD0FFFFFF, true);
        g.dispose(); return img;
    }
    /**
     * -Dstaged: 选择 clicked → the chosen card lifts to the middle and waits (长按宝箱开启 under it, 返回 / 关闭 below) → the pointer
     * holds the chest: ring, pump, shake and darkening run on the hold for exactly 1 s → the request; the opening follows from the burst.
     */
    static BufferedImage stagedFrame(BufferedImage img, Graphics2D g, J2D s, SaoPalette p, long ms, int px, int py) {
        chest(s, p, "confirm-idle"); // lays out the cards and wells the stage starts from
        int scale = 3; g.dispose(); img = new BufferedImage(GW * scale, GH * scale, BufferedImage.TYPE_INT_RGB); g = img.createGraphics(); hints(g); g.scale(scale, scale); world(g); s = new J2D(g);
        SaoPainter.backdrop(s, p, GW, GH, 1);
        int ph = 304, left = (GW - 320) / 2, top = (GH - ph) / 2, center = left + 160; String title = t("saodg.reward.chest_title");
        var spec = spec(left, top, ph).staged(true);
        long since = ms - CLICK, lift = Math.min(RewardOpening.LIFT, since), held = ms - PRESS;
        float charge = held < 0 ? 0 : Math.min(1, held / (float) HOLD), ring = charge; // linear: full exactly at 1 s
        RewardChestPaint.window(s, p, left, top, 320, RewardOpening.stagedHeight(spec, ph - RewardChestPaint.TRIM, lift), top + ph - 66, 10_000, ms);
        RewardChestPaint.titleMarks(s, p, center, top + 12, s.textWidth(title)); s.text(title, center - s.textWidth(title) / 2, top + 12, p.title());
        RewardChestPaint.tick(s, p, left + 10, top + 11, QUICK, false); s.text(t("saodg.reward.skip_anim"), left + 23, top + 12, p.muted());
        RewardChestPaint.balance(s, p, left + 320 - 8, top + 8, List.of(String.format("%,d", XP_BEFORE)), List.of(RewardChestPaint.Chip.XP));
        String hint = lift >= RewardOpening.LIFT && held < 0 ? t("saodg.reward.chest_hold_hint") : null;
        var sprites = RewardOpening.staged(s, p, spec, lift, false, charge, ring, hint, ms, ms);
        for (var sprite : sprites) {
            if (sprite.item() < 0) {
                String tier = sprite.item() == -1 ? spec.tier() : spec.others().get(-2 - sprite.item()).tier();
                Chest3D.draw(g, tier, false, sprite.cx(), sprite.cy(), 16 * sprite.scale(), sprite.item() < -1 ? Math.sin(ms / 1700.0 + tier.length()) * 9 : 0);
                continue;
            }
            var t2 = g.getTransform(); g.translate(sprite.cx(), sprite.cy()); g.scale(sprite.scale(), sprite.scale()); s.item(WELL_ITEMS.get(sprite.item())[0], -8, -8); g.setTransform(t2);
        }
        boolean sent = held >= HOLD;
        SaoPainter.button(s, p, left + 46, top + ph - 60, 140, 24, t("saodg.reward.chest_back"), Role.PRIMARY, !sent, false, false, false);
        SaoPainter.button(s, p, left + 198, top + ph - 60, 76, 24, t("saodg.reward.close"), Role.CLOSE, true, false, false, false);
        // pointer: on 选择 for the click, then over to the chest, held there for the full second
        var box = RewardOpening.lifted(spec); int cx = Math.round(spec.cx()), cy = Math.round(box[1] + box[3] / 2 + 4);
        long travel = 600, leave = RewardOpening.LIFT + 300;
        int x = since < leave ? px : since < leave + travel ? Math.round(px + (cx - px) * RewardChestPaint.ease((since - leave) / (float) travel)) : cx;
        int y = since < leave ? py : since < leave + travel ? Math.round(py + (cy - py) * RewardChestPaint.ease((since - leave) / (float) travel)) : cy;
        pointer(s, x, y);
        if (since < 90 || held >= 0 && held < HOLD) { pressed(s, x, y); }
        s.draw("item icons: preview stand-ins · chests: Angry's models redrawn", 6, GH - 12, 0xD0FFFFFF, true);
        g.dispose(); return img;
    }
    /** A held click: a small ring under the pointer tip. */
    static void pressed(J2D s, int x, int y) { SaoPainter.ring(s, x, y, 4, 1, 0xC0FFFFFF); }
    static RewardOpening.Spec spec(int left, int top, int ph) {
        String tier = RARE ? "treasured" : "fine"; var rare = new ArrayList<Boolean>(); for (String[] it : WELL_ITEMS) { rare.add(RARE && it[0].equals("saodg:seal_core")); }
        return RewardOpening.compose(new RewardOpening.Card(tier, t("saodg.reward.choice." + tier), CARD[0], CARD[1], CARD[2], CARD[3]), new ArrayList<>(OTHERS),
                left, top, 320, ph - 10, new ArrayList<>(WELLS),
                List.of(t("saodg.reward.chest_cost", 150), t("saodg.reward.chest_xp", RARE ? 240 : 120)), List.of(RewardChestPaint.Chip.COST, RewardChestPaint.Chip.XP), false, rare).quick(QUICK);
    }
    /** The first opening's spec: -Dskip starts at the flash from the claim screen as it was at 选择 (trimmed, no waiting line), -Dstaged after the hold, else the old flow. */
    static RewardOpening.Spec round1(int left, int top, int ph) { var sp = spec(left, top, ph); return SKIP ? sp.again(RewardChestPaint.claimWindowHeight(ph, 0)) : sp.staged(STAGED); }
    static void opening(J2D s, SaoPalette p, long t, long now) {
        SaoPainter.backdrop(s, p, GW, GH, 1);
        int ph = 304, left = (GW - 320) / 2, top = (GH - ph) / 2, center = left + 160; String title = t("saodg.reward.chest_title");
        boolean again = ROUND == 2 && PRIOR != null;
        var spec = again ? spec(left, top, ph).again(PRIOR.finalHeight()) : ROUND == 1 ? round1(left, top, ph) : spec(left, top, ph);
        boolean ticked = QUICK; long since = t;
        if (ROUND == 2 && CONFIRM) { spec = spec.quick(true); ticked = true; }
        int wh = RewardOpening.windowHeight(spec, t);
        RewardChestPaint.window(s, p, left, top, 320, wh, top + wh, 10_000, now);
        RewardChestPaint.tick(s, p, left + 10, top + 11, ticked, false); s.text(t("saodg.reward.skip_anim"), left + 23, top + 12, p.muted()); // 跳过动画 stays
        List<RewardOpening.Sprite> handed = again ? RewardOpening.handover(s, p, PRIOR, spec, t, CONFIRM ? 0 : 1, now) : List.of(); // click + 开启 had no hold ring
        boolean direct = SKIP && ROUND == 1; // -Dskip: the claim screen (pending) fades out under the flash
        if (direct) { handed = RewardOpening.leave(s, p, spec, new RewardOpening.Leaving(List.of(t("saodg.reward.kind.base"), t("saodg.reward.kind.chest")), 1, null, t("saodg.reward.preview"),
                t("saodg.reward.chest_select"), t("saodg.reward.close"), List.of(), ph), t, now); }
        else if (!again) { RewardOpening.footer(s, p, spec, t, ph, t("saodg.reward.chest_back"), t("saodg.reward.close")); }
        RewardChestPaint.titleMarks(s, p, center, top + 12, s.textWidth(title)); s.text(title, center - s.textWidth(title) / 2, top + 12, p.title());
        long gain = RARE ? 240 : 120; float count = RewardChestPaint.ease((t - RewardOpening.summaryAtReal(spec)) / 700F);
        RewardChestPaint.balance(s, p, left + 320 - 8, top + 8, List.of(String.format("%,d", Math.round(XP_BEFORE + gain * (double) count))), List.of(RewardChestPaint.Chip.XP));
        var sprites = new ArrayList<>(RewardOpening.paint(s, p, spec, t, now));
        if ((again || direct) && RewardOpening.priorChest(spec, t)) { sprites.removeIf(x -> x.item() == -1); }
        if (REOPEN && ROUND == 1 && t >= RewardOpening.end(spec)) {
            boolean confirming = CONFIRM && since >= AGAIN_AT;
            RewardOpening.reopen(s, p, spec, AGAIN_K >= 1 || confirming ? "" : t(CONFIRM ? "saodg.reward.open_again_click" : "saodg.reward.open_again"), AGAIN_K, now);
            if (confirming && since < AGAIN_AT + 900) { RewardOpening.confirm(s, p, spec, t("saodg.reward.again_title"), t("saodg.reward.again_cost", 150), t("saodg.reward.again_ok"), t("saodg.reward.again_cancel"), since >= AGAIN_AT + 600, false, now); }
        }
        for (var sprite : handed) {
            var items = direct ? WELL_ITEMS : PRIOR_ITEMS;
            if (sprite.item() < 0) {
                if (direct) { String tier = sprite.item() == -1 ? spec.tier() : spec.others().get(-2 - sprite.item()).tier(); Chest3D.draw(s.g, tier, false, sprite.cx(), sprite.cy(), 16 * sprite.scale(), Math.sin(now / 1700.0 + tier.length()) * 9); }
                else { Chest3D.draw(s.g, PRIOR.tier(), true, sprite.cx(), sprite.cy(), 16 * sprite.scale(), 0); }
                continue;
            }
            var t2 = s.g.getTransform(); s.g.translate(sprite.cx(), sprite.cy()); s.g.scale(sprite.scale(), sprite.scale()); s.item(items.get(sprite.item())[0], -8, -8); s.g.setTransform(t2);
            String c = items.get(sprite.item())[1]; int a = Math.round(255 * RewardOpening.handoverAlpha(spec, t)); // count labels fade with their items
            if (!c.equals("1") && a > 4) { var w = direct ? spec.fromWells().get(sprite.item()) : PRIOR.wells().get(sprite.item()); ItemCount.paint(s, w[0], w[1], c, a / 255F); }
        }
        for (var sprite : sprites) {
            if (sprite.item() < 0) {
                boolean open = sprite.item() == RewardOpening.OPEN_CHEST; String tier = sprite.item() == -1 || open ? spec.tier() : spec.others().get(-2 - sprite.item()).tier();
                Chest3D.draw(s.g, tier, open, sprite.cx(), sprite.cy(), 16 * sprite.scale(), sprite.item() < -1 && !open ? Math.sin(now / 1700.0 + tier.length()) * 9 : 0);
                continue;
            }
            String id = WELL_ITEMS.get(sprite.item())[0];
            var t2 = s.g.getTransform(); s.g.translate(sprite.cx(), sprite.cy()); s.g.scale(sprite.scale(), sprite.scale()); s.item(id, -8, -8); s.g.setTransform(t2);
            if (sprite.count() && !WELL_ITEMS.get(sprite.item())[1].equals("1")) { var w = spec.wells().get(sprite.item()); ItemCount.paint(s, w[0], w[1], WELL_ITEMS.get(sprite.item())[1], 1); }
        }
        RewardOpening.over(s, p, spec, t, now);
    }

    static void anim(Path out, Path frames) throws Exception {
        Files.createDirectories(out);
        for (boolean dark : new boolean[] {false, true}) {
            var p = SaoPalette.of(dark); String theme = dark ? "dark" : "light";
            Path dir = frames.resolve(theme); Files.createDirectories(dir);
            int fps = 30; long total = Long.getLong("total", STAGED ? 9600 : 7200);
            for (int f = 0; !STRIP_ONLY && f * 1000L / fps < total; f++) { ImageIO.write(take(p, f * 1000L / fps), "png", dir.resolve(String.format("f%04d.png", f)).toFile()); }
            long base = Boolean.getBoolean("absolute") ? 0 : START; long[] at = java.util.Arrays.stream(System.getProperty("at", "0,340,890,1060,1500,1900,2100,2250,2420,2560,2700,3400").split(",")).mapToLong(Long::parseLong).toArray();
            int cw = 960, ch = 540, label = 30; BufferedImage strip = new BufferedImage(cw * 4 + 24, (ch + label) * 3, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = strip.createGraphics(); hints(g); g.setColor(new Color(0x1B1F24)); g.fillRect(0, 0, strip.getWidth(), strip.getHeight());
            for (int i = 0; i < at.length; i++) {
                BufferedImage fr = take(p, base + at[i]); int x = (i % 4) * (cw + 8), y = (i / 4) * (ch + label);
                g.setColor(Color.WHITE); g.setFont(new Font("PingFang SC", Font.BOLD, 18)); g.drawString(String.format("t = %.2f s", at[i] / 1000.0) + "  ·  " + (dark ? "Dark" : "Light") + System.getProperty("caption", ""), x + 6, y + 21);
                g.drawImage(fr, x, y + label, cw, ch, null);
            }
            g.dispose(); ImageIO.write(strip, "png", out.resolve(System.getProperty("name", "opening-strip") + "-1080p-gui3-" + theme + ".png").toFile());
            System.out.println("frames " + theme);
        }
    }
    /** New chest UI against the last pass: BEFORE is the right half of the earlier sheet. */
    static void chestSheets(Path old, Path out) throws Exception {
        Files.createDirectories(out);
        for (String scene : new String[] {"tier", "confirm", "pending", "base", "empty"}) for (boolean dark : new boolean[] {false, true}) for (int[] view : VIEWS) {
            GW = view[0]; GH = view[1]; String res = GH == 360 ? "1080p-gui3" : "720p-gui3", theme = dark ? "dark" : "light";
            Path prior = old.resolve("chest-" + scene + "-" + res + "-" + theme + ".png"); if (!Files.exists(prior)) { continue; }
            BufferedImage was = ImageIO.read(prior.toFile()); int w = GW * 3, h = GH * 3, label = 54, gap = 24;
            BufferedImage before = was.getSubimage(was.getWidth() - w, was.getHeight() - h, w, h);
            NOW = 900; AGE = 10_000; BufferedImage after = frame("chest-" + scene, SaoPalette.of(dark), 3);
            BufferedImage sheet = new BufferedImage(w * 2 + gap, h + label, BufferedImage.TYPE_INT_RGB); Graphics2D g = sheet.createGraphics(); hints(g);
            g.setColor(new Color(0x1B1F24)); g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight()); g.setColor(Color.WHITE); g.setFont(new Font("PingFang SC", Font.BOLD, 33));
            g.drawString(System.getProperty("beforeLabel", "BEFORE (pass 1)"), 18, 39); g.drawString("AFTER · " + (dark ? "Dark" : "Light") + " · " + (GH == 360 ? "1080p GUI 3" : "720p GUI 3") + " · chest-" + scene, w + gap + 18, 39);
            g.drawImage(before, 0, label, null); g.drawImage(after, w + gap, label, null); g.dispose();
            ImageIO.write(sheet, "png", out.resolve("chest-" + scene + "-" + res + "-" + theme + ".png").toFile());
        }
    }
}
