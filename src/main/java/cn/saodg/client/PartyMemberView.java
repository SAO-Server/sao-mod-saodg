package cn.saodg.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Locale;

/** Shared map/HUD presentation; absent or invalid health never becomes a full health bar. */
public record PartyMemberView(String status, int color, boolean healthKnown, float health, float maximum) {
    public static PartyMemberView read(CompoundTag member) {
        String status = member.getBoolean("eliminated") ? "out" : !member.getBoolean("online") ? "offline"
                : !member.getBoolean("downed_known") ? "unknown" : member.getBoolean("downed") ? "downed" : "online";
        float health = member.getFloat("health"), maximum = member.getFloat("max_health");
        boolean known = !status.equals("out") && !status.equals("offline")
                && member.contains("health", Tag.TAG_FLOAT) && member.contains("max_health", Tag.TAG_FLOAT)
                && Float.isFinite(health) && Float.isFinite(maximum) && health >= 0 && maximum > 0;
        int color = switch (status) {
            case "out" -> 0xC28484; case "offline", "unknown" -> 0x9AA8B4; case "downed" -> 0xE5B477;
            default -> known && health / maximum < .25F ? 0xEF8080 : known && health / maximum < .5F ? 0xE5B477 : 0x8BE3AF;
        };
        return new PartyMemberView(status, color, known, known ? Math.min(health, maximum) : 0, known ? maximum : 0);
    }

    public float fraction() { return healthKnown ? health / maximum : 0; }
    public String healthText() { return healthKnown ? String.format(Locale.ROOT, "%.0f/%.0f", Math.ceil(health), Math.ceil(maximum)) : ""; }
}
