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

    public static void render(GuiGraphics graphics, int width, int height) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !ClientOptions.HUD.get()) { clear(); return; }
        if (minecraft.options.hideGui || width < 120 || height < 90) { return; }
        var active = QUEUE.active(Util.getMillis()); if (active == null) { return; }
        var card = active.notice().value(); int panelWidth = Math.min(300, width - 24), textWidth = panelWidth - 24;
        if (card.width != textWidth || card.font != minecraft.font) {
            card.width = textWidth; card.font = minecraft.font;
            card.heading = card.font.plainSubstrByWidth(Component.translatable("saodg.notice.title." + card.policy.title()).getString(), textWidth);
            var lines = card.font.split(card.body, textWidth); card.lines = List.copyOf(lines.subList(0, Math.min(3, lines.size())));
        }
        int panelHeight = 29 + card.lines.size() * 10, left = (width - panelWidth) / 2, top = Math.min(40, height / 5);
        float opacity = Math.min(1, Math.min(active.age() / 140f, (active.notice().duration() - active.age()) / 400f));
        int alpha = Math.max(0, Math.min(255, (int) (255 * opacity)));
        if (alpha < 4) { return; }
        int accent = alpha << 24 | card.policy.color();
        graphics.fill(left, top, left + panelWidth, top + panelHeight, (int) (210 * opacity) << 24 | 0x0B1723);
        graphics.fill(left, top, left + 2, top + panelHeight, accent);
        graphics.renderOutline(left, top, panelWidth, panelHeight, (int) (130 * opacity) << 24 | card.policy.color());
        graphics.drawString(card.font, card.heading, left + 12, top + 8, accent, false);
        for (int i = 0; i < card.lines.size(); i++) {
            graphics.drawString(card.font, card.lines.get(i), left + 12, top + 23 + i * 10, alpha << 24 | 0xE1EDF3, false);
        }
    }

    private static Object argument(TranslatableContents contents, int index) { return contents.getArgs().length > index ? contents.getArgs()[index] : ""; }
    private DungeonNotifications() {}
}
