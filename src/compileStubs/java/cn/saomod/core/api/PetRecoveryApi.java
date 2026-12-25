package cn.saomod.core.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;

/** Compile-time stub matching sao-mod-core API signatures. Never packaged. */
public final class PetRecoveryApi {
    public record Deployment(UUID owner, UUID record, UUID nonce, UUID entity, ResourceLocation entityType) {}

    public record LastPosition(BlockPos position, Optional<ResourceLocation> lastDimension,
                               Optional<ResourceLocation> deploymentDimension) {}

    public enum Recall { CONFIRMED, WAITING, CONFLICT }

    PetRecoveryApi() {}

    public List<Deployment> deployments(MinecraftServer server, UUID owner) throws IOException {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public Optional<Deployment> inspect(MinecraftServer server, Entity entity) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public Recall recall(MinecraftServer server, Deployment deployment) throws IOException {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public Optional<LastPosition> recoveryPosition(MinecraftServer server, Deployment deployment) throws IOException {
        throw new UnsupportedOperationException("Compile-time stub only");
    }
}
