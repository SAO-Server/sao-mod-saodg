package cn.saodg.platform.forge;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

public final class InstanceServiceDimension {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("saodg", "dungeon"));
    public static ResourceKey<Level> key(long number) {
        if (number < 0) { throw new IllegalArgumentException("invalid dungeon dimension number"); }
        return number == 0 ? KEY : ResourceKey.create(Registries.DIMENSION, new ResourceLocation("saodg", "dungeon" + number));
    }
    public static boolean isDungeon(ResourceKey<Level> key) { return isDungeonId(key.location()); }
    public static boolean isDungeonId(ResourceLocation id) {
        if (id == null || !id.getNamespace().equals("saodg")) { return false; }
        String path = id.getPath();
        if (path.equals("dungeon")) { return true; }
        if (!path.startsWith("dungeon") || path.charAt(7) == '0') { return false; }
        for (int index = 7; index < path.length(); index++) {
            char digit = path.charAt(index);
            if (digit < '0' || digit > '9') { return false; }
        }
        return true;
    }
    private InstanceServiceDimension() {}
}
