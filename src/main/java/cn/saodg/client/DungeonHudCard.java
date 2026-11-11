package cn.saodg.client;

import cn.saodg.client.ui.GuiSurface;
import cn.saodg.client.ui.PuzzleCardPainter;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.ui.SaodgTheme;
import cn.saodg.client.ui.window.WindowKit;
import cn.saodg.client.view.UiData;
import cn.saodg.client.view.UiMessages;
import cn.saodg.client.view.UiModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The run's HUD card: a navy plate with an amber edge in both themes, the phase with its room and clock on the first row,
 * the room bar under it, key, secret and death stats with marks, the objective and focus, the small map beside one-line
 * member rows. Docked by {@link HudDock} and the player's sliders. At the default 85% scale it stays within 128x102 GUI
 * units. Laid out when the state changes, drawn every frame; notices are the same plate under it.
 */
public final class DungeonHudCard {
    public static void install() { cn.saodg.client.view.HudUi.register(DungeonHudCard::render); }

    static final int WIDTH = 150, TALLEST = 120;
    private static final float PAD = 5, LINE = 11.5F, MAP = 34, MATE = 12.5F, GAUGE = 3.5F;
    private static final int BODY = 0xC4182029, WELL = 0xE0141A21, HALO = 0x50000000, LABEL = 0xFFCFD6DE, WHITE = 0xFFF9FBFC, CYAN = 0xFF7FDCEA, GOLD = 0xFFF0D693, DOWN = 0xFFFF8A7A;
    private static final int KEY = 1, BOSS_KEY = 2, SECRET = 3, DEATH = 4, FOCUS = 5;
    private record Piece(String text, float x, float y, int ink, int icon, String tail, float tailX) {}
    private record Mate(String name, String status, float ratio, boolean down, boolean known) {}
    /** HUD colours for the notice plate: the card's navy in both themes. */
    private static final SaoPalette NOTICE_LIGHT = navy(SaoPalette.LIGHT), NOTICE_DARK = navy(SaoPalette.DARK);
    private static SaoPalette navy(SaoPalette p) {
        return new SaoPalette(true, p.band(), p.body(), p.lip(), p.gloss(), p.edge(), p.shadow(), 0xFF56617A, p.title(), p.ink(), p.muted(), p.row(), p.rowRim(), p.rowOff(), p.badge(), p.wellRing(),
                p.amber(), p.amberPale(), p.onAmber(), p.ok(), p.no(), p.chip(), p.plate(), p.scrim(), BODY, BODY, WHITE, LABEL);
    }
    private static final WindowKit.Motion MOTION = new WindowKit.Motion();
    private static final List<Piece> PIECES = new ArrayList<>();
    private static final List<Mate> MATES = new ArrayList<>();
    private static long laidGeneration = -1, laidAt, lastFlash;
    private static String laidKeys = ""; private static int laidDeaths = -1;
    private static float height, matesY, mateStep = MATE, mapTile = MAP, progress = -1;
    private static boolean alert, showMap;
    private static CompoundTag mapRun; private static int bx0, bz0, span;

    private static void render(UiModels.Hud model, GuiGraphics g, float partial, int width, int height0) {
        var minecraft = Minecraft.getInstance(); var prefs = model.state().preferences();
        double guiScale = minecraft.getWindow().getGuiScale();
        if (!model.visible()) {
            // No card on screen: the notice takes its spot.
            var alone = DungeonNotifications.frame(width, height0, WIDTH);
            if (alone != null && !model.hideGui()) { notice(g, alone, HudDock.card(width, height0, guiScale, WIDTH, alone.height(), prefs.scale(), prefs.x(), prefs.y())); }
            else if (alone == null && !model.hideGui() && prefs.hud()) { observed(model, g, width, height0, guiScale); }
            return;
        }
        long now = model.now();
        if (model.state().generation() != laidGeneration || now - laidAt >= 250) { layout(model, cn.saodg.client.ui.type.SaoType.hud(), now); }
        int[] size = {WIDTH, Math.round(height)};
        var place = HudDock.place(width, height0, guiScale, size, size, prefs.scale(), prefs.x(), prefs.y());
        var frame = DungeonNotifications.frame(width, height0, WIDTH);
        if (frame == null) { frame = DungeonNotifications.consoleFrame(model.state().room().copy(), WIDTH, now); }
        HudDock.Card card = null;
        if (frame != null) {
            var stack = HudDock.stack(width, height0, guiScale, place, size, frame.height(), prefs.scale(), HudDock.docked(prefs.x(), prefs.y()));
            place = stack.hud(); card = stack.card();
        }
        float scale = (float) place.scale();
        g.pose().pushPose(); g.pose().translate(place.x(), place.y(), 0); g.pose().scale(scale, scale, 1);
        draw(g, cn.saodg.client.ui.type.SaoType.hud(), place.x(), place.y(), scale, guiScale, now);
        g.pose().popPose();
        if (card != null) { notice(g, frame, card); }
        else { float y = (float) (place.y() + (height + HudDock.GAP) * scale); observedAt(model, g, place.x(), y, scale, now); }
    }

