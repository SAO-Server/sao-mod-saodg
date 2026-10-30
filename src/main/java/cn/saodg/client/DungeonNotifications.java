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
        var card = active.notice().value(); int textWidth = cn.saodg.client.ui.DungeonHudPainter.NOTICE_W - 16;
        if (card.width != textWidth || card.font != minecraft.font) {
            card.width = textWidth; card.font = minecraft.font;
            card.heading = Component.translatable("saodg.notice.title." + card.policy.title()).getString();
            var lines = card.font.split(card.body, textWidth); card.lines = List.copyOf(lines.subList(0, Math.min(3, lines.size())));
        }
        float opacity = Math.min(1, Math.min(active.age() / 140f, (active.notice().duration() - active.age()) / 400f));
        if (opacity * 255 < 4) { return; }
        // The SYSTEM card sits in the HUD's dock (left pocket under the pack's party rows), clear of the boss bar and Jade.
        var zone = HudDock.zone(width, height); int cardHeight = cn.saodg.client.ui.DungeonHudPainter.noticeHeight(card.lines.size());
        double cap = ClientOptions.SCALE.get();
        double scale = Math.min(cap, Math.min(zone.width() / (double) cn.saodg.client.ui.DungeonHudPainter.NOTICE_W, zone.height() / (double) cardHeight));
        scale = Math.max(scale, Math.min(cap, HudDock.readable(minecraft.getWindow().getGuiScale())));
        var lines = new java.util.ArrayList<String>();
        for (var line : card.lines) { var text = new StringBuilder(); line.accept((index, style, codePoint) -> { text.appendCodePoint(codePoint); return true; }); lines.add(text.toString()); }
        graphics.pose().pushPose(); graphics.pose().translate(zone.x0(), zone.y0(), 300); graphics.pose().scale((float) scale, (float) scale, 1);
        var surface = new cn.saodg.client.ui.GuiSurface(graphics);
        cn.saodg.client.ui.DungeonHudPainter.notice(surface, cn.saodg.client.ui.SaodgTheme.palette(), card.heading, lines, card.policy.color(), opacity, active.age());
        surface.flush(); graphics.pose().popPose();
    }

    private static Object argument(TranslatableContents contents, int index) { return contents.getArgs().length > index ? contents.getArgs()[index] : ""; }
    private DungeonNotifications() {}
}
