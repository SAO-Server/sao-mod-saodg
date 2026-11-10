package cn.saodg.platform.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.io.IOException;

public record ReturnLocation(ResourceKey<Level> dimension, double x, double y, double z,
                             float yaw, float pitch, GameType gameMode) {
    public ReturnLocation {
        if (dimension == null || gameMode == null || !Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(z) || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || Math.abs(x) > 29999900 || Math.abs(z) > 29999900) {
            throw new IllegalArgumentException("invalid return location");
        }
    }
    public static ReturnLocation capture(ServerPlayer player) {
        return new ReturnLocation(player.level().dimension(), player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot(), player.gameMode.getGameModeForPlayer());
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", dimension.location().toString());
        tag.putDouble("x", x); tag.putDouble("y", y); tag.putDouble("z", z);
        tag.putFloat("yaw", yaw); tag.putFloat("pitch", pitch); tag.putString("game_mode", gameMode.getName());
        return tag;
    }

    public static ReturnLocation load(CompoundTag tag) throws IOException {
        try {
            if (!tag.contains("dimension") || !tag.contains("game_mode") || !tag.contains("x")
                    || !tag.contains("y") || !tag.contains("z")) { throw new IOException("missing return fields"); }
            GameType mode = GameType.byName(tag.getString("game_mode"), null);
            return new ReturnLocation(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(tag.getString("dimension"))),
                    tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"), tag.getFloat("yaw"), tag.getFloat("pitch"), mode);
        } catch (RuntimeException error) { throw new IOException("corrupt return location", error); }
    }

    public ReturnLocation safeDestination(MinecraftServer server) throws IOException {
        return safeDestination(server, null);
    }

    /**
     * Same chain, plus the player's own respawn anchor (bed/respawn anchor) before the overworld-spawn search.
     * Any destination must still pass {@link #safe}, so a hazardous bed never becomes the return point.
     */
    public ReturnLocation safeDestination(MinecraftServer server, ServerPlayer player) throws IOException {
        ServerLevel original = server.getLevel(dimension);
        if (original != null && !dimension.equals(InstanceServiceDimension.KEY) && safe(original, x, y, z)) { return this; }
        if (SaodgConfig.RETURN_HUB_ENABLED.get()) {
            ResourceLocation hubId = ResourceLocation.tryParse(SaodgConfig.RETURN_HUB_DIMENSION.get());
            double hubX = SaodgConfig.RETURN_HUB_X.get(), hubY = SaodgConfig.RETURN_HUB_Y.get(), hubZ = SaodgConfig.RETURN_HUB_Z.get();
            if (hubId != null && !hubId.equals(InstanceServiceDimension.KEY.location())
                    && Double.isFinite(hubX) && Double.isFinite(hubY) && Double.isFinite(hubZ)) {
                ResourceKey<Level> hubKey = ResourceKey.create(Registries.DIMENSION, hubId);
                ServerLevel hub = server.getLevel(hubKey);
                if (hub != null && safe(hub, hubX, hubY, hubZ)) {
                    return new ReturnLocation(hubKey, hubX, hubY, hubZ, yaw, pitch, gameMode);
                }
            }
        }
        if (player != null) {
            var anchor = playerRespawn(player);
            if (anchor != null && !anchor.dimension().equals(InstanceServiceDimension.KEY)) {
                ServerLevel level = server.getLevel(anchor.dimension());
                if (level != null && safe(level, anchor.x(), anchor.y(), anchor.z())) {
                    return new ReturnLocation(anchor.dimension(), anchor.x(), anchor.y(), anchor.z(), yaw, pitch, gameMode);
                }
            }
        }
        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        // Bounded fallback search, never overwrites a player's existing world. Widened rings keep a blocked spawn
        // centre from stranding a returning player when the immediate area is covered by hazards or builds.
        ReturnLocation found = searchSpawn(overworld, spawn, 16, false);
        if (found == null) { found = searchSpawn(overworld, spawn, 32, true); }
        if (found != null) { return new ReturnLocation(found.dimension(), found.x(), found.y(), found.z(), yaw, pitch, gameMode); }
        throw new IOException("no verified safe return location near overworld spawn");
    }

    /** Wider rings only consider already-loaded chunks, so a blocked spawn centre cannot force chunk generation. */
    private ReturnLocation searchSpawn(ServerLevel overworld, BlockPos spawn, int limit, boolean loadedOnly) {
        for (int radius = 0; radius <= limit; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) { continue; }
                    int xx = spawn.getX() + dx, zz = spawn.getZ() + dz;
                    if (loadedOnly && !overworld.hasChunkAt(new BlockPos(xx, spawn.getY(), zz))) { continue; }
                    int surface = overworld.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, xx, zz);
                    for (int yy : new int[] {spawn.getY(), surface, surface + 1, spawn.getY() + 1, spawn.getY() - 1}) {
                        if (safe(overworld, xx + 0.5, yy, zz + 0.5)) {
                            return new ReturnLocation(Level.OVERWORLD, xx + 0.5, yy, zz + 0.5, 0, 0, gameMode);
                        }
                    }
                }
            }
        }
        return null;
    }

    /** The player's own respawn anchor; null when none is set or the anchor is not a usable dimension. */
    private static ReturnLocation playerRespawn(ServerPlayer player) {
        BlockPos position = player.getRespawnPosition();
        ResourceKey<Level> dimension = player.getRespawnDimension();
        if (position == null || dimension == null) { return null; }
        return new ReturnLocation(dimension, position.getX() + .5, position.getY(), position.getZ() + .5, 0, 0, GameType.SURVIVAL);
    }

    public static boolean safe(ServerLevel level, double x, double y, double z) {
        BlockPos feet = BlockPos.containing(x, y, z);
        if (y < level.getMinBuildHeight() + 1 || y + 2 >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(feet)) { return false; }
        level.getChunk(feet);
        if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) { return false; }
        for (BlockPos p : new BlockPos[] {feet.below(), feet, feet.above()}) {
            var block = level.getBlockState(p).getBlock();
            if (!level.getFluidState(p).isEmpty() || block instanceof net.minecraft.world.level.block.FireBlock
                    || block == net.minecraft.world.level.block.Blocks.MAGMA_BLOCK || block == net.minecraft.world.level.block.Blocks.CACTUS
                    || block == net.minecraft.world.level.block.Blocks.CAMPFIRE || block == net.minecraft.world.level.block.Blocks.SOUL_CAMPFIRE
                    || block == net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH || block == net.minecraft.world.level.block.Blocks.POWDER_SNOW
                    || block == net.minecraft.world.level.block.Blocks.WITHER_ROSE) { return false; }
        }
        return level.noCollision(new AABB(x - 0.35, y, z - 0.35, x + 0.35, y + 1.85, z + 0.35));
    }
}
