package cn.saodg.platform.forge.network;

import net.minecraft.network.FriendlyByteBuf;
import java.util.*;

public record AdminConfigRequest(long request, boolean save, String revision, Map<String, String> edits) {
    public static final int MAX_EDITS = 96;
    public AdminConfigRequest {
        if (request < 1 || revision == null || revision.length() > 64 || edits == null || edits.size() > MAX_EDITS
                || !save && (!revision.isEmpty() || !edits.isEmpty())
                || save && (!revision.matches("[0-9a-f]{64}") || edits.isEmpty())
                || edits.entrySet().stream().anyMatch(e -> e.getKey() == null || e.getKey().isEmpty() || e.getKey().length() > 80 || e.getValue() == null || e.getValue().length() > 64)) {
            throw new IllegalArgumentException("invalid admin config request");
        }
        edits = Map.copyOf(edits);
    }
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarLong(request); buffer.writeBoolean(save); buffer.writeUtf(revision, 64);
        buffer.writeVarInt(edits.size()); edits.forEach((key, value) -> { buffer.writeUtf(key, 80); buffer.writeUtf(value, 64); });
    }
    public static AdminConfigRequest decode(FriendlyByteBuf buffer) {
        long request = buffer.readVarLong(); boolean save = buffer.readBoolean(); String revision = buffer.readUtf(64);
        int count = buffer.readVarInt(); if (count < 0 || count > MAX_EDITS) { throw new IllegalArgumentException("invalid admin edit count"); }
        Map<String, String> edits = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            if (edits.putIfAbsent(buffer.readUtf(80), buffer.readUtf(64)) != null) { throw new IllegalArgumentException("duplicate admin setting"); }
        }
        return new AdminConfigRequest(request, save, revision, edits);
    }
}
