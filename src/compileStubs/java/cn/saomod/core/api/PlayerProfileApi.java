package cn.saomod.core.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Compile-time stub matching sao-mod-core API signatures. Never packaged. */
public interface PlayerProfileApi {
    int profession(Player player);

    String professionName(int role);

    int level(Player player);

    boolean isDowned(Player player);

    int downedTicks(Player player);

    int rescueTicks(Player player);

    void grantXp(ServerPlayer player, int amount);

    default Optional<String> partyId(Player player) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default List<UUID> partyMembers(ServerPlayer player) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default int xp(Player player) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default int maxXp() {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default boolean pointsEligible(Player player) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default boolean pointsFull(Player player) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default int awardPoints(ServerPlayer player, int amount, @Nullable UUID source) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    default int unlockedFloor(Player player) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }
}
