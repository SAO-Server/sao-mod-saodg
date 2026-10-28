package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.api.Query;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** One opt-in read-only adapter comparison with native SAO invite/accept on disposable actors. */
final class ProfilePartyProbe {
    private boolean done; private int ticks;
    ProfilePartyProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packProfilePartyAcceptance") || ++ticks < 40) { return; }
        done = true;
        var server = event.getServer(); var report = new LinkedHashMap<String, Object>(); var actors = new ArrayList<NativeOwnerProbe.Actor>();
        Class<?> teams = null;
        try {
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            var service = InstanceService.require(server);
            require(server.getPlayerList().getPlayerCount() == 0 && service.runs().isEmpty(), "No real players or active runs may be present");
            for (int i = 0; i < 2; i++) {
                var actor = NativeOwnerProbe.prepareActor(server, "dg_profile_" + i); actors.add(actor); server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
            }
            var provider = service.profiles(); var owner = actors.get(0).player(); var member = actors.get(1).player();
            report.put("actors", actors.stream().map(a -> a.player().getUUID().toString()).toList());
            var nativeData = Class.forName("cn.blockforge.generated.mod1cab0b39.PlayerData");
            var professions = Class.forName("cn.blockforge.generated.mod1cab0b39.Professions");
            var social = Class.forName("cn.blockforge.generated.mod1cab0b39.SocialSystem");
            for (var actor : actors) {
                var player = actor.player(); var profile = provider.profile(player.getUUID());
                report.put(player.getGameProfile().getName(), provider.profileTag(player.getUUID()).toString());
                require(profile.level().known() && profile.downed().known(), "Online SAO level/downed queries must be known");
                require(profile.level().value().equals(nativeData.getMethod("level", Player.class).invoke(null, player)), "Adapter level matches the current native owner");
                int role = (Integer) professions.getMethod("role", ServerPlayer.class).invoke(null, player);
                boolean valid = (Boolean) professions.getMethod("valid", int.class).invoke(null, role);
                require(valid ? profile.profession().known() && profile.profession().value() == role : profile.profession().status() == Query.Status.UNSUPPORTED, "Adapter preserves the native unchosen/invalid role instead of inventing a profession");
                require(profile.downed().value().equals(social.getMethod("downed", Player.class).invoke(null, player)) && !profile.downed().value(), "Fresh normal actor has the native non-downed state");
            }
            UUID offline = UUID.randomUUID();
            require(provider.profile(offline).level().status() == Query.Status.UNAVAILABLE && provider.downed(offline).status() == Query.Status.UNAVAILABLE && provider.party(offline).status() == Query.Status.UNAVAILABLE, "Offline actors must remain unavailable");
            teams = Class.forName("com.sao.saomenu.party.SAOTeamManager");
            teams.getMethod("handleInvite", MinecraftServer.class, ServerPlayer.class, String.class).invoke(null, server, owner, member.getGameProfile().getName());
            teams.getMethod("handleInviteResponse", MinecraftServer.class, ServerPlayer.class, boolean.class).invoke(null, server, member, true);
            var a = provider.party(owner.getUUID()); var b = provider.party(member.getUUID());
            require(a.known() && b.known() && !a.value().socialId().isEmpty() && a.value().socialId().equals(b.value().socialId()), "Native invite/accept must yield one shared SAO social identity");
            require(new HashSet<>(a.value().onlineMembers()).equals(Set.of(owner.getUUID(), member.getUUID())) && a.value().unresolvedMembers() == 0, "Adapter reports the actual two online party members");
            require(!a.value().leaderKnown(), "Adapter must not fabricate leader authority");
            report.put("native_party", a.value()); report.put("offline_unavailable", true); report.put("native_profiles_match", true); report.put("passed", true);
        } catch (Throwable error) { report.put("passed", false); report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Profile-Probe").error("SAODG_PROFILE_PARTY_FAILED", error); }
        finally {
            for (int i = actors.size() - 1; i >= 0; i--) {
                var actor = actors.get(i);
                try {
                    if (teams != null) { teams.getMethod("clearPending", UUID.class).invoke(null, actor.player().getUUID()); teams.getMethod("handleLeave", MinecraftServer.class, ServerPlayer.class).invoke(null, server, actor.player()); }
                } catch (Throwable error) { report.put("passed", false); report.put("party_cleanup_error", error.toString()); }
                try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
                catch (Throwable error) { report.put("passed", false); report.put("actor_cleanup_error", error.toString()); }
                finally { actor.channel().finishAndReleaseAll(); }
            }
            try { var file = Path.of("profile-party-probe-" + UUID.randomUUID() + ".json"); Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW); LoggerFactory.getLogger("SAODG-Profile-Probe").info("SAODG_PROFILE_PARTY_RESULT {} {}", file, report); }
            catch (Exception error) { LoggerFactory.getLogger("SAODG-Profile-Probe").error("Private profile report write failed", error); }
        }
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
