package cn.saodg.integration.sao;

import cn.saodg.api.*;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Server-side player profiles with an optional Core party adapter. */
public final class SaoProviders implements PlayerProfileProvider, PartyProvider {
    private final MinecraftServer server;
    private final Set<String> warned = new HashSet<>();

    public SaoProviders(MinecraftServer server) {
        this.server = server;
    }

    public boolean detected() { return SaoCoreApiBridge.isLoaded(); }

    // Current Core alpha.1 rescue countdown in ticks.
    public int downedWindow() { return 200; }

    public Map<String, String> health() {
        return Map.of("sao_core", detected() ? "AVAILABLE" : "UNAVAILABLE",
                "teamOf", detected() ? "AVAILABLE" : "UNAVAILABLE");
    }

    private <T> Query<T> query(String key, java.util.function.Supplier<T> read) {
        if (!detected()) {
            return Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.missing");
        }
        try {
            return Query.known(read.get());
        } catch (RuntimeException | LinkageError error) {
            if (warned.add(key)) { Saodg.LOGGER.error("SAODG Core query failed: {}", key, error); }
            return Query.unknown(Query.Status.ERROR, "saodg.integration.query_failed");
        }
    }
    @Override public Profile profile(UUID id) {
        if (!server.isSameThread()) {
            Query<Integer> unavailable = Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread");
            return new Profile(id, unavailable, unavailable, Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"),
                    Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"));
        }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            Query<Integer> unavailable = Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.offline");
            return new Profile(id, unavailable, unavailable, Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.offline"), downed(id));
        }
        var knownLevel = query("level", () -> SaoCoreApiBridge.profileLevel(player));
        if (knownLevel.known() && knownLevel.value() < 1) {
            knownLevel = Query.unknown(Query.Status.ERROR, "saodg.integration.invalid_level");
        }
        var knownProfession = query("role", () -> SaoCoreApiBridge.profileProfession(player));
        Query<String> name = knownProfession.known()
                ? query("role_name", () -> SaoCoreApiBridge.profileProfessionName(knownProfession.value()))
                : Query.unknown(knownProfession.status(), knownProfession.reason());
        return new Profile(id, knownLevel, knownProfession, name, downed(id));
    }
    @Override public Query<Boolean> downed(UUID id) {
        if (!server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) { return Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.offline"); }
        return detected() ? query("downed", () -> SaoCoreApiBridge.isDowned(player)) : Query.known(false);
    }
    @Override public Query<Party> party(UUID id) {
        if (!server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) { return Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.offline"); }
        return query("party", () -> {
            var partyId = SaoCoreApiBridge.partyId(player);
            if (partyId.isEmpty()) { return new Party("", List.of(id), 0, false); }
            var members = SaoCoreApiBridge.partyMembers(player).stream().distinct().toList();
            var online = members.stream().filter(member -> server.getPlayerList().getPlayer(member) != null).toList();
            return new Party(partyId.get(), online, members.size() - online.size(), false);
        });
    }
    public CompoundTag profileTag(UUID id) {
        Profile value = profile(id); CompoundTag tag = new CompoundTag(); tag.putString("level_status", value.level().status().name());
        tag.putString("role_status", value.profession().status().name()); tag.putString("downed_status", value.downed().status().name());
        if (value.level().known()) { tag.putInt("level", value.level().value()); }
        if (value.profession().known()) { tag.putInt("role", value.profession().value()); }
        if (value.professionName().known()) { tag.putString("role_name", value.professionName().value()); }
        if (value.downed().known()) { tag.putBoolean("downed", value.downed().value()); }
        if (server.isSameThread()) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                var floor = query("unlocked_floor", () -> SaoCoreApiBridge.unlockedFloor(player));
                if (floor.known()) { tag.putInt("unlocked_floor", floor.value()); }
            }
        }
        return tag;
    }
}
