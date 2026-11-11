package cn.saodg.client.view;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Bounded observations of already received system messages, not an authoritative clue journal or a new protocol. */
public final class UiMessages {
    public record Message(String key, Component body, long receivedAt) {
        public Message { body = UiTextCopy.copy(body); }
        @Override public Component body() { return UiTextCopy.copy(body); }
    }
    public record Notice(String headingKey, Component body, String group, int priority, long age, long duration) {
        public Notice { body = UiTextCopy.copy(body); }
        @Override public Component body() { return UiTextCopy.copy(body); }
    }
    private static final ArrayDeque<Message> MESSAGES = new ArrayDeque<>();
    private static UUID context;
    public static void context(UUID next) {
        if (!Objects.equals(context, next)) { MESSAGES.clear(); context = next; }
    }
    public static void receive(Component body, boolean overlay, long now) {
        if (overlay || !(body.getContents() instanceof TranslatableContents translated)
                || body.getStyle().getClickEvent() != null || !body.getSiblings().isEmpty()) { return; }
        String key = translated.getKey();
        if (!key.startsWith("saodg.secret.") && !key.startsWith("saodg.event.") && !key.startsWith("saodg.room.guide.")) { return; }
        if (MESSAGES.size() >= 64) { MESSAGES.removeFirst(); }
        MESSAGES.addLast(new Message(key, body, now));
    }
    /** Dedicated notices bypass chat callbacks; capture once before their optional chat forwarding. */
    public static void receiveScoped(UUID run, Component body, long now) {
        context(run);
        receive(body, false, now);
    }
    public static List<Message> read() { return List.copyOf(MESSAGES); }
    public static void clear() { MESSAGES.clear(); context = null; }
    private UiMessages() {}
}
