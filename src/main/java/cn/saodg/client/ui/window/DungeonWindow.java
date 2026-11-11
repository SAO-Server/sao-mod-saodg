package cn.saodg.client.ui.window;

import cn.saodg.client.ClientState;
import cn.saodg.client.DungeonMenuContext.Tab;
import cn.saodg.client.DungeonScreen;
import cn.saodg.client.PartyMemberView;
import cn.saodg.client.map.RoomMapGeometry;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.view.ClientUi;
import cn.saodg.client.view.ScreenUi;
import cn.saodg.client.view.UiControls.Entry;
import cn.saodg.client.view.UiData;
import cn.saodg.client.view.UiModels;
import cn.saodg.domain.layout.Cell;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The dungeon window: its sections as a left rail, its difficulties as tiles, its guide under topic chips over one card,
 * its map on a well, its room, rewards and report. All numbers and wording come from the model and the language file;
 * every control is the host's own widget, moved under the plate painted for it. The window keeps one height on every
 * page, so 完成 stays where it is.
 */
final class DungeonWindow implements ScreenUi.Painter {
    private int railWidth() { return w < 480 ? 76 : 112; }
    private static final String[] TOPICS = {"overview", "prepare", "route", "portal", "rewards", "rules"};
    private final WindowKit.Motion motion = new WindowKit.Motion();
    private final DungeonScreen host;
    private int topic;
    private float scroll, content;
    private String page = "";
    private final List<float[]> topicHits = new ArrayList<>();
    private final float[] displayHit = new float[4], adminHit = new float[4], cluesHit = new float[4], eventHit = new float[4];
    private float flowX, flowW, flowTop, flowBottom;
    // frame
    private WindowKit kit; private Board board; private UiModels.Dungeon model; private UiData root, run;
    private GuiGraphics g; private int x, y, w, h, cx, cw, top, bottom, mouseX, mouseY;
    private float cy;

    DungeonWindow(Screen host) { this.host = (DungeonScreen) host; }

    private static Component tr(String key, Object... args) { return Component.translatable(key, args); }
    private static String lower(String value) { return value.toLowerCase(Locale.ROOT); }

    @Override public void render(ScreenUi.Frame frame, GuiGraphics graphics, int mx, int my, float partial) {
        model = (UiModels.Dungeon) frame.model(); g = graphics; mouseX = mx; mouseY = my;
        kit = new WindowKit(graphics, motion); board = new Board(frame, mx, my, 1);
        root = model.state().root(); run = model.state().run();
        w = Math.min(WindowKit.LARGE_W, frame.width() - 2 * WindowKit.PAD); h = Math.min(WindowKit.TALL_H, frame.height() - 16);
        x = (frame.width() - w) / 2; y = (frame.height() - h) / 2;
        cx = x + 2 * WindowKit.PAD + railWidth(); cw = w - 3 * WindowKit.PAD - railWidth(); top = y + WindowKit.HEAD + 5; bottom = y + h - WindowKit.TAIL - 4;
        String next = model.tab().name();
        if (!next.equals(page)) { page = next; scroll = 0; }
        kit.window(x, y, w, h, WindowKit.HEAD, WindowKit.TAIL);
        topicHits.clear(); displayHit[2] = adminHit[2] = cluesHit[2] = eventHit[2] = 0;
        head(); rail(); foot();
        kit.s.fill(cx - WindowKit.PAD / 2F, top, cx - WindowKit.PAD / 2F + .7F, bottom, SaoPalette.alpha(kit.p.rule(), .55F));
        switch (model.tab()) {
            case GUIDE -> guide();
            case LOBBY -> lobby();
            case MAP -> map();
            case ROOM -> room();
            case REWARDS -> rewards();
            case RESULTS -> results();
        }
        leftovers(frame);
        board.finish(kit);
    }

