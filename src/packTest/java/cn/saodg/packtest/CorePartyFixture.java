package cn.saodg.packtest;

import cn.saodg.integration.sao.SaoCoreApiBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.PlayerTeam;

import java.util.List;

/** Fixtures seed the scoreboard backing Core's read API directly. Core has no party mutation API. */
final class CorePartyFixture {
    static PlayerTeam create(MinecraftServer server, List<NativeOwnerProbe.Actor> actors) {
        var captain = actors.get(0).player();
        var scoreboard = server.getScoreboard();
        for (var actor : actors) {
            if (scoreboard.getPlayersTeam(actor.player().getScoreboardName()) != null) {
                throw new IllegalStateException("Disposable fixture player already has a scoreboard team");
            }
        }
        var team = scoreboard.addPlayerTeam("saomenu_" + captain.getUUID());
        team.setAllowFriendlyFire(false);
        for (var actor : actors) {
            scoreboard.addPlayerToTeam(actor.player().getScoreboardName(), team);
        }
        if (!SaoCoreApiBridge.partyId(captain).filter(team.getName()::equals).isPresent()) {
            scoreboard.removePlayerTeam(team);
            throw new IllegalStateException("Core did not resolve the fixture scoreboard team");
        }
        return team;
    }

    static void remove(MinecraftServer server, PlayerTeam team) {
        if (team != null && server.getScoreboard().getPlayerTeam(team.getName()) == team) {
            server.getScoreboard().removePlayerTeam(team);
        }
    }

    private CorePartyFixture() {}
}
