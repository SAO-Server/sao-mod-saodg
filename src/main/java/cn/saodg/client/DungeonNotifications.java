package cn.saodg.client;

import cn.saodg.client.notice.NotificationPolicy;
import cn.saodg.client.notice.TransientNoticeQueue;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Instance-scoped lightweight cards: no particles, world meshes or polling. */
public final class DungeonNotifications {
    private static final TransientNoticeQueue<Card> QUEUE = new TransientNoticeQueue<>();
    /** Lines the docked card shows at once (its size before notices were paged). */
    static final int PAGE_LINES = 3;
    private static boolean forwardingScopedChat;
    static boolean forwardingScopedChat() { return forwardingScopedChat; }
    public static void context(java.util.UUID context) { QUEUE.context(context); }
    public static void receiveScoped(cn.saodg.platform.forge.network.DungeonNotice notice) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null) { return; }
        context(notice.run());
        cn.saodg.client.view.UiMessages.receiveScoped(notice.run(), notice.message(), Util.getMillis());
        // A dedicated packet must not rely on chat events: pack chat handlers may cancel them first.
        // Apply presentation once, then forward retained chat through the normal logging/narration path.
        boolean previous = forwardingScopedChat;
        try {
            forwardingScopedChat = true;
            if (receive(notice.message(), false)) { return; }
            var line = puzzle(notice.message(), false);
            minecraft.getChatListener().handleSystemMessage(line == null ? notice.message() : line, false);
        } finally { forwardingScopedChat = previous; }
    }
    private static final class Card {
        final NotificationPolicy policy;
        final Component body;
        int width = -1;
        Font font;
        String heading = "";
        List<FormattedCharSequence> lines = List.of();
        /** A puzzle instruction: its sentences as chips and strips (null for a plain card). */
        List<cn.saodg.client.notice.PuzzleNoticeText.Block> blocks;
        cn.saodg.client.ui.PuzzleCardPainter.Layout layout;
        int accent;
        Card(NotificationPolicy policy, Component body) { this.policy = policy; this.body = body; }
    }
    private static final NotificationPolicy PUZZLE = new NotificationPolicy("puzzle", "system", 0x8DD9F2, 1, true, false);

    /**
     * SAODG's multi-line puzzle and room instructions: the card in the HUD column shows every word; chat keeps one
     * line (the heading and the first sentence). Returns that line, or null when the message is not one of ours (it
     * then stays in chat as sent). Only system messages whose translation key, argument count and plain shape match
     * are taken; player chat and anything else are never touched.
     */
    public static Component puzzle(Component message, boolean overlay) {
        var minecraft = Minecraft.getInstance();
        if (overlay || minecraft.player == null || !ClientOptions.HUD.get() || minecraft.options.hideGui
                || !(message.getContents() instanceof TranslatableContents translated)) { return null; }
        String key = translated.getKey();
        if (!cn.saodg.client.notice.PuzzleNoticeText.covered(key, translated.getArgs().length)
                || message.getStyle().getClickEvent() != null || !message.getSiblings().isEmpty()) { return null; }
        String heading = Component.translatable(cn.saodg.client.notice.PuzzleNoticeText.heading(key)).getString(), text = message.getString();
        var blocks = cn.saodg.client.notice.PuzzleNoticeText.parse(text, heading);
        if (blocks.isEmpty()) { return null; }
        var card = new Card(PUZZLE, message.copy());
        card.heading = heading; card.blocks = blocks;
        boolean warn = blocks.stream().anyMatch(b -> b.tone() == cn.saodg.client.notice.PuzzleNoticeText.Tone.WARN);
        card.accent = warn ? 0xF08C8C : 0x8DD9F2;
        QUEUE.offer(new TransientNoticeQueue.Notice<>("puzzle", cn.saodg.client.notice.PuzzleNoticeText.priority(key),
                cn.saodg.client.notice.PuzzleNoticeText.duration(text), card), Util.getMillis());
        // One chat line: cut to the chat's width so it never wraps.
        String line = cn.saodg.client.notice.PuzzleNoticeText.shortForm(heading, blocks);
        int room = Math.max(40, net.minecraft.client.gui.components.ChatComponent.getWidth(minecraft.options.chatWidth().get()) - 4);
        if (minecraft.font.width(line) > room) { line = minecraft.font.plainSubstrByWidth(line, room - minecraft.font.width("…")) + "…"; }
        return Component.literal(line).withStyle(net.minecraft.ChatFormatting.GRAY);
    }

    public static boolean receive(Component message, boolean overlay) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !ClientOptions.HUD.get() || minecraft.options.hideGui
                || !(message.getContents() instanceof TranslatableContents translated)) { return false; }
        String key = translated.getKey(); var policy = NotificationPolicy.forKey(key);
        if (policy == null || message.getStyle().getClickEvent() != null || !message.getSiblings().isEmpty()) { return false; }
        if (policy.silent()) { return true; }
        if (key.equals("saodg.run.generating") || key.equals("saodg.run.entered") || key.equals("saodg.run.returned") || key.equals("saodg.lobby.created")) { clear(); }
        Component body = switch (key) {
            case "saodg.run.generating" -> Component.translatable("saodg.notice.preparing");
            case "saodg.run.entered" -> Component.translatable("saodg.notice.entered");
            case "saodg.room.discovered" -> Component.translatable("saodg.notice.room", argument(translated, 1));
            case "saodg.route.key_earned" -> Component.translatable("saodg.notice.key", argument(translated, 0));
            case "saodg.boss.ready" -> Component.translatable("saodg.notice.portal");
            case "saodg.settlement.begin" -> Component.translatable("saodg.notice.rewards", argument(translated, 0));
            default -> message.copy();
        };
        QUEUE.offer(new TransientNoticeQueue.Notice<>(policy.group(), policy.priority(), policy.priority() >= 2 ? 5200 : 3400,
                new Card(policy, body)), Util.getMillis());
        return !policy.keepChat();
    }

    public static void clear() { QUEUE.clear(); }

    /** Full received text and original lifetime; a frontend chooses wrapping without observing the paint queue's internals. */
    public static cn.saodg.client.view.UiMessages.Notice uiNotice(long now) {
        var active = QUEUE.active(now);
        if (active == null) { return null; }
        var card = active.notice().value();
        return new cn.saodg.client.view.UiMessages.Notice("saodg.notice.title." + card.policy.title(), card.body,
                card.policy.group(), active.notice().priority(), active.age(), active.notice().duration());
    }

    /** Persistent server-owned console step while no transient notice is occupying the card. */
    static Frame consoleFrame(net.minecraft.nbt.CompoundTag room, int cardWidth, long now) {
        if (!room.getString("puzzle").equals("circuit") || room.getString("console_step").isEmpty()) { return null; }
        String heading = Component.translatable("saodg.puzzle.type.circuit").getString();
        String text = Component.translatable(room.getString("console_step")).getString();
        if (room.getLong("window") > 0) { text += "。" + Component.translatable("saodg.ui.contactor_wait", String.format(java.util.Locale.ROOT, "%.1f", room.getLong("window") / 20.0)).getString(); }
        var layout = cn.saodg.client.ui.PuzzleCardPainter.layout(cn.saodg.client.notice.PuzzleNoticeText.parse(text, heading), cardWidth, cn.saodg.client.ui.type.SaoType.hud()::width);
        int pages = Math.max(1, layout.pages()), page = (int) ((now / 4000) % pages);
        return new Frame(heading, List.of(), 0xEED490, 1, 1000, page, pages, now % 4000, layout.page(page), layout.pageHeight());
    }

    /** One frame of the active card: its text page, fade and paging state. */
    record Frame(String heading, List<String> lines, int accent, float opacity, long age, int page, int pages, long pageAge,
                 List<cn.saodg.client.ui.PuzzleCardPainter.Row> rows, int body) {
        int height() { return rows != null ? cn.saodg.client.ui.DungeonHudPainter.noticeHeightFor(body) : cn.saodg.client.ui.DungeonHudPainter.noticeHeight(lines.size()); }
    }

    /** The card to draw this frame at {@code cardWidth} units wide (the HUD's width under a drawn HUD), or null. */
    static Frame frame(int width, int height, int cardWidth) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !ClientOptions.HUD.get()) { clear(); return null; }
        if (minecraft.options.hideGui || width < 120 || height < 90) { return null; }
        var active = QUEUE.active(Util.getMillis()); if (active == null) { return null; }
        var card = active.notice().value(); int textWidth = cardWidth - 2 * cn.saodg.client.ui.DungeonHudPainter.NOTICE_PAD;
        Font hudFont = cn.saodg.client.ui.type.SaoType.hud();
        if (card.width != textWidth || card.font != hudFont) {
            card.width = textWidth; card.font = hudFont;
            card.heading = Component.translatable("saodg.notice.title." + card.policy.title()).getString();
            card.lines = List.copyOf(card.font.split(card.body, textWidth));
        }
        float opacity = Math.min(1, Math.min(active.age() / 140f, (active.notice().duration() - active.age()) / 400f));
        if (opacity * 255 < 4) { return null; }
        long span = Math.max(1, active.notice().duration() - 400);
        if (card.blocks != null) {
            if (card.layout == null || card.width != cardWidth || card.font != hudFont) {
                card.width = cardWidth; card.font = hudFont;
                card.layout = cn.saodg.client.ui.PuzzleCardPainter.layout(card.blocks, cardWidth, hudFont::width);
            }
            int pages = card.layout.pages(), page = (int) Math.min(pages - 1, active.age() * pages / span);
            return new Frame(card.heading, List.of(), card.accent, opacity, active.age(), page, pages, active.age() - page * span / pages,
                    card.layout.page(page), card.layout.pageHeight());
        }
        // A long notice keeps every line: the card shows PAGE_LINES at a time and turns the page over the notice's life.
        int visibleLines = Math.max(1, Math.min(PAGE_LINES, card.lines.size()));
        int pages = Math.max(1, (card.lines.size() + visibleLines - 1) / visibleLines);
        int page = (int) Math.min(pages - 1, active.age() * pages / span), firstLine = page * visibleLines;
        long pageAge = active.age() - page * span / pages;
        var lines = new java.util.ArrayList<String>();
        for (int i = firstLine; i < firstLine + visibleLines; i++) {
            // The last page keeps the card's height; its spare rows stay empty.
            if (i >= card.lines.size()) { lines.add(""); continue; }
            var text = new StringBuilder(); card.lines.get(i).accept((index, style, codePoint) -> { text.appendCodePoint(codePoint); return true; }); lines.add(text.toString());
        }
        return new Frame(card.heading, List.copyOf(lines), card.policy.color(), opacity, active.age(), page, pages, pageAge, null, 0);
    }

    /** Draws the card at its place in the HUD column, above the HUD (Z 300). */
    static void paint(GuiGraphics graphics, Frame frame, HudDock.Card place) {
        graphics.pose().pushPose(); graphics.pose().translate(place.x(), place.y(), 300); graphics.pose().scale((float) place.scale(), (float) place.scale(), 1);
        var surface = new cn.saodg.client.ui.GuiSurface(graphics, cn.saodg.client.ui.type.SaoType.hud());
        var palette = cn.saodg.client.ui.SaodgTheme.palette();
        if (frame.rows() != null) {
            float top = cn.saodg.client.ui.DungeonHudPainter.noticeFrame(surface, palette, place.width(), frame.height(), frame.heading(), frame.accent(),
                    frame.opacity(), frame.age(), frame.page(), frame.pages());
            float rise = frame.page() > 0 ? Math.max(0, 1 - frame.pageAge() / 160F) * 3 : 0;
            cn.saodg.client.ui.PuzzleCardPainter.paint(surface, palette, frame.rows(), place.width(), top + cn.saodg.client.ui.DungeonHudPainter.HEADER + 4,
                    frame.opacity() * (1 - rise / 4), rise);
        } else {
            cn.saodg.client.ui.DungeonHudPainter.notice(surface, palette, place.width(), frame.heading(), frame.lines(), frame.accent(),
                    frame.opacity(), frame.age(), frame.page(), frame.pages(), frame.pageAge());
        }
        surface.flush(); graphics.pose().popPose();
    }

    private static Object argument(TranslatableContents contents, int index) { return contents.getArgs().length > index ? contents.getArgs()[index] : ""; }
    private DungeonNotifications() {}
}
