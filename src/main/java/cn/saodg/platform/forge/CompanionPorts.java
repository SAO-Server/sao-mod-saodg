package cn.saodg.platform.forge;

import cn.saodg.api.CompanionPort;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.*;

/** Dispatch by the lease's immutable owner ID; a missing owner is never replaced by another provider. */
public final class CompanionPorts implements CompanionPort {
    private final Map<String, CompanionPort> ports;
    public CompanionPorts(List<CompanionPort> values) {
        Map<String, CompanionPort> copy = new LinkedHashMap<>();
        for (var port : values) { if (copy.put(port.id(), port) != null) { throw new IllegalArgumentException("duplicate companion port"); } }
        ports = Collections.unmodifiableMap(copy);
    }
    @Override public String id() { return "saodg:companion_ports_v1"; }
    @Override public boolean supports(String id) { return ports.containsKey(id); }
    @Override public boolean detected() { return ports.values().stream().anyMatch(CompanionPort::detected); }
    @Override public boolean available() { return detected() && ports.values().stream().filter(CompanionPort::detected).allMatch(CompanionPort::available); }
    @Override public Map<String, String> diagnostics() {
        Map<String, String> result = new LinkedHashMap<>();
        ports.forEach((id, port) -> port.diagnostics().forEach((key, value) -> result.put(id + "/" + key, value))); return Map.copyOf(result);
    }
    @Override public boolean sameAsset(Binding first, Binding second) {
        var port = ports.get(first.port()); return port != null && first.port().equals(second.port()) && port.sameAsset(first, second);
    }
    @Override public List<Binding> entryBindings(ServerPlayer player) throws Exception {
        List<Binding> result = new ArrayList<>(); for (var port : ports.values()) { result.addAll(port.entryBindings(player)); } return List.copyOf(result);
    }
    @Override public Optional<Binding> inspect(Entity entity) throws Exception {
        for (var port : ports.values()) { var binding = port.inspect(entity); if (binding.isPresent()) { return binding; } } return Optional.empty();
    }
    @Override public Optional<Binding> born(Entity entity, ServerPlayer owner, long duration) throws Exception {
        for (var port : ports.values()) { var binding = port.born(entity, owner, duration); if (binding.isPresent()) { return binding; } } return Optional.empty();
    }
    @Override public boolean allowNativeEnd(Entity entity) throws Exception {
        for (var port : ports.values()) { if (!port.allowNativeEnd(entity)) { return false; } } return true;
    }
    @Override public Optional<Binding> observedEnd(Entity entity) throws Exception {
        for (var port : ports.values()) { var binding = port.observedEnd(entity); if (binding.isPresent()) { return binding; } } return Optional.empty();
    }
    @Override public boolean matches(Binding binding, Entity entity) throws Exception {
        var port = ports.get(binding.port()); return port != null && port.matches(binding, entity);
    }
    @Override public Recall recall(Binding binding) throws Exception {
        var port = ports.get(binding.port()); return port == null ? Recall.UNAVAILABLE : port.recall(binding);
    }
    @Override public Recall missingAfterScan(Binding binding) throws Exception {
        var port = ports.get(binding.port()); return port == null ? Recall.UNAVAILABLE : port.missingAfterScan(binding);
    }
    @Override public Optional<BlockPos> recoveryPosition(Binding binding) throws Exception {
        var port = ports.get(binding.port()); return port == null ? Optional.empty() : port.recoveryPosition(binding);
    }
}
