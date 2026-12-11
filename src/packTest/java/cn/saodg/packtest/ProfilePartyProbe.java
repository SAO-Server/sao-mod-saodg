package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.api.Query;
import cn.saodg.integration.sao.SaoCoreApiBridge;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** One opt-in adapter comparison with disposable scoreboard teammates and Core's normal rescue path. */
final class ProfilePartyProbe {
    private boolean done;
    private int ticks;
    private int rescueRequested;
    private int rescueStarted;
    private int lastOwnerTick = -1;
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final List<NativeOwnerProbe.Actor> actors = new ArrayList<>();
    private PlayerTeam team;

    ProfilePartyProbe() {
        MinecraftForge.EVENT_BUS.addListener(this::tick);
        MinecraftForge.EVENT_BUS.addListener((TickEvent.PlayerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END && !actors.isEmpty() && event.player == actors.get(0).player()) {
                lastOwnerTick = actors.get(0).player().server.getTickCount();
            }
        });
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packProfilePartyAcceptance") && !Boolean.getBoolean("saodg.packDownedAcceptance") || ++ticks < 40) { return; }
        var server = event.getServer();
        try {
            if (rescueRequested != 0) {
                var owner = actors.get(0).player();
                if (lastOwnerTick != server.getTickCount()) { owner.connection.tick(); }
                if (rescueStarted == 0) {
                    if (server.getTickCount() - rescueRequested < 65) { return; }
                    owner.invulnerableTime = 0;
                    owner.hurt(owner.damageSources().generic(), 100000);
                    require(SaoCoreApiBridge.isDowned(owner) && owner.getHealth() == 1F && owner.isAlive(),
                            "Adapter must observe the living downed player");
                    report.put("native_try_down_observed", true);
                    rescueStarted = server.getTickCount();
                    return;
                }
                int elapsed = server.getTickCount() - rescueStarted;
                require(elapsed <= 100, "Core rescue did not complete in the expected window");
                if (SaoCoreApiBridge.isDowned(owner)) { return; }
                require(elapsed >= 60 && owner.isAlive() && owner.getHealth() > 1F, "Core rescue must restore the actual living player");
                report.put("rescue_elapsed_ticks", elapsed);
                report.put("rescued_health", owner.getHealth());
                report.put("native_rescue_observed", true);
                report.put("scope", "actual_player_ticks_outside_instances");
                report.put("passed", true);
                finish(server);
                return;
            }
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            var service = InstanceService.require(server);
            require(server.getPlayerList().getPlayerCount() == 0 && service.runs().isEmpty(), "No real players or active runs may be present");
            for (int i = 0; i < 2; i++) {
                var actor = NativeOwnerProbe.prepareActor(server, "dg_profile_" + i); actors.add(actor); server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
            }
            var provider = service.profiles(); var owner = actors.get(0).player(); var member = actors.get(1).player();
            report.put("actors", actors.stream().map(a -> a.player().getUUID().toString()).toList());
            for (var actor : actors) {
                var player = actor.player(); var profile = provider.profile(player.getUUID());
                report.put(player.getGameProfile().getName(), provider.profileTag(player.getUUID()).toString());
                require(profile.level().known() && profile.downed().known(), "Online SAO level/downed queries must be known");
                require(profile.level().value() == SaoCoreApiBridge.profileLevel(player), "Adapter level matches the current native owner");
                int role = SaoCoreApiBridge.profileProfession(player);
                require(profile.profession().known() && profile.profession().value() == role
                        && profile.professionName().known() && profile.professionName().value().equals(SaoCoreApiBridge.profileProfessionName(role)),
                        "Adapter preserves the profession and label returned by Core");
                require(!profile.downed().value() && !SaoCoreApiBridge.isDowned(player), "Fresh normal actor has the native non-downed state");
            }
            UUID offline = UUID.randomUUID();
            require(provider.profile(offline).level().status() == Query.Status.UNAVAILABLE && provider.downed(offline).status() == Query.Status.UNAVAILABLE && provider.party(offline).status() == Query.Status.UNAVAILABLE, "Offline actors must remain unavailable");
            team = CorePartyFixture.create(server, actors);
            var a = provider.party(owner.getUUID()); var b = provider.party(member.getUUID());
            require(a.known() && b.known() && !a.value().socialId().isEmpty() && a.value().socialId().equals(b.value().socialId()), "Core must return one shared party identity");
            require(new HashSet<>(a.value().onlineMembers()).equals(Set.of(owner.getUUID(), member.getUUID())) && a.value().unresolvedMembers() == 0, "Adapter reports the actual two online party members");
            require(!a.value().leaderKnown(), "Adapter must not fabricate leader authority");
            report.put("native_party", a.value()); report.put("offline_unavailable", true); report.put("native_profiles_match", true);
            if (Boolean.getBoolean("saodg.packDownedAcceptance")) {
                owner.setGameMode(net.minecraft.world.level.GameType.SURVIVAL); member.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                member.teleportTo(server.overworld(), owner.getX() + 1, owner.getY(), owner.getZ(), 0, 0); member.setShiftKeyDown(true);
                rescueRequested = server.getTickCount();
                return;
            }
            report.put("passed", true);
        } catch (Throwable error) { report.put("passed", false); report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Profile-Probe").error("SAODG_PROFILE_PARTY_FAILED", error); }
        finish(server);
    }

    private void finish(MinecraftServer server) {
        done = true;
        CorePartyFixture.remove(server, team);
        for (int i = actors.size() - 1; i >= 0; i--) {
            var actor = actors.get(i);
            try {
                actor.player().setShiftKeyDown(false);
                if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); }
            }
            catch (Throwable error) { report.put("passed", false); report.put("actor_cleanup_error", error.toString()); }
            finally { actor.channel().finishAndReleaseAll(); }
        }
        try { var file = Path.of("profile-party-probe-" + UUID.randomUUID() + ".json"); Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW); LoggerFactory.getLogger("SAODG-Profile-Probe").info("SAODG_PROFILE_PARTY_RESULT {} {}", file, report); }
        catch (Exception error) { LoggerFactory.getLogger("SAODG-Profile-Probe").error("Private profile report write failed", error); }
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
