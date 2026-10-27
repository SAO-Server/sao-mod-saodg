package cn.saodg.domain.reward;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Expanded server-owned reward; no registry indices or live loot-table references. */
public record RewardPayload(String version, String choice, List<Item> items, long dungeonXp, long kolDelta) {
    public record Item(String id, int count, String tag, UUID boundTo) {
        public Item(String id, int count, String tag) { this(id, count, tag, null); }
        public Item {
            if (id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+") || count < 1 || count > 4096
                    || tag == null || tag.length() > 8192 || boundTo != null && !MaterialBinding.supports(id)) { throw new IllegalArgumentException("invalid reward item"); }
        }
    }
    public RewardPayload {
        items = List.copyOf(items);
        if (version == null || version.isBlank() || version.length() > 128 || choice == null
                || !choice.matches("[a-z0-9_]{1,32}") || items.size() > 64 || dungeonXp < 0 || dungeonXp > 1_000_000_000L) {
            throw new IllegalArgumentException("invalid reward payload");
        }
    }
    public boolean hasBoundMaterials() { return items.stream().anyMatch(item -> item.boundTo() != null); }
    public String hash() {
        boolean bound = hasBoundMaterials(); StringBuilder text = new StringBuilder(bound ? "SAODG-REWARD-2|" : "");
        append(text, version); append(text, choice); append(text, Long.toString(dungeonXp)); append(text, Long.toString(kolDelta));
        for (Item item : items) {
            append(text, item.id()); append(text, Integer.toString(item.count())); append(text, item.tag());
            if (bound) { append(text, item.boundTo() == null ? "" : item.boundTo().toString()); }
        }
        return sha256(text.toString());
    }
    private static void append(StringBuilder text, String value) { text.append(value.length()).append(':').append(value); }
    public static String sha256(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}
