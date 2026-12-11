package cn.saodg.integration.sao;

import cn.saodg.api.CompanionPort;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Adapts Core's native deployment and durable recall contract to the existing dungeon lease. */
public final class SaoCompanions implements CompanionPort {
    private static final String PORT = "sao:pet_roster_v1";
    private final MinecraftServer server;

    public SaoCompanions(MinecraftServer server) {
        this.server = server;
    }

    @Override public String id() { return PORT; }
    @Override public boolean detected() { return SaoCoreApiBridge.isLoaded(); }
    @Override public boolean available() { return detected(); }

    @Override public boolean sameAsset(Binding first, Binding second) {
        return PORT.equals(first.port()) && PORT.equals(second.port()) && first.owner().equals(second.owner())
                && first.token().hasUUID("record") && second.token().hasUUID("record")
                && first.token().getUUID("record").equals(second.token().getUUID("record"));
    }

    @Override public List<Binding> entryBindings(ServerPlayer player) throws IOException {
        if (!detected()) return List.of();
        ready();
        if (player.server != server) throw new IOException("saodg.companion.deployment_unavailable");
        var bindings = SaoCoreApiBridge.petDeployments(server, player.getUUID());
        if (bindings.size() > 32) throw new IOException("saodg.companion.capacity");
        return bindings;
    }

    @Override public Optional<Binding> inspect(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level) || level.getServer() != server
                || !SaoCoreApiBridge.isPet(entity)) return Optional.empty();
        ready();
        return SaoCoreApiBridge.inspectPet(server, entity);
    }

    @Override public boolean matches(Binding binding, Entity entity) {
        return PORT.equals(binding.port()) && entity != null && binding.entity().equals(entity.getUUID())
                && inspect(entity).filter(binding::equals).isPresent();
    }

    @Override public Recall recall(Binding binding) throws IOException {
        if (!available() || !PORT.equals(binding.port())) return Recall.UNAVAILABLE;
        ready();
        return SaoCoreApiBridge.recallPet(server, binding, checkedToken(binding));
    }

    @Override public Optional<BlockPos> recoveryPosition(Binding binding) throws IOException {
        ready();
        return SaoCoreApiBridge.petRecoveryPosition(server, binding, checkedToken(binding));
    }

    private void ready() {
        if (!server.isSameThread() || !available()) throw new IllegalStateException("saodg.companion.adapter_unavailable");
    }

    private static CompoundTag checkedToken(Binding binding) throws IOException {
        var token = binding.token();
        if (!PORT.equals(binding.port()) || token.size() != 3 || !token.contains("schema", Tag.TAG_INT)
                || token.getInt("schema") != 1 || !token.hasUUID("record") || !token.hasUUID("deployment")) {
            throw new IOException("unsupported companion owner token");
        }
        return token;
    }

    static Binding binding(UUID owner, UUID record, UUID nonce, UUID entity, ResourceLocation entityType) {
        var token = new CompoundTag();
        token.putInt("schema", 1);
        token.putUUID("record", record);
        token.putUUID("deployment", nonce);
        return new Binding(owner, entity, entityType.toString(), PORT, token);
    }
}
