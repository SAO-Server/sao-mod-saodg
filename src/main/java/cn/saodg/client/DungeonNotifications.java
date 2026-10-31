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
    public static void context(java.util.UUID context) { QUEUE.context(context); }
    public static void receiveScoped(cn.saodg.platform.forge.network.DungeonNotice notice) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null) { return; }
        context(notice.run());
        // Keep Forge chat hooks, system chat logging and narration; ClientEvents applies the card policy once.
        minecraft.getChatListener().handleSystemMessage(notice.message(), false);
    }
    private static final class Card {
        final NotificationPolicy policy;
        final Component body;
        int width = -1;
        Font font;
        String heading = "";
        List<FormattedCharSequence> lines = List.of();
        Card(NotificationPolicy policy, Component body) { this.policy = policy; this.body = body; }
    }

    public static boolean receive(Component message, boolean overlay) {
        var minecraft = Minecraft.getInstance();
        if (overlay || minecraft.player == null || !ClientOptions.HUD.get() || minecraft.options.hideGui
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

    /** One frame of the active card: its text page, fade and paging state. */
    record Frame(String heading, List<String> lines, int accent, float opacity, long age, int page, int pages, long pageAge) {
        int height() { return cn.saodg.client.ui.DungeonHudPainter.noticeHeight(lines.size()); }
    }

    /** The card to draw this frame at {@code cardWidth} units wide (the HUD's width under a drawn HUD), or null. */
    static Frame frame(int width, int height, int cardWidth) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !ClientOptions.HUD.get()) { clear(); return null; }
        if (minecraft.options.hideGui || width < 120 || height < 90) { return null; }
        var active = QUEUE.active(Util.getMillis()); if (active == null) { return null; }
        var card = active.notice().value(); int textWidth = cardWidth - 2 * cn.saodg.client.ui.DungeonHudPainter.NOTICE_PAD;
        if (card.width != textWidth || card.font != minecraft.font) {
            card.width = textWidth; card.font = minecraft.font;
            card.heading = Component.translatable("saodg.notice.title." + card.policy.title()).getString();
            card.lines = List.copyOf(card.font.split(card.body, textWidth));
        }
        float opacity = Math.min(1, Math.min(active.age() / 140f, (active.notice().duration() - active.age()) / 400f));
        if (opacity * 255 < 4) { return null; }
        // A long notice keeps every line: the card shows PAGE_LINES at a time and turns the page over the notice's life.
        int visibleLines = Math.max(1, Math.min(PAGE_LINES, card.lines.size()));
        int pages = Math.max(1, (card.lines.size() + visibleLines - 1) / visibleLines);
        long span = Math.max(1, active.notice().duration() - 400);
        int page = (int) Math.min(pages - 1, active.age() * pages / span), firstLine = page * visibleLines;
        long pageAge = active.age() - page * span / pages;
        var lines = new java.util.ArrayList<String>();
        for (int i = firstLine; i < firstLine + visibleLines; i++) {
            // The last page keeps the card's height; its spare rows stay empty.
            if (i >= card.lines.size()) { lines.add(""); continue; }
            var text = new StringBuilder(); card.lines.get(i).accept((index, style, codePoint) -> { text.appendCodePoint(codePoint); return true; }); lines.add(text.toString());
        }
        return new Frame(card.heading, List.copyOf(lines), card.policy.color(), opacity, active.age(), page, pages, pageAge);
    }

    /** Draws the card at its place in the HUD column, above the HUD (Z 300). */
    static void paint(GuiGraphics graphics, Frame frame, HudDock.Card place) {
        graphics.pose().pushPose(); graphics.pose().translate(place.x(), place.y(), 300); graphics.pose().scale((float) place.scale(), (float) place.scale(), 1);
        var surface = new cn.saodg.client.ui.GuiSurface(graphics);
        cn.saodg.client.ui.DungeonHudPainter.notice(surface, cn.saodg.client.ui.SaodgTheme.palette(), place.width(), frame.heading(), frame.lines(), frame.accent(),
                frame.opacity(), frame.age(), frame.page(), frame.pages(), frame.pageAge());
        surface.flush(); graphics.pose().popPose();
    }

    private static Object argument(TranslatableContents contents, int index) { return contents.getArgs().length > index ? contents.getArgs()[index] : ""; }
    private DungeonNotifications() {}
}
