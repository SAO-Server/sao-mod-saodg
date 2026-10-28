package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.reward.ConfirmedFact;
import cn.saodg.integration.ftb.FtbQuestReceiver;
import cn.saodg.integration.kubejs.BridgeRegistry;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Opt-in actual FTB party/task/file fixture. It never invokes economic rewards or dungeon entry. */
final class FtbBridgeProbe {
    private static final Map<String, String> TASKS = Map.of("trial_first", "4294D92082D48F61", "standard_first", "06EE75D48335E57B", "s_plus", "539FCDB6016EED64", "ten_clears", "0B8D11A5AE6388A8");
    private int ticks; private boolean done;
    FtbBridgeProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || done || !Boolean.getBoolean("saodg.packFtbAcceptance") && System.getProperty("saodg.packFtbRecoveryCheckpoint") == null) { return; }
        if (++ticks < 40) { return; } done = true; run(event.getServer());
    }
    private void run(MinecraftServer server) {
        var root = Path.of("").toAbsolutePath().normalize();
        require(root.getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private fixture directory mismatch");
        var log = LoggerFactory.getLogger("SAODG-Pack-FTB-Acceptance");
        Map<String, Object> report = new LinkedHashMap<>(); List<NativeOwnerProbe.Actor> actors = new ArrayList<>();
        try {
            require(server.getPlayerList().getPlayerCount() == 0 && InstanceService.require(server).runs().isEmpty(), "Private FTB probe requires no real players or active runs");
            report.put("stage", "ftb_registration"); report.put("bridge_health", BridgeRegistry.health(server));
            require(BridgeRegistry.factsReady(server), "Real Rhino fact bridge must be ready");
            var receiver = receiver(server); var recovery = System.getProperty("saodg.packFtbRecoveryCheckpoint");
            if (recovery != null) {
                Path checkpoint = root.resolve(recovery).normalize(); require(checkpoint.getParent().equals(root), "Recovery checkpoint must stay in the private directory");
                JsonObject saved = JsonParser.parseString(Files.readString(checkpoint)).getAsJsonObject(); require(saved.get("passed").getAsBoolean(), "Cannot recover an unsuccessful fixture");
                UUID player = UUID.fromString(saved.get("actor").getAsString()), team = UUID.fromString(saved.get("frozen_team").getAsString());
                var fact = fact(UUID.fromString(saved.get("first_fact").getAsString()), UUID.fromString(saved.get("first_run").getAsString()), player, team.toString(), saved.get("route").getAsString(), "trial", 295, true);
                for (int repeat = 0; repeat < 10; repeat++) { require(BridgeRegistry.deliver(server, fact), "Restart replay must be acknowledged"); }
                require(receiver.personalSummary(player).getInt("confirmed_clears") == 11, "Persisted personal unique runs survive restart and ten replays");
                require(progress(team).values().stream().allMatch(value -> value == 1L), "Actual persisted frozen team task targets survive restart");
                report.put("checkpoint", checkpoint.getFileName().toString()); report.put("actor", player.toString()); report.put("frozen_team", team.toString()); report.put("restart_replay_deduplicated", true);
            } else {
                for (int index = 0; index < 2; index++) {
                    var actor = NativeOwnerProbe.prepareActor(server, "dg_ftb_probe_" + index); actors.add(actor); server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
                }
                var owner = actors.get(0).player(); var member = actors.get(1).player(); report.put("actor", owner.getUUID().toString()); report.put("member", member.getUUID().toString());
                report.put("stage", "native_party"); Object party = createParty(owner); UUID team = teamId(party);
                party.getClass().getMethod("invite", ServerPlayer.class, Collection.class).invoke(party, owner, List.of(member.getGameProfile()));
                party.getClass().getMethod("join", ServerPlayer.class).invoke(party, member);
                var context = BridgeRegistry.factContext(server, owner.getUUID()); require(context.equals(BridgeRegistry.factContext(server, member.getUUID())), "Two actual party members share the frozen audience");
                require(team.toString().equals(context.get("ftb_team")), "Frozen context must identify the actual native party");
                String route = context.get("ftb_route"); report.put("frozen_team", team.toString()); report.put("route", route);
                require(progress(team).values().stream().allMatch(value -> value == 0L), "Private new party starts with no dungeon task progress");
                report.put("stage", "fact_projection"); UUID firstRun = UUID.randomUUID(), firstFact = UUID.randomUUID();
                var first = fact(firstFact, firstRun, owner.getUUID(), team.toString(), route, "trial", 295, true);
                require(BridgeRegistry.deliver(server, first), "Actual Rhino/FTB first delivery must acknowledge durable projection");
                for (int repeat = 0; repeat < 10; repeat++) { require(BridgeRegistry.deliver(server, first), "Repeated fact must acknowledge without increasing progress"); }
                require(BridgeRegistry.deliver(server, fact(UUID.randomUUID(), firstRun, member.getUUID(), team.toString(), route, "trial", 295, true)), "Second member same run is accepted without creating a second team clear");
                require(progress(team).get("ten_clears") == 0L && receiver.personalSummary(owner.getUUID()).getInt("confirmed_clears") == 1, "Same fact and same run cannot satisfy ten clears");
                for (int clear = 1; clear < 10; clear++) { require(BridgeRegistry.deliver(server, fact(UUID.randomUUID(), UUID.randomUUID(), owner.getUUID(), team.toString(), route, clear == 1 ? "standard" : "trial", 275, true)), "Distinct run must project"); }
                require(progress(team).values().stream().allMatch(value -> value == 1L), "Ten unique runs satisfy exactly the four non-paying task targets");
                require(BridgeRegistry.deliver(server, fact(UUID.randomUUID(), UUID.randomUUID(), owner.getUUID(), team.toString(), route, "trial", 300, false)), "Ineligible personal result is acknowledged without granting completion");
                require(receiver.personalSummary(owner.getUUID()).getInt("confirmed_clears") == 10, "Ineligible facts cannot count as qualified clears");
                var conflicting = fact(firstFact, firstRun, owner.getUUID(), team.toString(), route, "trial", 294, true);
                boolean rejected = false; try { BridgeRegistry.deliver(server, conflicting); } catch (Exception expected) { rejected = true; }
                require(rejected, "Same fact ID with another payload must be rejected");
                report.put("stage", "frozen_team_after_switch");
                party.getClass().getMethod("transferOwnership", net.minecraft.commands.CommandSourceStack.class, com.mojang.authlib.GameProfile.class).invoke(party, server.createCommandSourceStack(), member.getGameProfile());
                party.getClass().getMethod("leave", UUID.class).invoke(party, owner.getUUID());
                Object newParty = createParty(owner); UUID newTeam = teamId(newParty); require(!newTeam.equals(team), "Team switch must create a different audience");
                resetPrivateTasks(newTeam); // Only this fixture's newly-created team's four non-paying SAODG tasks.
                require(BridgeRegistry.deliver(server, fact(UUID.randomUUID(), UUID.randomUUID(), owner.getUUID(), team.toString(), route, "trial", 295, true)), "Completion uses its captured audience after a team switch");
                require(progress(newTeam).values().stream().allMatch(value -> value == 0L), "Frozen old-team facts must not update the player's new team");
                require(receiver.personalSummary(owner.getUUID()).getInt("confirmed_clears") == 11, "Qualified personal history remains independent of current party");
                report.put("first_fact", firstFact.toString()); report.put("first_run", firstRun.toString()); report.put("new_team", newTeam.toString());
                report.put("first_team_targets", progress(team)); report.put("new_team_targets", progress(newTeam)); report.put("personal_qualified_clears", 11);
                report.put("same_fact_replays", 10); report.put("same_run_two_members_deduplicated", true); report.put("conflicting_payload_rejected", true); report.put("frozen_audience_preserved", true);
            }
            report.put("passed", true); log.info("SAODG_FTB_PROBE_PASS {}", report);
        } catch (Throwable error) { report.put("passed", false); report.put("error", error.toString()); log.error("SAODG_FTB_PROBE_FAILED", error); }
        finally {
            for (var actor : actors) {
                try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
                catch (Throwable error) { report.put("passed", false); report.put("cleanup_error", error.toString()); log.error("Private FTB actor removal failed", error); }
                finally { actor.channel().finishAndReleaseAll(); }
            }
            try { var file = root.resolve("ftb-probe-" + UUID.randomUUID() + ".json"); Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW); log.info("SAODG_FTB_PROBE_RESULT {}", file.getFileName()); }
            catch (Exception error) { log.error("Private FTB report could not be saved", error); }
        }
    }
    private static Object manager() throws Exception {
        Object api = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI").getMethod("api").invoke(null);
        return Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI$API").getMethod("getManager").invoke(api);
    }
    private static Object createParty(ServerPlayer owner) throws Exception {
        var color = Class.forName("dev.ftb.mods.ftblibrary.icon.Color4I");
        return Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("createPartyTeam", ServerPlayer.class, String.class, String.class, color).invoke(manager(), owner, "SAODGProbe" + UUID.randomUUID().toString().substring(0, 8), "Private non-paying acceptance", color.getField("WHITE").get(null));
    }
    private static UUID teamId(Object team) throws Exception { return (UUID) Class.forName("dev.ftb.mods.ftbteams.api.Team").getMethod("getId").invoke(team); }
    private static Object file() throws Exception { return Class.forName("dev.ftb.mods.ftbquests.quest.ServerQuestFile").getField("INSTANCE").get(null); }
    private static Object data(UUID team) throws Exception { return Class.forName("dev.ftb.mods.ftbquests.quest.BaseQuestFile").getMethod("getNullableTeamData", UUID.class).invoke(file(), team); }
    private static Object task(String id) throws Exception {
        var base = Class.forName("dev.ftb.mods.ftbquests.quest.BaseQuestFile"); long number = ((Number) base.getMethod("getID", Object.class).invoke(file(), id)).longValue(); return base.getMethod("getTask", long.class).invoke(file(), number);
    }
    private static Map<String, Long> progress(UUID team) throws Exception {
        Map<String, Long> result = new TreeMap<>(); var type = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData"); var taskType = Class.forName("dev.ftb.mods.ftbquests.quest.task.Task"); Object data = data(team); require(data != null, "Actual team quest data must exist");
        for (var entry : TASKS.entrySet()) { result.put(entry.getKey(), ((Number) type.getMethod("getProgress", taskType).invoke(data, task(entry.getValue()))).longValue()); } return result;
    }
    private static void resetPrivateTasks(UUID team) throws Exception {
        var type = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData"); var taskType = Class.forName("dev.ftb.mods.ftbquests.quest.task.Task"); Object data = data(team);
        for (String id : TASKS.values()) { type.getMethod("resetProgress", taskType).invoke(data, task(id)); }
    }
    private static FtbQuestReceiver receiver(MinecraftServer server) throws Exception {
        var method = BridgeRegistry.class.getDeclaredMethod("state", MinecraftServer.class); method.setAccessible(true); Object state = method.invoke(null, server);
        var field = state.getClass().getDeclaredField("audience"); field.setAccessible(true); return (FtbQuestReceiver) field.get(state);
    }
    private static ConfirmedFact fact(UUID id, UUID run, UUID player, String team, String route, String difficulty, int score, boolean eligible) {
        return new ConfirmedFact(id, "saodg:run_completed", run, player, Map.of("dungeon", "saodg:ruins_01", "difficulty", difficulty, "score", Integer.toString(score), "eligible", Boolean.toString(eligible), "ftb_team", team, "ftb_route", route), false, 0);
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