    // ---- frame ----
    private void head() {
        kit.title("boss", tr("saodg.ui.title"), x + WindowKit.PAD, y, WindowKit.HEAD);
        float tx = x + WindowKit.PAD + 19 + kit.titleWidth(tr("saodg.ui.title")) + 8;
        kit.chip(model.version(), tx, y + (WindowKit.HEAD - WindowKit.CHIP_H) / 2F, kit.chip, kit.p.muted());
        float right = x + w - WindowKit.PAD, by = y + (WindowKit.HEAD - WindowKit.BUTTON) / 2F;
        right = headAction(tr("saodg.config.open"), "settings", right, by, adminHit);
        right = headAction(tr("saodg.display.open"), "hud", right - 4, by, displayHit);
        var link = board.first("saodg.ui.room_details", "saodg.ui.map_overview", "saodg.ui.result_report", "saodg.ui.result_rewards");
        if (link != null) {
            String icon = switch (link.key()) { case "saodg.ui.room_details" -> "home"; case "saodg.ui.map_overview" -> "map"; case "saodg.ui.result_report" -> "report"; default -> "claim"; };
            float bw = w < 520 ? 27 : kit.plateWidth(link.label(), icon);
            if (w < 520) {
                board.place(link, right - 4 - bw, by, bw, WindowKit.BUTTON);
                boolean over = board.hot(right - 4 - bw, by, bw, WindowKit.BUTTON);
                kit.plate(Component.empty(), icon, right - 4 - bw, by, bw, WindowKit.BUTTON, over, link.active(), false);
                if (over) { board.hint(link.label()); }
            } else { board.plate(kit, link, icon, right - 4 - bw, by, bw, WindowKit.BUTTON, false); }
        }
    }
    private float headAction(Component label, String icon, float right, float by, float[] hit) {
        float bw = w < 520 ? 27 : kit.plateWidth(label, icon), left = right - bw;
        boolean over = board.hot(left, by, bw, WindowKit.BUTTON);
        kit.plate(w < 520 ? Component.empty() : label, icon, left, by, bw, WindowKit.BUTTON, over, true, false);
        if (w < 520 && over) { board.hint(label); }
        hit[0] = left; hit[1] = by; hit[2] = bw; hit[3] = WindowKit.BUTTON;
        return left;
    }
    private static String railIcon(String key) { return key.endsWith(".lobby") ? "team" : key.endsWith(".map") ? "map" : key.endsWith(".rewards") ? "claim" : "guide"; }
    private void rail() {
        float ry = top;
        for (var entry : board.prefix("saodg.ui.section.")) {
            boolean open = !entry.active(), over = board.hot(x + WindowKit.PAD, ry, railWidth(), 24);
            board.place(entry, x + WindowKit.PAD, ry, railWidth(), 24);
            if (over) { board.hint(entry.label()); }
            kit.s.fill(x + WindowKit.PAD, ry, x + WindowKit.PAD + railWidth(), ry + 24, open ? kit.p.amber() : over ? WindowKit.AMBER_DOWN : kit.plate);
            kit.badge(railIcon(entry.key()), x + WindowKit.PAD + 12, ry + 12, 6.2F, open);
            kit.fit(entry.label().getString(), x + WindowKit.PAD + 24, WindowKit.mid(ry, 24), railWidth() - 28, open || over ? WindowKit.AMBER_INK : WindowKit.PLATE_INK);
            ry += 27;
        }
    }
    private void foot() {
        float fy = y + h - WindowKit.TAIL + (WindowKit.TAIL - WindowKit.BUTTON) / 2F;
        var refresh = board.take("saodg.ui.refresh");
        if (refresh != null) { board.plate(kit, refresh, "refresh", x + WindowKit.PAD, fy, kit.plateWidth(refresh.label(), "refresh"), WindowKit.BUTTON, false); }
        var done = board.take("gui.done");
        if (done != null) { float bw = Math.max(90, kit.plateWidth(done.label(), null)); board.plate(kit, done, null, x + (w - bw) / 2F, fy, bw, WindowKit.BUTTON, false); }
    }
    /** Controls no page knows, other mods' included: a row at the foot's right. */
    private void leftovers(ScreenUi.Frame frame) {
        float right = x + w - WindowKit.PAD, fy = y + h - WindowKit.TAIL + (WindowKit.TAIL - WindowKit.BUTTON) / 2F;
        for (var entry : board.rest()) {
            if (!entry.visible()) { continue; }
            float bw = kit.plateWidth(entry.label(), null); board.control(kit, entry, null, right - bw, fy, bw, WindowKit.BUTTON); right -= bw + 4;
        }
    }
    /** The pinned bar under a page's content; returns where the content must end. */
    private float bar(List<Entry> entries) {
        float height = board.measure(kit, entries, DungeonWindow::icon, cw);
        if (height > 0) { board.row(kit, entries, DungeonWindow::icon, cx, bottom - height, cw); return bottom - height - 4; }
        return bottom;
    }
    private static String icon(Entry entry) {
        String key = entry.key();
        return switch (key) {
            case "saodg.ui.ready", "saodg.ui.confirm_leave", "saodg.ui.confirm_loss_ready", "saodg.ui.ready_yes", "saodg.guide.select" -> "confirm";
            case "saodg.ui.unready" -> "remove";
            case "saodg.ui.start", "saodg.ui.start_pending", "saodg.ui.next", "saodg.ui.page_forward" -> "next";
            case "saodg.ui.previous", "saodg.ui.page_back", "saodg.ui.leave" -> "previous";
            case "saodg.party.accept" -> "confirm"; case "saodg.party.decline" -> "remove";
            case "saodg.ui.puzzle_hint", "saodg.ui.event_guide" -> "inspect";
            case "saodg.ui.event_claim" -> "claim";
            case "saodg.ui.puzzle_reset", "saodg.ui.puzzle_reset_confirm", "saodg.ui.motor_start" -> "refresh"; case "saodg.ui.exit_hint" -> "exit";
            case "saodg.ui.confirm_claim", "saodg.ui.result_rewards" -> "claim"; case "saodg.ui.return_items", "saodg.ui.native_xp_status" -> "report";
            case "saodg.guide.create" -> "team"; case "saodg.ui.view_battle_report", "saodg.ui.result_report" -> "report"; case "saodg.ui.return_to_hub" -> "home";
            default -> null;
        };
    }
    private void flowBegin(float x0, float width, float end) {
        flowX = x0; flowW = width; flowTop = top; flowBottom = end;
        kit.flush(); g.enableScissor(Math.round(x0) - 1, top, Math.round(x0 + width) + 4, Math.round(end));
        board.clipTop = top; board.clipBottom = end;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, content - (end - top)))); cy = top - scroll;
    }
    private void flowEnd() {
        kit.flush(); g.disableScissor();
        board.clipTop = -1e6F; board.clipBottom = 1e6F;
        content = cy + scroll - top;
        kit.scrollbar(flowX + flowW + 2, flowTop, flowBottom, scroll, content);
    }
    /** Waiting, timed out or the server's notice: one strip above the bar. */
    private float notice(String notice, float end) {
        if (notice.isEmpty()) { return end; }
        var text = tr(notice); float height = kit.wrap(text, cw - 8).size() * WindowKit.LINE + 3, at = end - height;
        kit.stripe(text, cx, at, cw - 10, kit.p.ink());
        if (model.state().waiting() && !model.state().timedOut()) { SaoPainter.spinner(kit.s, kit.p.amber(), cx + cw - 5, at + height / 2, 3.2F, kit.now); }
        return at - 4;
    }

    // ---- guide ----
    private void guide() {
        var profile = model.state().profile(); cy = top;
        if (profile.flag("known")) {
            String summary = tr("saodg.progression.summary", profile.integer("level"), profile.number("xp")).getString();
            var parts = WindowKit.parts(summary); String left = parts.get(0), right = parts.size() > 1 ? parts.get(1) : "";
            kit.text(left, cx, cy, kit.p.ink()); kit.text(right, cx + cw - kit.width(right), cy, kit.p.ink());
            float gx = cx + kit.width(left) + 8, gw = cw - kit.width(left) - kit.width(right) - 16;
            float fraction = profile.flag("capped") ? 1 : profile.number("span") <= 0 ? 0 : profile.number("within") / (float) profile.number("span");
            if (gw > 8) { kit.gauge("level", gx, cy + 3, gw, 3, fraction, kit.p.amber()); }
            cy += WindowKit.LINE + 2;
            kit.text(profile.flag("capped") ? tr("saodg.progression.capped") : tr("saodg.progression.next", profile.number("remaining")), cx, cy, kit.p.muted());
            cy += WindowKit.LINE + 3;
        } else {
            cy += kit.lines(tr(profile.text("reason").isEmpty() ? "saodg.progression.unavailable" : profile.text("reason")), cx, cy, cw, kit.p.ink()) + 3;
        }
        var tiles = board.prefix("saodg.difficulty.");
        var guide = model.state().guide(); String chosen = model.difficulty().text("id");
        int columns = Math.max(1, Math.min(4, tiles.size()));
        float tw = (cw - 4 * (columns - 1)) / (float) columns;
        for (int i = 0; i < tiles.size(); i++) {
            var tile = tiles.get(i); String id = tile.key().substring("saodg.difficulty.".length());
            float tx = cx + i % columns * (tw + 4), ty = cy + i / columns * 28; boolean selected = id.equals(chosen);
            board.plate(kit, tile, null, tx, ty, tw, 24, selected);
            for (var row : guide.rows("difficulties")) {
                if (id.equals(row.text("id")) && !row.flag("unlocked")) { kit.icon("lock", tx + 9, ty + 12, 5, selected ? WindowKit.AMBER_INK : WindowKit.PLATE_INK); }
            }
            if (selected) { kit.s.fill(tx, ty + 22, tx + tw, ty + 24, SaoPalette.alpha(WindowKit.AMBER_DOWN, kit.pulse(3.2F))); }
        }
        cy += ((tiles.size() + columns - 1) / columns) * 28 + 2;
        var topics = topics(); float cx0 = cx;
        for (int i = 0; i < TOPICS.length; i++) { if (topics.get(i).isEmpty() && topic == i) { topic = 0; } }
        for (int i = 0; i < TOPICS.length; i++) {
            if (topics.get(i).isEmpty()) { continue; }
            var label = tr("saodg.ui.topic." + TOPICS[i]); float bw = kit.width(label) + 16;
            kit.plate(label, null, cx0, cy, bw, 18, i == topic || board.hot(cx0, cy, bw, 18), true, false);
            topicHits.add(new float[] {cx0, cy, bw, 18, i}); cx0 += bw + 3;
        }
        cy += 21;
        var action = board.first("saodg.guide.create", "saodg.guide.select");
        float end = bar(action == null ? List.of() : List.of(action));
        // Their guide: one card, every paragraph; the wheel moves it when it does not fit.
        float cardTop = cy; kit.card(cx, cardTop, cw, end - cardTop);
        kit.flush(); g.enableScissor(cx, Math.round(cardTop) + 1, cx + cw, Math.round(end) - 1);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, content - (end - cardTop - 6))));
        float ty = cardTop + 5 - scroll, inner = cw - 16;
        for (var paragraph : topics.get(topic)) {
            String plain = paragraph.getString(); var parts = WindowKit.parts(plain);
            if (parts.size() >= 2 && parts.stream().allMatch(WindowKit::shortPart)) { kit.chips(parts, cx + 7, ty, inner, kit.p.ink()); ty += kit.chipsHeight(parts, inner) + 4; continue; }
            for (String sentence : WindowKit.sentences(plain)) { ty += kit.fact(Component.literal(sentence), cx + 7, ty, inner, kit.p.ink()) + 1; }
            ty += 3;
        }
        kit.flush(); g.disableScissor();
        content = ty + scroll - cardTop - 5;
        flowX = cx; flowW = cw - 3; flowTop = cardTop + 1; flowBottom = end - 1;
        kit.scrollbar(cx + cw - 3, cardTop + 2, end - 2, scroll, content + 6);
        flowW = cw;
    }
    /** Their complete paragraphs sorted by the key they were written with. Anything else stays under the first chip. */
    private List<List<Component>> topics() {
        var out = new ArrayList<List<Component>>(); for (int i = 0; i < TOPICS.length; i++) { out.add(new ArrayList<>()); }
        var difficulty = model.difficulty();
        for (var paragraph : host.uiGuideText()) {
            String key = paragraph.getContents() instanceof TranslatableContents t ? t.getKey() : "";
            int index = 0;
            if (key.equals(difficulty.text("preparation")) || key.startsWith("saodg.guide.preparation") || key.equals("saodg.guide.vanilla_testing")) { index = 1; }
            else if (key.equals("saodg.guide.starred_rules") || key.equals("saodg.guide.route_rules")) { index = 2; }
            else if (key.equals("saodg.guide.portal_rules")) { index = 3; }
            else if (key.equals(difficulty.text("rewards")) || key.startsWith("saodg.guide.rewards") || key.equals("saodg.guide.reward_flow") || key.equals("saodg.reward.material_profile_missing")) { index = 4; }
            else if (key.equals("saodg.guide.death_inherit") || key.equals("saodg.guide.qualification") || key.equals("saodg.ui.development_gate")) { index = 5; }
            out.get(index).add(paragraph);
        }
        return out;
    }

    // ---- lobby ----
    private void lobby() {
        if (run.flag("read_only") || (root.has("run") && !root.has("lobby"))) { lobbyRun(); return; }
        if (!root.has("lobby")) { lobbyAlone(); return; }
        var lobby = model.state().lobby(); var members = lobby.rows("members"); boolean owner = lobby.flag("owner");
        var bar = new ArrayList<Entry>();
        bar.add(board.first("saodg.ui.unready", "saodg.ui.ready_yes", "saodg.ui.confirm_loss_ready", "saodg.ui.ready"));
        bar.add(board.first("saodg.ui.start_pending", "saodg.ui.start"));
        bar.add(board.first("saodg.ui.confirm_leave", "saodg.ui.leave"));
        float end = bar(bar);
        var feedback = lobbyFeedback(lobby);
        if (feedback != null) {
            float height = kit.wrap(feedback, cw - 8).size() * WindowKit.LINE + 3; end -= height;
            kit.stripe(feedback, cx, end, cw, kit.p.text(feedbackInk(lobby)));
            if (model.state().waiting() && !model.state().timedOut()) { SaoPainter.spinner(kit.s, kit.p.amber(), cx + cw - 5, end + height / 2, 3.2F, kit.now); }
            end -= 4;
        }
        flowBegin(cx, cw, end);
        var tiles = board.prefix("saodg.difficulty.");
        if (!tiles.isEmpty()) {
            float tw = (cw - 4 * (tiles.size() - 1)) / (float) tiles.size();
            for (int i = 0; i < tiles.size(); i++) {
                boolean chosen = tiles.get(i).key().equals("saodg.difficulty." + lobby.text("difficulty"));
                board.plate(kit, tiles.get(i), null, cx + i * (tw + 4), cy, tw, WindowKit.BUTTON, chosen);
            }
            cy += WindowKit.BUTTON + 6;
        } else {
            kit.chip(tr("saodg.ui.selected_difficulty", tr("saodg.difficulty." + lobby.text("difficulty"))).getString(), cx, cy, kit.chip, kit.p.ink()); cy += WindowKit.CHIP_H + 5;
        }
        // Members on the left, candidates on the right: two lists with two wheels, as the host has them.
        float column = owner ? (cw - WindowKit.PAD) / 2F : cw, listTop = cy; int maximum = maximumPlayers();
        kit.section(tr("saodg.ui.lobby_members", members.size(), maximum).getString(), cx, cy, column); cy += 16;
        var removes = board.prefix("saodg.ui.remove_member_short");
        int rows = Math.min(lobbyRows(), Math.max(0, members.size() - model.memberScroll())), remove = 0;
        UUID self = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
        for (int i = 0; i < rows; i++) {
            var member = members.get(model.memberScroll() + i); float rowY = cy + i * 23;
            float right = cx + column;
            if (owner && !member.id("id").equals(self) && remove < removes.size()) {
                var entry = removes.get(remove++); float bw = kit.plateWidth(entry.label(), null) - 8;
                board.plate(kit, entry, null, right - bw, rowY + 2, bw, 16, false); right -= bw + 3;
            }
            memberRow(member, cx, rowY, right - cx);
        }
        cy += Math.max(1, rows) * 23;
        boolean scrolling = members.size() > lobbyRows();
        kit.text(scrolling ? tr("saodg.ui.roster_scroll", model.memberScroll() + 1, Math.min(model.memberScroll() + lobbyRows(), members.size()), members.size())
                : tr("saodg.ui.lobby_expires", ClientState.time(root.number("lobby_remaining"))), cx, cy + 2, kit.p.muted());
        cy += 14;
        if (owner) {
            float ix = cx + column + WindowKit.PAD, iy = listTop;
            kit.section(tr("saodg.ui.invite_candidates").getString(), ix, iy, column); iy += 16;
            var invites = board.prefix("saodg.ui.invite");
            if (invites.isEmpty() && model.state().root().rows("nearby").isEmpty()) { iy += kit.lines(tr("saodg.ui.invite_empty"), ix, iy + 2, column, kit.p.muted()) + 4; }
            for (var invite : invites) { board.plate(kit, invite, "add", ix, iy + 2, column, WindowKit.BUTTON - 3, false); iy += 23; }
            var back = board.take("saodg.ui.page_back"); var forward = board.take("saodg.ui.page_forward");
            if (back != null || forward != null) {
                int pages = Math.max(1, (root.rows("nearby").size() + lobbyRows() - 1) / lobbyRows());
                board.plate(kit, back, null, ix, iy + 2, 22, 18, false);
                String label = tr("saodg.ui.invite_page", model.invitePage() + 1, pages).getString();
                kit.text(label, ix + column / 2 - kit.width(label) / 2F, iy + 7, kit.p.muted());
                board.plate(kit, forward, null, ix + column - 22, iy + 2, 22, 18, false); iy += 23;
            }
            cy = Math.max(cy, iy);
        }
        flowEnd();
    }
    private int maximumPlayers() { int configured = model.state().guide().integer("server_maximum_players"); return configured > 0 ? configured : 4; }
    private int lobbyRows() { return Math.max(1, Math.min(4, (Math.min(340, host.height - 16) - 210) / 23)); }
    private Component lobbyFeedback(UiData lobby) {
        var state = model.state();
        if (lobby.flag("death_risk") && !state.waiting() && root.text("notice").isEmpty()) { return tr("saodg.ui.death_risk_warning"); }
        if (state.waiting()) { return tr(state.timedOut() ? "saodg.ui.action_timeout" : state.pendingKind().equals("START") ? "saodg.ui.start_pending_help" : "saodg.ui.action_pending"); }
        if (!root.text("notice").isEmpty()) { return tr(root.text("notice")); }
        return tr(model.startBlocker().isEmpty() ? "saodg.ui.start_available" : model.startBlocker());
    }
    private int feedbackInk(UiData lobby) {
        var state = model.state();
        if (lobby.flag("death_risk") && !state.waiting() && root.text("notice").isEmpty()) { return 0xFF8274; }
        return !state.waiting() && root.text("notice").isEmpty() && model.startBlocker().isEmpty() ? 0x8BE3AF : 0xFFD18A;
    }
    private void memberRow(UiData member, float mx, float my, float width) {
        kit.s.fill(mx, my + 1, mx + width, my + 21, kit.dark ? 0x30000000 : 0x14000000);
        face(member.id("id"), mx + 4, my + 5);
        boolean online = member.flag("online"), ready = member.flag("ready");
        SaoPainter.disk(kit.s, mx + 19, my + 11, 1.8F, !online ? 0xFF8A8C90 : 0xFF55C26A);
        var name = member.flag("owner") ? tr("saodg.party.leader", member.text("name")) : Component.literal(member.text("name"));
        String status = !online ? "saodg.ui.member.offline" : !member.text("admission").isEmpty() ? member.text("admission") : ready ? "saodg.ui.ready_yes" : "saodg.ui.ready_no";
        String label = tr(status).getString(); float sw = kit.chipWidth(label);
        kit.fit(name.getString(), mx + 24, WindowKit.mid(my + 1, 20), width - sw - 30, kit.p.ink());
        kit.chip(label, mx + width - sw - 3, my + 3, ready && online ? kit.p.amber() : kit.chip, ready && online ? WindowKit.AMBER_INK : kit.p.ink());
    }
    private void face(UUID id, float fx, float fy) {
        var connection = Minecraft.getInstance().getConnection(); var info = connection == null || id == null ? null : connection.getPlayerInfo(id);
        if (info == null) { SaoPainter.disk(kit.s, fx + 5, fy + 6, 5, WindowKit.GLYPH_DISC); kit.icon("team", fx + 5, fy + 6, 3.4F, 0xFFFFFFFF); return; }
        kit.flush(); PlayerFaceRenderer.draw(g, info.getSkinLocation(), Math.round(fx), Math.round(fy), 12);
    }
    private void lobbyAlone() {
        var bar = new ArrayList<Entry>(); bar.add(board.take("saodg.party.accept")); bar.add(board.take("saodg.party.decline"));
        float end = bar(bar);
        end = notice(lobbyNotice(), end);
        flowBegin(cx, cw, end);
        for (String sentence : WindowKit.sentences(tr("saodg.ui.introduction").getString())) { cy += kit.fact(Component.literal(sentence), cx, cy, cw, kit.p.ink()); }
        cy += 5;
        var tiles = board.prefix("saodg.difficulty.");
        float at = 0;
        for (var tile : tiles) {
            float bw = kit.plateWidth(tile.label(), null); if (at > 0 && at + bw > cw) { at = 0; cy += WindowKit.BUTTON + 4; }
            board.plate(kit, tile, null, cx + at, cy, bw, WindowKit.BUTTON, false); at += bw + 4;
        }
        if (!tiles.isEmpty()) { cy += WindowKit.BUTTON + 6; }
        boolean invited = root.has("invitation");
        var help = invited ? tr("saodg.party.invitation", root.child("invitation").text("owner")) : tr("saodg.party.join_help");
        for (String sentence : WindowKit.sentences(help.getString())) { cy += kit.stripe(Component.literal(sentence), cx, cy, cw, kit.p.text(0xEFB978)); }
        cy += 2;
        flowEnd();
    }
    private String lobbyNotice() {
        var state = model.state();
        if (state.waiting()) { return state.timedOut() ? "saodg.ui.action_timeout" : state.pendingKind().equals("START") ? "saodg.ui.start_pending_help" : "saodg.ui.action_pending"; }
        return root.text("notice");
    }
    private void lobbyRun() {
        var bar = new ArrayList<Entry>(); bar.add(board.first("saodg.ui.confirm_leave", "saodg.ui.leave"));
        float end = notice(lobbyNotice(), bar(bar));
        flowBegin(cx, cw, end);
        kit.section(tr("saodg.ui.phase." + lower(run.text("phase"))).getString(), cx, cy, cw); cy += 17;
        progress(cx, cw);
        var warning = tr(run.flag("read_only") ? "saodg.ui.spectating" : "saodg.ui.boss_warning");
        for (String sentence : WindowKit.sentences(warning.getString())) { cy += kit.stripe(Component.literal(sentence), cx, cy, cw, kit.p.text(0xEFB978)); }
        cy += 4;
        if (!run.flag("read_only")) { participation(run.child("participation")); }
        flowEnd();
    }
    /** Their progress line as chips over a live bar. */
    private void progress(float px, float width) {
        var parts = WindowKit.parts(tr("saodg.ui.progress", run.integer("completed"), run.integer("total"), ClientState.time(run.number("elapsed"))).getString());
        cy += kit.chips(parts, px, cy, width, kit.p.ink()) + 3;
        float share = run.integer("total") > 0 ? run.integer("completed") / (float) run.integer("total") : 0;
        kit.gauge("rooms", px, cy, width, 3, share, kit.p.amber()); cy += 8;
    }
    private void participation(UiData evidence) {
        if (evidence.empty()) { return; }
        var parts = WindowKit.parts(tr("saodg.ui.participation", ClientState.time(evidence.number("present")), ClientState.time(evidence.number("required")), evidence.integer("actions")).getString());
        cy += kit.chips(parts, flowX, cy, flowW, kit.p.ink()) + 3;
        Component reason = tr("saodg.ui.qualification." + evidence.text("reason"));
        cy += kit.lines(evidence.flag("final") ? reason : tr("saodg.ui.qualification.progress", reason), flowX, cy, flowW, kit.p.text(evidence.flag("eligible") ? 0x8BE3AF : 0xEFB978)) + 3;
    }

    // ---- map ----
    private void map() {
        if (!root.has("run")) { flowBegin(cx, cw, notice(mapNotice(), bottom)); kit.section(tr("saodg.ui.no_run").getString(), cx, cy, cw); cy += 17; flowEnd(); return; }
        float well = Math.min(190, Math.max(96, bottom - top));
        int cell = Math.max(4, (int) ((well - 4) / 6)); well = cell * 6 + 4;
        var copy = run.copy();
        kit.s.fill(cx, top, cx + well, top + well, 0xF0141A21); kit.flush();
        DungeonScreen.drawMap(g, copy, cx + 2, top + 2, cell);
        currentRoom(cx + 2, top + 2, cell);
        float side = cx + well + WindowKit.PAD, width = cw - well - WindowKit.PAD;
        flowBegin(side, width, bottom);
        var room = model.state().room();
        kit.section(room.empty() ? ClientState.time(run.number("elapsed")) : DungeonScreen.objective(room.copy()).getString(), side, cy, width); cy += 17;
        cy += kit.chips(WindowKit.parts(tr("saodg.ui.route_keys_secrets", run.integer("route_keys"), run.integer("keys"), run.integer("secrets")).getString()), side, cy, width, kit.p.ink()) + 5;
        var team = model.state().team();
        kit.text(tr("saodg.ui.map_members", team.size()), side, cy, kit.p.muted()); cy += WindowKit.LINE + 1;
        for (var member : team) { teamRow(member, side, cy, width); cy += 24; }
        cy += 2;
        String notice = mapNotice(), legend = !notice.isEmpty() ? notice : run.flag("read_only") ? "saodg.ui.spectating" : run.flag("boss_arena") ? "saodg.ui.map_boss_arena" : "saodg.ui.map_visibility";
        for (String sentence : WindowKit.sentences(tr(legend).getString())) { cy += kit.fact(Component.literal(sentence), side, cy, width, notice.isEmpty() ? kit.p.ink() : kit.p.text(0xFFD18A)); }
        flowEnd();
    }
    private String mapNotice() {
        var state = model.state();
        if (state.waiting()) { return state.timedOut() ? "saodg.ui.action_timeout" : "saodg.ui.action_pending"; }
        return root.text("notice");
    }
    /** The room you stand in breathes on their map. */
    private void currentRoom(float mx, float my, int cell) {
        for (var room : run.rows("rooms")) {
            if (room.integer("id") != run.integer("current_room")) { continue; }
            var cells = new HashSet<Cell>();
            for (var c : room.rows("cells")) { int ax = c.integer("x"), az = c.integer("z"); if (ax >= 0 && az >= 0 && ax < 6 && az < 6) { cells.add(new Cell(ax, az)); } }
            if (cells.isEmpty() || cell < 4) { return; }
            var shape = RoomMapGeometry.of(cells, cell); int glow = SaoPalette.alpha(0xFFF2E6AF, (1 - kit.pulse(4)) * .9F);
            for (var rect : shape.fills()) { kit.s.fill(mx + rect.x0(), my + rect.y0(), mx + rect.x1(), my + rect.y1(), SaoPalette.alpha(glow, .35F)); }
            return;
        }
    }
    private void teamRow(UiData member, float mx, float my, float width) {
        var view = PartyMemberView.read(member.copy());
        kit.s.fill(mx, my, mx + width, my + 22, kit.dark ? 0x30000000 : 0x14000000);
        face(member.id("id"), mx + 3, my + 5);
        boolean downed = view.status().equals("downed");
        SaoPainter.disk(kit.s, mx + 18, my + 11, 1.8F, downed ? WindowKit.RED : view.status().equals("online") ? 0xFF55C26A : 0xFF8A8C90);
        var status = Component.translatable("saodg.ui.member." + view.status()); if (view.healthKnown()) { status.append(" " + view.healthText()); }
        kit.fit(tr("saodg.ui.member", member.text("name"), status).getString(), mx + 23, my + 4, width - 26, kit.p.text(view.color()));
        if (!(downed && !kit.still && kit.seconds() % 1F < .3F)) { kit.gauge("mate." + member.text("name"), mx + 23, my + 15, width - 27, 2.5F, view.fraction(), downed ? WindowKit.RED : WindowKit.GREEN); }
    }

    // ---- room ----
    private void room() {
        var bar = new ArrayList<Entry>();
        bar.add(board.first("saodg.ui.event_claim", "saodg.ui.event_guide", "saodg.ui.puzzle_hint"));
        bar.add(board.first("saodg.ui.motor_start", "saodg.ui.puzzle_reset_confirm", "saodg.ui.puzzle_reset"));
        bar.add(board.take("saodg.ui.exit_hint"));
        float end = bar(bar);
        // /saodg secrets and /saodg event: the server answers in chat; what came back shows under the room.
        if (root.has("run")) {
            boolean enabled = model.state().room().flag("can_act") && !run.flag("read_only") && !model.state().waiting();
            // Journal/command shortcuts get their own row above native actions, including on small screens.
            end -= WindowKit.BUTTON + 4;
            float journalWidth = Math.min(cw, kit.plateWidth(tr("saodg.ui.clue_journal"), "clue"));
            float eventWidth = Math.min(cw, kit.plateWidth(tr("saodg.ui.room_event_command"), "exit"));
            boolean pendingEvent = model.state().room().flag("event_pending");
            command(tr("saodg.ui.clue_journal"), "clue", cx + cw, end + 4, journalWidth, enabled, cluesHit);
            if (!pendingEvent) {
                if (journalWidth + eventWidth + 4 > cw) { end -= WindowKit.BUTTON + 4; }
                command(tr("saodg.ui.room_event_command"), "exit", journalWidth + eventWidth + 4 > cw ? cx + cw : cx + cw - journalWidth - 4,
                        end + 4, eventWidth, enabled, eventHit);
            }
        }
        end = notice(mapNotice(), end);
        flowBegin(cx, cw, end);
        kit.flush();
        Component overflow = host.uiRenderRoom(g, cx, (int) cy, cw, mouseX, mouseY);
        if (overflow != null) { board.hint(overflow); }
        cy += host.uiRoomHeight();
        var observed = new ArrayList<Component>();
        for (var message : model.state().messages()) {
            if (message.key().equals("saodg.room.guide.header")) { observed.clear(); }
            if (message.key().startsWith("saodg.room.guide.") || message.key().startsWith("saodg.secret.") && !message.key().equals("saodg.secret.found")) { observed.add(message.body()); }
        }
        if (!observed.isEmpty()) {
            kit.section(tr("saodg.ui.room_journal").getString(), cx, cy, cw); cy += 16;
            for (int i = Math.max(0, observed.size() - 16); i < observed.size(); i++) { cy += kit.fact(observed.get(i), cx, cy, cw, kit.p.ink()) + 1; }
        }
        flowEnd();
    }
    private float command(Component label, String icon, float right, float by, float bw, boolean enabled, float[] hit) {
        float left = right - bw;
        kit.plate(label, icon, left, by, bw, WindowKit.BUTTON, enabled && board.hot(left, by, bw, WindowKit.BUTTON), enabled, false);
        hit[0] = left; hit[1] = by; hit[2] = enabled ? bw : 0; hit[3] = WindowKit.BUTTON;
        return left;
    }

    // ---- rewards ----
    private void rewards() {
        var selected = model.selectedOffer();
        float column = Math.min(112, Math.max(72, (cw - WindowKit.PAD) / 3F)), detail = cx + column + WindowKit.PAD, dw = cw - column - WindowKit.PAD;
        var offers = board.prefix("saodg.reward.kind.");
        var listBack = board.take("saodg.ui.previous"); var listNext = board.take("saodg.ui.next");
        var choiceBack = board.take("saodg.ui.previous"); var choiceNext = board.take("saodg.ui.next");
        var bar = new ArrayList<Entry>();
        bar.add(board.take("saodg.ui.return_items")); bar.add(board.take("saodg.ui.native_xp_status"));
        bar.add(board.first("saodg.ui.confirm_leave", "saodg.ui.leave")); bar.add(board.take("saodg.ui.view_battle_report")); bar.add(board.take("saodg.ui.confirm_claim"));
        float end = notice(mapNotice(), bar(bar));
        // The offer list and its own pager.
        float ly = top;
        for (var entry : offers) { board.plate(kit, entry, "claim", cx, ly, column, WindowKit.BUTTON, !entry.active()); ly += WindowKit.BUTTON + 3; }
        float half = (column - 3) / 2F;
        if (listBack != null) { board.plate(kit, listBack, null, cx, ly, half, 18, false); }
        if (listNext != null) { board.plate(kit, listNext, null, cx + half + 3, ly, half, 18, false); }
        if (selected.empty()) {
            flowBegin(detail, dw, end);
            String line = run.text("phase").equals("SETTLING") ? "saodg.ui.reward_empty_run" : "saodg.reward.none";
            for (String sentence : WindowKit.sentences(tr(line).getString())) { cy += kit.fact(Component.literal(sentence), detail, cy, dw, kit.p.ink()); }
            cy += 4;
            if (root.integer("pending_native_xp") > 0) {
                cy += kit.lines(tr("saodg.native_xp.pending_count", root.integer("pending_native_xp")), detail, cy, dw, kit.p.text(0x8DD9F2)) + 3;
                String status = root.text("native_xp_status");
                if (!status.isEmpty()) { cy += kit.lines(tr(status), detail, cy, dw, kit.p.text(0xFFD18A)) + 3; }
            }
            if (choiceBack != null) { board.plate(kit, choiceBack, null, detail, cy, 62, 18, false); }
            if (choiceNext != null) { board.plate(kit, choiceNext, null, detail + 66, cy, 62, 18, false); }
            flowEnd(); return;
        }
        flowBegin(detail, dw, end);
        kit.section(tr("saodg.reward.state." + lower(selected.text("state"))).getString(), detail, cy, dw); cy += 17;
        var cards = board.all(entry -> entry.type().endsWith("SaoTierCard"));
        if (selected.rows("choices").isEmpty()) { kit.text(tr("saodg.reward.choice." + model.choice()), detail, cy, kit.p.text(0xF4D483)); cy += WindowKit.LINE + 2; }
        // Each tier as a card between the choice pager's two plates.
        float pagerW = 52, stripW = dw - 2 * pagerW - 8, tileH = 40;
        if (choiceBack != null) { board.plate(kit, choiceBack, "previous", detail, cy + (tileH - 18) / 2, pagerW, 18, false); }
        if (choiceNext != null) { board.plate(kit, choiceNext, "next", detail + dw - pagerW, cy + (tileH - 18) / 2, pagerW, 18, false); }
        if (!cards.isEmpty() || choiceBack != null) {
            float tw = cards.isEmpty() ? 0 : Math.min(72, (stripW - 4 * (cards.size() - 1)) / cards.size()), total = cards.size() * tw + Math.max(0, cards.size() - 1) * 4, tx = detail + pagerW + 4 + (stripW - total) / 2;
            for (var entry : cards) {
                String id = entry.key().substring("saodg.reward.choice.".length()); boolean chosen = id.equals(model.choice());
                board.place(entry, tx, cy, tw, tileH);
                tierTile(entry.label().getString(), id, tx, cy, tw, tileH, chosen, entry.active());
                tx += tw + 4;
            }
            cy += tileH + 5;
        }
        var payload = model.payload();
        if (!payload.empty()) {
            cy += kit.chips(WindowKit.parts(tr("saodg.ui.reward_cost", payload.number("xp"), payload.number("kol")).getString()), detail, cy, dw, kit.p.ink()) + 4;
            for (var item : payload.rows("items")) { itemRow(item, detail, dw); cy += 20; }
            if (payload.flag("requires_command_preview")) { cy += kit.stripe(tr("saodg.ui.use_command_preview"), detail, cy, dw, kit.p.text(0xFFD18A)); }
        }
        flowEnd();
    }
    private void tierTile(String label, String id, float tx, float ty, float tw, float th, boolean chosen, boolean enabled) {
        boolean over = board.hot(tx, ty, tw, th);
        kit.s.fill(tx, ty, tx + tw, ty + th, chosen || over && enabled ? kit.p.amber() : enabled ? kit.plate : SaoPalette.alpha(kit.plate, .7F));
        var icon = new ItemStack(cn.saodg.platform.forge.SaodgRegistries.rewardChestIcon(id));
        float bob = chosen && !kit.still ? (float) Math.sin(kit.seconds() * 2.4F) * 1.2F : 0;
        kit.flush(); g.renderItem(icon, Math.round(tx + tw / 2 - 8), Math.round(ty + 3 + bob));
        kit.fit(label, tx + Math.max(2, (tw - kit.width(label)) / 2), ty + th - 12, tw - 4, chosen || over && enabled ? WindowKit.AMBER_INK : WindowKit.PLATE_INK);
    }
    private void itemRow(UiData item, float ix, float width) {
        var key = ResourceLocation.tryParse(item.text("item"));
        var name = key != null && ForgeRegistries.ITEMS.containsKey(key) ? ForgeRegistries.ITEMS.getValue(key).getDescription() : Component.literal(item.text("item"));
        boolean over = board.hot(ix, cy, width, 18);
        kit.s.fill(ix, cy, ix + width, cy + 18, over ? SaoPalette.alpha(kit.p.amber(), .25F) : kit.dark ? 0x30000000 : 0x14000000);
        kit.flush(); kit.s.item(item.text("item"), Math.round(ix + 1), Math.round(cy + 1));
        var label = name.copy().append(" ×" + item.integer("count") + (item.flag("bound") ? " · " + tr("saodg.ui.bound_reward").getString() : ""));
        kit.fit(label.getString(), ix + 21, WindowKit.mid(cy, 18), width - 24, kit.p.ink());
        if (over) { board.hint(name.copy().append(" ×" + item.integer("count"))); }
    }

    // ---- results ----
    private void results() {
        var result = model.selectedResult();
        var bar = new ArrayList<Entry>();
        bar.add(board.first("saodg.ui.previous", "saodg.ui.page_back")); bar.add(board.first("saodg.ui.next", "saodg.ui.page_forward"));
        bar.add(board.take("saodg.ui.result_rewards")); bar.add(board.first("saodg.ui.confirm_leave", "saodg.ui.return_to_hub"));
        float end = notice(mapNotice(), bar(bar));
        flowBegin(cx, cw, end);
        if (result.empty()) { kit.section(tr("saodg.ui.no_results").getString(), cx, cy, cw); cy += 17; flowEnd(); return; }
        kit.chip(tr("saodg.ui.result_page", model.page() + 1, root.rows("results").size()).getString(), cx, cy, kit.chip, kit.p.muted()); cy += WindowKit.CHIP_H + 5;
        boolean completed = result.text("outcome").isEmpty() || result.text("outcome").equals("COMPLETED");
        if (completed) {
            String headline = tr("saodg.ui.result_title", result.integer("score"), result.text("grade")).getString();
            float cardH = 26; kit.card(cx, cy, cw, cardH);
            kit.s.fill(cx, cy, cx + 2.4F, cy + cardH, kit.p.amber());
            g.pose().pushPose(); g.pose().translate(cx + 9, cy + 6, 0); g.pose().scale(1.5F, 1.5F, 1); kit.text(headline, 0, 0, kit.p.ink()); g.pose().popPose();
            var certified = tr(result.flag("clear_certified") ? "saodg.progression.certified" : "saodg.progression.not_certified").getString();
            kit.fit(certified, cx + 16 + 1.5F * kit.width(headline), WindowKit.mid(cy, cardH), cw - 22 - 1.5F * kit.width(headline), kit.p.muted());
            cy += cardH + 5;
            var scores = new ArrayList<String>();
            for (String key : new String[] {"combat_score", "exploration_score", "time_score", "teamwork_score"}) { scores.add(tr("saodg.ui.score." + key, result.integer(key)).getString()); }
            cy += kit.chips(scores, cx, cy, cw, kit.p.ink()) + 5;
        } else {
            kit.section(tr("saodg.review.outcome." + lower(result.text("outcome"))).getString(), cx, cy, cw); cy += 17;
            cy += kit.stripe(tr(result.text("reason_key")), cx, cy, cw, kit.p.text(0xEFB978)) + 4;
            var progress = result.child("progress");
            if (progress.flag("known")) {
                String[] done = {"combat", "puzzles", "secrets", "discovered"}, totals = {"combat_total", "puzzle_total", "secret_total", "rooms"};
                for (int i = 0; i < done.length; i++) {
                    int value = progress.integer(done[i]), total = progress.integer(totals[i]);
                    kit.text(tr("saodg.review.progress." + done[i], value, total), cx, cy, kit.p.ink());
                    kit.gauge("review." + done[i], cx, cy + 10, cw, 2.5F, total > 0 ? value / (float) total : 0, kit.p.amber()); cy += 17;
                }
            } else { cy += kit.lines(tr("saodg.review.progress_unknown"), cx, cy, cw, kit.p.muted()) + 3; }
        }
        var facts = new ArrayList<String>();
        if (!result.text("difficulty").isEmpty()) { facts.add(tr("saodg.ui.result_difficulty", tr("saodg.difficulty." + result.text("difficulty"))).getString()); }
        facts.addAll(WindowKit.parts(tr("saodg.ui.result_time", ClientState.time(result.number("elapsed")), result.integer("deaths")).getString()));
        cy += kit.chips(facts, cx, cy, cw, kit.p.ink()) + 5;
        var evidence = result.child("participation");
        participation(evidence);
        String note = !completed ? result.text("outcome").equals("FAILED") ? "saodg.review.no_rewards" : "saodg.review.no_failure"
                : !result.text("reward_status").equals("OFFERS_PREPARED") ? "saodg.ui.result_no_rewards"
                : evidence.text("reason").equals("legacy") || evidence.flag("eligible") ? "saodg.ui.result_pending" : "saodg.ui.result_ineligible";
        cy += kit.stripe(tr(note), cx, cy, cw, kit.p.text(0xEFB978)) + 3;
        flowEnd();
    }

    // ---- input ----
    @Override public boolean input(ScreenUi.Frame frame, ScreenUi.Input input) {
        if (input.event() == ScreenUi.Event.CLICK && input.button() == 0) {
            for (var hit : topicHits) {
                if (WindowKit.inside(input.x(), input.y(), hit[0], hit[1], hit[2], hit[3])) { topic = (int) hit[4]; scroll = 0; click(); return true; }
            }
            if (hit(displayHit, input)) { click(); host.uiOpenDisplay(); return true; }
            if (hit(adminHit, input)) { click(); host.uiOpenAdmin(); return true; }
            if (hit(cluesHit, input)) { click(); ClientUi.command(ClientUi.Command.SECRETS); return true; }
            if (hit(eventHit, input)) { click(); ClientUi.command(ClientUi.Command.EVENT); return true; }
        }
        if (input.event() == ScreenUi.Event.SCROLL && input.dy() != 0) {
            // The two lobby lists are the host's own: its wheel pages the widgets themselves.
            if (page.equals("LOBBY") && root != null && root.has("lobby")) { return wheelLobby(input); }
            if (WindowKit.inside(input.x(), input.y(), flowX, flowTop, flowW + 4, flowBottom - flowTop)) {
                scroll = Math.max(0, scroll - (float) input.dy() * 14); return true;
            }
        }
        return false;
    }
    private boolean wheelLobby(ScreenUi.Input input) {
        if (forwarding) { return false; }
        boolean left = input.x() < cx + cw / 2F; forwarding = true;
        try { host.mouseScrolled(host.width / 2F + (left ? -20 : 20), host.height / 2F, input.dy()); } finally { forwarding = false; }
        return true;
    }
    private boolean forwarding;
    private static boolean hit(float[] hit, ScreenUi.Input input) { return hit[2] > 0 && WindowKit.inside(input.x(), input.y(), hit[0], hit[1], hit[2], hit[3]); }
    private static void click() { Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1)); }
}
