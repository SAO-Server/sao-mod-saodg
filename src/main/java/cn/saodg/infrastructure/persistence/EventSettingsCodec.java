package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.exploration.*;
import net.minecraft.nbt.*;
import java.util.*;

public final class EventSettingsCodec {
    public static CompoundTag save(EventSettings settings) {
        var tag = new CompoundTag(); tag.putInt("version", 2); tag.putInt("chance", settings.chance());
        tag.putInt("maximum", settings.maximum()); tag.putInt("seconds", settings.seconds());
        settings.rules().forEach((event, rule) -> {
            var value = new CompoundTag(); value.putBoolean("enabled", rule.enabled()); value.putBoolean("required", rule.required()); value.putInt("experience", rule.experience()); tag.put(event.name(), value);
        });
        return tag;
    }
    public static EventSettings load(CompoundTag tag) {
        if (tag.getInt("version") != 1 && tag.getInt("version") != 2) { throw new IllegalArgumentException("invalid event schema"); }
        for (String key : List.of("chance", "maximum", "seconds")) { if (!tag.contains(key, Tag.TAG_INT)) { throw new IllegalArgumentException("missing event setting"); } }
        var rules = new EnumMap<RoomEvent, EventSettings.Rule>(RoomEvent.class);
        for (RoomEvent event : RoomEvent.values()) {
            if (event == RoomEvent.NONE || tag.getInt("version") == 1 && event.adventure()) { continue; }
            if (!tag.contains(event.name(), Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("missing event rule"); }
            var value = tag.getCompound(event.name());
            for (String key : List.of("enabled", "required")) { if (!value.contains(key, Tag.TAG_BYTE) || value.getByte(key) < 0 || value.getByte(key) > 1) { throw new IllegalArgumentException("invalid event boolean"); } }
            if (!value.contains("experience", Tag.TAG_INT)) { throw new IllegalArgumentException("missing event reward"); }
            rules.put(event, new EventSettings.Rule(value.getBoolean("enabled"), value.getBoolean("required"), value.getInt("experience")));
        }
        return new EventSettings(tag.getInt("chance"), tag.getInt("maximum"), tag.getInt("seconds"), rules);
    }
}
