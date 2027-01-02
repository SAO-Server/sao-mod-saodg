package cn.saodg.application;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.platform.forge.*;
import cn.saodg.platform.forge.network.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** One server-thread transaction, optimistic conflict detection and a fixed setting allowlist. */
public final class AdminConfigService {
    private final MinecraftServer server;
    private final InstanceService instances;
    private final String epoch = UUID.randomUUID().toString();
    private final Map<UUID, Long> requests = new HashMap<>();
    private final Map<UUID, Integer> requestTicks = new HashMap<>();
    public AdminConfigService(MinecraftServer server, InstanceService instances) { this.server = server; this.instances = instances; }
    public void remove(UUID player) { requests.remove(player); requestTicks.remove(player); }
    private void authorize(CommandSourceStack source) {
        if (!server.isSameThread() || source.getServer() != server || !source.hasPermission(2)
                || source.getEntity() instanceof ServerPlayer player && (player.server != server || !player.hasPermissions(2)
                || server.getPlayerList().getPlayer(player.getUUID()) != player || player.connection == null || player.hasDisconnected())) {
            throw new IllegalStateException("saodg.config.denied");
        }
    }
    public String revision(CommandSourceStack source) {
        authorize(source);
        var canonical = new StringBuilder(epoch);
        for (var entry : AdminConfigCatalog.entries()) { canonical.append('|').append(entry.key()).append('=').append(entry.text()); }
        return RewardPayload.sha256(canonical.toString());
    }
    public CompoundTag snapshot(CommandSourceStack source, String status) {
        authorize(source);
        var root = new CompoundTag(); root.putBoolean("permitted", true); root.putString("revision", revision(source));
        root.putString("status", status); root.putBoolean("busy", instances.configurationBusy());
        var entries = new ListTag(); AdminConfigCatalog.entries().forEach(entry -> entries.add(entry.view(false))); root.put("entries", entries);
        return root;
    }
    public String apply(CommandSourceStack source, String expectedRevision, Map<String, String> edits) {
        authorize(source);
        if (!revision(source).equals(expectedRevision)) { throw new IllegalStateException("saodg.config.conflict"); }
        if (edits == null || edits.isEmpty() || edits.size() > AdminConfigRequest.MAX_EDITS) { throw new IllegalArgumentException("saodg.config.invalid"); }
        Map<AdminConfigCatalog.Entry, Object> changes = new LinkedHashMap<>(), previous = new LinkedHashMap<>();
        for (var edit : edits.entrySet()) {
            var entry = AdminConfigCatalog.entry(edit.getKey());
            if (entry == null) { throw new IllegalArgumentException("saodg.config.unknown"); }
            Object parsed = entry.parse(edit.getValue());
            if (entry.value().get().equals(parsed)) { continue; }
            if (entry.effect() == AdminConfigCatalog.Effect.IDLE && instances.configurationBusy()) { throw new IllegalStateException("saodg.config.busy"); }
            changes.put(entry, parsed); previous.put(entry, entry.value().get());
        }
        if (changes.isEmpty()) { return "saodg.config.unchanged"; }
        String dimension = String.valueOf(changes.getOrDefault(AdminConfigCatalog.entry("safeReturn.hubDimension"), SaodgConfig.RETURN_HUB_DIMENSION.get()));
        boolean hubEnabled = (Boolean) changes.getOrDefault(AdminConfigCatalog.entry("safeReturn.hubEnabled"), SaodgConfig.RETURN_HUB_ENABLED.get());
        if (hubEnabled || changes.containsKey(AdminConfigCatalog.entry("safeReturn.hubDimension"))) {
            var key = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(dimension));
            if (InstanceServiceDimension.isDungeon(key) || server.getLevel(key) == null) { throw new IllegalArgumentException("saodg.config.dimension"); }
        }
        try {
            changes.forEach(AdminConfigCatalog.Entry::set);
            SaodgConfig.SPEC.save();
        } catch (RuntimeException error) {
            previous.forEach(AdminConfigCatalog.Entry::set);
            try { SaodgConfig.SPEC.save(); } catch (RuntimeException secondary) { error.addSuppressed(secondary); }
            Saodg.LOGGER.error("SAODG admin config save failed; previous values restored", error);
            throw new IllegalStateException("saodg.config.save_failed");
        }
        Saodg.LOGGER.info("SAODG administrator {} changed server settings {}", source.getTextName(), changes.keySet().stream().map(AdminConfigCatalog.Entry::key).toList());
        return "saodg.config.saved";
    }
    public void open(ServerPlayer player) {
        var data = snapshot(player.createCommandSourceStack(), "");
        if (!SaodgNetwork.remotePresent(player)) { throw new IllegalStateException("saodg.config.client_required"); }
        SaodgNetwork.send(player, new AdminConfigView(0, true, data));
    }
    public void handle(ServerPlayer player, AdminConfigRequest request) {
        CompoundTag data;
        try {
            authorize(player.createCommandSourceStack());
            if (request.request() <= requests.getOrDefault(player.getUUID(), 0L)) { throw new IllegalStateException("saodg.config.stale_request"); }
            requests.put(player.getUUID(), request.request());
            int tick = server.getTickCount();
            if (tick - requestTicks.getOrDefault(player.getUUID(), tick - 4) < 4) { throw new IllegalStateException("saodg.ui.action_throttled"); }
            requestTicks.put(player.getUUID(), tick);
            String status = request.save() ? apply(player.createCommandSourceStack(), request.revision(), request.edits()) : "";
            data = snapshot(player.createCommandSourceStack(), status);
        } catch (RuntimeException error) {
            String status = error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : "saodg.config.invalid";
            if ("saodg.config.invalid".equals(status)) { Saodg.LOGGER.debug("SAODG admin config request failed for player {}", player.getUUID(), error); }
            try { data = snapshot(player.createCommandSourceStack(), status); }
            catch (RuntimeException denied) {
                Saodg.LOGGER.debug("SAODG admin config snapshot denied for player {}", player.getUUID(), denied);
                data = new CompoundTag(); data.putBoolean("permitted", false); data.putString("status", "saodg.config.denied");
            }
        }
        SaodgNetwork.send(player, new AdminConfigView(request.request(), false, data));
    }
}
