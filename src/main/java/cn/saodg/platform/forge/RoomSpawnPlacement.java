package cn.saodg.platform.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

import java.io.IOException;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/** Bounded local scatter around authored spawn anchors, retaining floor and room boundaries. */
public final class RoomSpawnPlacement {
    public static BlockPos choose(ServerLevel level, Mob enemy, BlockPos anchor, Random random,
                                  Predicate<BlockPos> inRoom, List<Mob> prepared) throws IOException {
        for (int attempt = 0; attempt < 97; attempt++) {
            BlockPos candidate = attempt == 96 ? anchor : anchor.offset(random.nextInt(13) - 6, 0, random.nextInt(13) - 6);
            if (!inRoom.test(candidate) || !level.hasChunkAt(candidate)) { continue; }
            enemy.moveTo(candidate.getX() + .5, candidate.getY(), candidate.getZ() + .5, random.nextInt(360), 0);
            if (ReturnLocation.safe(level, enemy.getX(), enemy.getY(), enemy.getZ()) && level.noCollision(enemy)
                    && prepared.stream().noneMatch(other -> other.getBoundingBox().inflate(.15).intersects(enemy.getBoundingBox()))) { return candidate; }
        }
        throw new IOException("no safe random enemy spawn near " + anchor);
    }
    private RoomSpawnPlacement() {}
}
