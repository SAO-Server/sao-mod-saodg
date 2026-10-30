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

/** Lightweight system cards: no particles, world meshes, polling or extra network packets. */
public final class DungeonNotifications {
    private static final TransientNoticeQueue<Card> QUEUE = new TransientNoticeQueue<>();
    private static final int HEADER = cn.saodg.client.ui.SaoPainter.NOTICE_HEADER;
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
        if (key.equals("saodg.run.generating") || key.equals("saodg.run.entered") || key.equals("saodg.run.returned")) { clear(); }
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
        var palette = cn.saodg.client.ui.SaodgTheme.palette(); var surface = new cn.saodg.client.ui.GuiSurface(graphics);
        cn.saodg.client.ui.SaoPainter.notice(surface, palette, left, top, panelWidth, panelHeight, HEADER, card.policy.color(), opacity);
        int cy = top + 12;
        cn.saodg.client.ui.SaoPainter.diamond(surface, left + 6, cy, 3, cn.saodg.client.ui.SaoPalette.alpha(0xFF000000 | palette.text(card.policy.color()), opacity));
        surface.flush();
        graphics.drawString(card.font, card.heading, left + 12, top + 8, Math.max(4, alpha) << 24 | palette.title() & 0xFFFFFF, false);
        for (int i = 0; i < card.lines.size(); i++) {
            graphics.drawString(card.font, card.lines.get(i), left + 12, top + 23 + i * 10, Math.max(4, alpha) << 24 | palette.ink() & 0xFFFFFF, false);
        }
    }

    private static Object argument(TranslatableContents contents, int index) { return contents.getArgs().length > index ? contents.getArgs()[index] : ""; }
    private DungeonNotifications() {}
}