    // ---- layout ----
    private static final Pattern COUNT_THEN_CLAUSE = Pattern.compile("^(.*?)%(?:\\d+\\$)?[sd]\\s*[；;，,。.]\\s*\\S.*$", Pattern.DOTALL);
    /** The starred-enemy line stops at the count on this card. A wording with no clause after the count stays whole. */
    private static String starred(int count) {
        var m = COUNT_THEN_CLAUSE.matcher(Language.getInstance().getOrDefault("saodg.objective.starred"));
        return m.matches() ? m.group(1) + count : Component.translatable("saodg.objective.starred", count).getString();
    }
    private static void layout(UiModels.Hud model, Font font, long now) {
        laidGeneration = model.state().generation(); laidAt = now;
        var state = model.state(); var run = state.run(); var room = state.room(); var prefs = state.preferences();
        PIECES.clear(); MATES.clear();
        String phase = run.text("phase"); alert = phase.equals("BOSS_READY") || phase.equals("BOSS_ACTIVE");
        float inner = WIDTH - 2 * PAD, y = PAD;
        // First row: the phase, its room and clock at the right. Second: the bar.
        String title = Component.translatable("saodg.ui.phase." + phase.toLowerCase(java.util.Locale.ROOT)).getString();
        String clock = Component.translatable("saodg.ui.progress", run.integer("completed"), run.integer("total"), ClientState.time(run.number("elapsed"))).getString();
        PIECES.add(new Piece(fit(font, title, inner - font.width(clock) - 5), 0, y, CYAN, 0, null, 0));
        PIECES.add(new Piece(clock, inner - font.width(clock), y, WHITE, 0, null, 0));
        y += LINE; progress = run.integer("total") > 0 ? Math.min(1, run.integer("completed") / (float) run.integer("total")) : -1;
        if (progress >= 0) { y += GAUGE; }
        // Stats with marks; each label quiet, its number in the stat's ink.
        String keys = Component.translatable("saodg.ui.route_keys_secrets", run.integer("route_keys"), run.integer("keys"), run.integer("secrets")).getString();
        if (!keys.equals(laidKeys) || run.integer("deaths") != laidDeaths) { if (!laidKeys.isEmpty()) { lastFlash = now; } laidKeys = keys; laidDeaths = run.integer("deaths"); }
        var parts = WindowKit.parts(keys); int[] icons = {KEY, BOSS_KEY, SECRET}; float at = 0;
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i); int cut = part.lastIndexOf(' ');
            String label = cut > 0 ? part.substring(0, cut + 1) : part, number = cut > 0 ? part.substring(cut + 1) : null;
            float w = 8 + font.width(part);
            if (at > 0 && at + w > inner) { at = 0; y += LINE; }
            PIECES.add(new Piece(label, at, y, LABEL, i < icons.length ? icons[i] : 0, number, font.width(label)));
            at += w + 4;
        }
        // Deaths and the objective share a row when they fit, in reading order.
        String deaths = Component.translatable("saodg.ui.hud_deaths", run.integer("deaths")).getString();
        if (at + 8 + font.width(deaths) > inner) { y += LINE; at = 0; }
        PIECES.add(new Piece(deaths, at, y, run.integer("deaths") > 0 ? DOWN : LABEL, DEATH, null, 0));
        at += 8 + font.width(deaths) + 5;
        if (!room.empty()) {
            String objective = room.text("objective").equals("saodg.objective.starred") ? starred(room.integer("remaining")) : DungeonScreen.objective(room.copy()).getString();
            for (var line : wrap(font, objective, inner)) {
                if (at + font.width(line) > inner) { at = 0; y += LINE; }
                PIECES.add(new Piece(line, at, y, WHITE, 0, null, 0)); at += font.width(line) + 5;
            }
            var focus = room.child("focus");
            String text = focus.text("label").isEmpty() ? objective : focus.text("label").equals("saodg.objective.starred") ? starred(focus.integer("number")) : Component.translatable(focus.text("label"), focus.integer("number")).getString();
            if (!text.equals(objective)) {
                y += LINE; at = 0;
                for (var line : wrap(font, text, inner - 8)) { PIECES.add(new Piece(line, at, y, GOLD, at == 0 ? FOCUS : 0, null, 0)); at = inner; y += LINE; }
                y -= LINE;
            }
        }
        y += LINE + 2; matesY = y;
        // Small map and one-line members: every indicator stays, the map thumbs what is really known.
        showMap = prefs.minimap() && !run.rows("rooms").isEmpty();
        if (showMap) { mapRun = run.copy(); bounds(run); }
        if (prefs.team()) {
            for (var member : state.team()) {
                if (MATES.size() >= 4) { break; }
                var view = PartyMemberView.read(member.copy());
                String detail = Component.translatable("saodg.ui.hud_member." + view.status()).getString(); if (view.healthKnown()) { detail += " " + view.healthText(); }
                MATES.add(new Mate(member.text("name"), detail, view.fraction(), view.status().equals("downed"), view.healthKnown()));
            }
        }
        // Members close up rather than leave the card when the rows above took more lines.
        mapTile = cn.saodg.client.ui.DungeonHudPainter.scaledMapDimension(Math.round(MAP), prefs.mapSize());
        mateStep = MATES.isEmpty() ? MATE : Math.max(11, Math.min(MATE, (TALLEST - (y + PAD - 1)) / MATES.size()));
        float block = Math.max(showMap ? mapTile : 0, MATES.size() * mateStep);
        height = Math.min(TALLEST, y + (block > 0 ? block : -2) + PAD - 1);
    }
    private static void bounds(UiData run) {
        int x0 = 6, z0 = 6, x1 = 0, z1 = 0;
        for (var room : run.rows("rooms")) { for (var cell : room.rows("cells")) { int x = cell.integer("x"), z = cell.integer("z"); x0 = Math.min(x0, x); z0 = Math.min(z0, z); x1 = Math.max(x1, x + 1); z1 = Math.max(z1, z + 1); } }
        if (x1 <= x0) { x0 = z0 = 0; x1 = z1 = 6; }
        span = Math.max(x1 - x0, z1 - z0); bx0 = x0 - (span - (x1 - x0)) / 2; bz0 = z0 - (span - (z1 - z0)) / 2;
    }
    private static String fit(Font font, String text, float room) {
        if (font.width(text) <= room) { return text; }
        return font.plainSubstrByWidth(text, Math.max(8, (int) room - font.width("…"))) + "…";
    }
    /** Whole lines by width, with the font's Chinese line-start rule. */
    private static List<String> wrap(Font font, String text, float room) {
        var out = new ArrayList<String>();
        for (var line : font.split(Component.literal(text.strip()), Math.max(8, (int) room))) {
            var plain = new StringBuilder(); line.accept((index, style, cp) -> { plain.appendCodePoint(cp); return true; }); out.add(plain.toString());
        }
        return out;
    }

    // ---- draw ----
    private static void draw(GuiGraphics g, Font font, double originX, double originY, float scale, double guiScale, long now) {
        var s = new GuiSurface(g, font); boolean still = SaodgTheme.reducedMotion();
        float seconds = (now & 0xFFFFFFFL) / 1000F, h = height;
        s.fill(-.5F, -.5F, WIDTH + .5F, h + .5F, HALO); s.fill(0, 0, WIDTH, h, BODY);
        int edge = alert && !still ? SaoPalette.alpha(0xFFF4A908, .6F + .4F * (float) Math.sin(seconds * 5)) : 0xCCF4A908;
        s.fill(0, 0, 1.4F, h, edge);
        float flash = now - lastFlash < 1600 && lastFlash != 0 && !still ? 1 - (now - lastFlash) / 1600F : 0;
        for (var p : PIECES) {
            float tx = PAD + p.x(), ty = p.y() + .5F;
            if (p.icon() != 0) {
                icon(s, p.icon(), tx, ty + 3.5F, p.icon() == DEATH ? p.ink() : LABEL, seconds, still); tx += 8;
            }
            if (flash > 0 && p.tail() != null) { s.fill(tx - 1, ty - 1, tx + font.width(p.text()) + font.width(p.tail()) + 1, ty + 8, SaoPalette.alpha(0xFFF4A908, flash * .4F)); }
            s.flush();
            g.drawString(font, p.text(), tx, ty, p.ink(), false);
            if (p.tail() != null) { g.drawString(font, p.tail(), tx + p.tailX(), ty, GOLD, false); }
        }
        if (progress >= 0) {
            float shown = MOTION.ease("rooms", progress, still), gw = WIDTH - 2 * PAD;
            s.fill(PAD, PAD + LINE - .5F, PAD + gw, PAD + LINE + 1.5F, 0xFFC4C5C2);
            s.fill(PAD, PAD + LINE - .5F, PAD + gw * shown, PAD + LINE + 1.5F, 0xFFF4A908);
        }
        boolean mapOn = showMap && mapRun != null; float tx = PAD, ty = matesY;
        if (mapOn || !MATES.isEmpty()) { s.fill(PAD, ty - 1.5F, WIDTH - PAD, ty - .9F, SaoPalette.alpha(LABEL, .22F)); }
        if (mapOn) { map(g, s, tx, ty, originX, originY, scale, guiScale, seconds, still); tx += mapTile + 4; }
        float right = WIDTH - PAD, room = right - tx, my = ty;
        for (int i = 0; i < MATES.size(); i++) {
            var m = MATES.get(i); float sw = font.width(m.status()); s.flush();
            g.drawString(font, fit(font, m.name(), Math.max(12, room - sw - 3)), tx, my, WHITE, false);
            g.drawString(font, m.status(), right - sw, my, m.down() ? DOWN : LABEL, false);
            boolean blink = m.down() && !still && seconds % 1F < .35F;
            if (!blink) {
                float shown = MOTION.ease("mate" + i, m.ratio(), still);
                s.fill(tx, my + 9.5F, right, my + 10.5F, 0x70C4C5C2);
                s.fill(tx, my + 9.5F, tx + room * shown, my + 10.5F, m.down() ? SaoPainter.HP_RED : SaoPainter.HP_GREEN);
            }
            my += mateStep;
        }
        s.flush();
    }
    /** Their map, thumbed down to what is known. The room you stand in breathes. */
    private static void map(GuiGraphics g, GuiSurface s, float x, float y, double originX, double originY, float scale, double guiScale, float seconds, boolean still) {
        s.fill(x, y, x + mapTile, y + mapTile, WELL); s.flush();
        int cell = 10; float inner = mapTile - 3, k = inner / (span * cell);
        int sx0 = (int) Math.floor(originX + x * scale), sy0 = (int) Math.floor(originY + y * scale), sx1 = (int) Math.ceil(originX + (x + mapTile) * scale), sy1 = (int) Math.ceil(originY + (y + mapTile) * scale);
        g.enableScissor(sx0, sy0, sx1, sy1);
        g.pose().pushPose(); g.pose().translate(x + 1.5F, y + 1.5F, 0); g.pose().scale(k, k, 1); g.pose().translate(-bx0 * cell, -bz0 * cell, 0);
        DungeonScreen.drawMap(g, mapRun, 0, 0, cell);
        if (!still) {
            int glow = SaoPalette.alpha(0xFFF2E6AF, .35F * (.5F + .5F * (float) Math.sin(seconds * 4)));
            int current = mapRun.getInt("current_room");
            for (var value : mapRun.getList("rooms", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                var room = (CompoundTag) value; if (room.getInt("id") != current) { continue; }
                for (var c : room.getList("cells", net.minecraft.nbt.Tag.TAG_COMPOUND)) { var tag = (CompoundTag) c; g.fill(tag.getInt("x") * cell, tag.getInt("z") * cell, (tag.getInt("x") + 1) * cell, (tag.getInt("z") + 1) * cell, glow); }
            }
        }
        g.pose().popPose(); g.disableScissor();
    }
    private static void icon(GuiSurface s, int kind, float x, float cy, int ink, float seconds, boolean still) {
        float m = x + 2.8F;
        switch (kind) {
            case KEY, BOSS_KEY -> {
                int k = kind == BOSS_KEY ? 0xFFF4A908 : ink;
                SaoPainter.ring(s, m - 1.2F, cy, 1.5F, .8F, k); s.fill(m - .1F, cy - .4F, m + 3.1F, cy + .4F, k); s.fill(m + 1.2F, cy + .2F, m + 2, cy + 1.4F, k); s.fill(m + 2.3F, cy + .2F, m + 3.1F, cy + 1.4F, k);
                if (kind == BOSS_KEY) { s.poly(k, m - 1.2F, cy - 3.4F, m - .1F, cy - 2.5F, m - 1.2F, cy - 1.6F, m - 2.3F, cy - 2.5F); }
            }
            case SECRET -> { s.poly(ink, m, cy - 3.2F, m + .8F, cy, m, cy + 3.2F, m - .8F, cy); s.poly(ink, m - 3, cy, m, cy - .8F, m + 3, cy, m, cy + .8F); }
            case DEATH -> { SaoPainter.disk(s, m, cy - .6F, 2.5F, ink); s.fill(m - 1.5F, cy + 1, m + 1.5F, cy + 2.5F, ink); SaoPainter.disk(s, m - 1, cy - .6F, .7F, 0xFF141A21); SaoPainter.disk(s, m + 1, cy - .6F, .7F, 0xFF141A21); }
            case FOCUS -> { float r = still ? 2.2F : 2 + .6F * (.5F + .5F * (float) Math.sin(seconds * 5)); SaoPainter.diamond(s, m, cy, r, 0xFFF4A908); }
            default -> {}
        }
    }

    // ---- notices ----
    /** Jun's notice card, paged and faded by its host, on the card's navy plate. */
    private static void notice(GuiGraphics g, DungeonNotifications.Frame frame, HudDock.Card place) {
        g.pose().pushPose(); g.pose().translate(place.x(), place.y(), 300); g.pose().scale((float) place.scale(), (float) place.scale(), 1);
        var surface = new GuiSurface(g, cn.saodg.client.ui.type.SaoType.hud()); var palette = SaodgTheme.dark() ? NOTICE_DARK : NOTICE_LIGHT;
        if (frame.rows() != null) {
            float top = cn.saodg.client.ui.DungeonHudPainter.noticeFrame(surface, palette, place.width(), frame.height(), frame.heading(), frame.accent(), frame.opacity(), frame.age(), frame.page(), frame.pages());
            float rise = frame.page() > 0 ? Math.max(0, 1 - frame.pageAge() / 160F) * 3 : 0;
            PuzzleCardPainter.paint(surface, palette, frame.rows(), place.width(), top + cn.saodg.client.ui.DungeonHudPainter.HEADER + 4, frame.opacity() * (1 - rise / 4), rise);
        } else {
            cn.saodg.client.ui.DungeonHudPainter.notice(surface, palette, place.width(), frame.heading(), frame.lines(), frame.accent(), frame.opacity(), frame.age(), frame.page(), frame.pages(), frame.pageAge());
        }
        surface.flush(); g.pose().popPose();
    }
    private static final long OBSERVED_LIFE = 4200;
    private static UiMessages.Message observedMessage(UiModels.Hud model, long now) {
        var messages = model.state().messages();
        for (int i = messages.size() - 1; i >= 0; i--) {
            var message = messages.get(i); if (now - message.receivedAt() > OBSERVED_LIFE) { return null; }
            if (message.key().equals("saodg.secret.room_complete") || message.key().startsWith("saodg.event.")) { return message; }
        }
        return null;
    }
    /** Room events and the all-secrets line reach this client as chat; chat keeps them, and the column shows them for a moment too. */
    private static void observed(UiModels.Hud model, GuiGraphics g, int width, int height0, double guiScale) {
        var prefs = model.state().preferences(); var message = observedMessage(model, model.now()); if (message == null) { return; }
        var lines = lines(message); var place = HudDock.card(width, height0, guiScale, WIDTH, cn.saodg.client.ui.DungeonHudPainter.noticeHeight(lines.size()), prefs.scale(), prefs.x(), prefs.y());
        observedPlate(g, message, lines, model.now(), place.x(), place.y(), place.scale());
    }
    private static void observedAt(UiModels.Hud model, GuiGraphics g, double x, double y, double scale, long now) {
        var message = observedMessage(model, now); if (message == null) { return; }
        observedPlate(g, message, lines(message), now, x, y, scale);
    }
    private static List<String> lines(UiMessages.Message message) { return wrap(cn.saodg.client.ui.type.SaoType.hud(), message.body().getString(), WIDTH - 2 * cn.saodg.client.ui.DungeonHudPainter.NOTICE_PAD); }
    private static void observedPlate(GuiGraphics g, UiMessages.Message message, List<String> lines, long now, double x, double y, double scale) {
        long age = now - message.receivedAt(); float opacity = Math.min(1, Math.min(age / 140F, (OBSERVED_LIFE - age) / 400F)); if (opacity * 255 < 4) { return; }
        boolean secret = message.key().startsWith("saodg.secret.");
        String heading = Component.translatable(secret ? "saodg.notice.title.secret" : "saodg.config.group.events").getString();
        g.pose().pushPose(); g.pose().translate(x, y, 300); g.pose().scale((float) scale, (float) scale, 1);
        var surface = new GuiSurface(g, cn.saodg.client.ui.type.SaoType.hud());
        cn.saodg.client.ui.DungeonHudPainter.notice(surface, SaodgTheme.dark() ? NOTICE_DARK : NOTICE_LIGHT, WIDTH, heading, lines, secret ? 0xBDA0ED : 0xF1D58B, opacity, age, 0, 1, age);
        surface.flush(); g.pose().popPose();
    }
    private DungeonHudCard() {}
}
