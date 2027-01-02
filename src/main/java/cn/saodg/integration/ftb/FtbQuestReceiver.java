package cn.saodg.integration.ftb;

import cn.saodg.api.AdmissionPolicy;
import cn.saodg.api.ConfirmedFactSink;
import cn.saodg.api.QuestAudienceProvider;
import cn.saodg.domain.reward.ConfirmedFact;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.ShardedNbtStore;
import cn.saodg.infrastructure.persistence.RewardCodec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Optional FTB 2001 boundary. Durable fact set -> monotonic target states, never addProgress. */
public final class FtbQuestReceiver implements ConfirmedFactSink, QuestAudienceProvider {
    private final MinecraftServer server;
    private final Runnable binding;
    private final ShardedNbtStore journal;
    private final LinkedHashMap<UUID, CompoundTag> received = new LinkedHashMap<>();
    private final String dungeon;
    private final String chapter;
    private final Map<String, String> taskIds;
    private final List<String> requiredTasks;
    private final boolean personalOnlyForUnknownAudience;
    private final String routeHash;
    private final Class<?> serverFileClass;
    private final Class<?> baseFileClass;
    private final Class<?> teamDataClass;
    private final Class<?> taskClass;
    private final Class<?> customTaskClass;
    private final Class<?> questClass;
    private final Class<?> objectClass;
    private final Class<?> snbtClass;
    private final Class<?> teamsApiClass;
    private final Class<?> teamsApiInterface;
    private final Class<?> teamManagerClass;
    private final Class<?> teamClass;
    private boolean healthy = true;

    public static FtbQuestReceiver create(MinecraftServer server, String json, Runnable binding) throws Exception {
        Objects.requireNonNull(binding).run();
        JsonObject config = JsonParser.parseString(json).getAsJsonObject();
        if (config.get("schema_version").getAsInt() != 1 || !config.get("enabled").getAsBoolean()) { return null; }
        return new FtbQuestReceiver(server, config, binding);
    }
    private FtbQuestReceiver(MinecraftServer server, JsonObject config, Runnable binding) throws Exception {
        this.binding = binding;
        this.server = server; this.dungeon = config.get("dungeon").getAsString(); this.chapter = id(config.get("chapter").getAsString());
        Map<String, String> tasks = new LinkedHashMap<>();
        for (String key : List.of("trial_first", "standard_first", "s_plus", "ten_clears")) { tasks.put(key, id(config.getAsJsonObject("tasks").get(key).getAsString())); }
        if (new HashSet<>(tasks.values()).size() != 4) { throw new IllegalArgumentException("duplicate dungeon quest task IDs"); }
        taskIds = Map.copyOf(tasks); List<String> requirements = new ArrayList<>();
        routeHash = RewardPayload.sha256(dungeon + "|" + chapter + "|" + new TreeMap<>(tasks));
        config.getAsJsonArray("required_tasks").forEach(value -> requirements.add(id(value.getAsString()))); requiredTasks = List.copyOf(requirements);
        personalOnlyForUnknownAudience = config.has("unknown_audience") && config.get("unknown_audience").getAsString().equals("personal_only");
        ClassLoader loader = getClass().getClassLoader();
        serverFileClass = Class.forName("dev.ftb.mods.ftbquests.quest.ServerQuestFile", false, loader);
        baseFileClass = Class.forName("dev.ftb.mods.ftbquests.quest.BaseQuestFile", false, loader);
        teamDataClass = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData", false, loader);
        taskClass = Class.forName("dev.ftb.mods.ftbquests.quest.task.Task", false, loader);
        customTaskClass = Class.forName("dev.ftb.mods.ftbquests.quest.task.CustomTask", false, loader);
        questClass = Class.forName("dev.ftb.mods.ftbquests.quest.Quest", false, loader);
        objectClass = Class.forName("dev.ftb.mods.ftbquests.quest.QuestObjectBase", false, loader);
        snbtClass = Class.forName("dev.ftb.mods.ftblibrary.snbt.SNBT", false, loader);
        teamsApiClass = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI", false, loader);
        teamsApiInterface = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI$API", false, loader);
        teamManagerClass = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager", false, loader);
        teamClass = Class.forName("dev.ftb.mods.ftbteams.api.Team", false, loader);
        requireTasks(); // Refuse to wire an unrelated/absent chapter.
        Object api = teamsApiClass.getMethod("api").invoke(null);
        if (!(boolean) teamsApiInterface.getMethod("isManagerLoaded").invoke(api)) { throw new IllegalStateException("FTB team manager not ready"); }
        Path path = server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/quest_facts.nbt"); journal = new ShardedNbtStore(path, true);
        CompoundTag stored = journal.load();
        if (stored == null && (Files.exists(path.resolveSibling(path.getFileName() + ".tmp")) || Files.exists(path.resolveSibling(path.getFileName() + ".previous")) || Files.exists(path.resolveSibling("quest_facts-shards")))) { throw new IOException("quest fact temporary journal exists; preserved"); }
        if (stored != null) {
            if (stored.getInt("schema") != 1 || !stored.getString("route_hash").equals(routeHash)) { throw new IOException("unknown quest fact schema or changed route; explicit migration required"); }
            RewardCodec.requireList(stored, "received");
            for (Tag value : stored.getList("received", Tag.TAG_COMPOUND)) {
                var entry = ((CompoundTag) value).copy();
                if (!entry.hasUUID("id") || !entry.hasUUID("run") || !entry.hasUUID("player") || !entry.getString("payload_hash").equals(fingerprint(entry))
                        || received.put(entry.getUUID("id"), entry) != null) { throw new IOException("corrupt quest fact receipt"); }
            }
        }
        checkpoint();
    }
    private static String id(String value) {
        if (!value.matches("[0-9A-Fa-f]{16}")) { throw new IllegalArgumentException("quest ID must be 16 hex characters"); } return value.toUpperCase(Locale.ROOT);
    }
    private Object file() throws Exception {
        Object file = serverFileClass.getField("INSTANCE").get(null);
        if (file == null || serverFileClass.getField("server").get(file) != server || (boolean) serverFileClass.getMethod("isLoading").invoke(file)) {
            throw new IllegalStateException("FTB quest file not ready for this server");
        }
        return file;
    }
    private Object task(Object file, String id) throws Exception {
        long number = ((Number) baseFileClass.getMethod("getID", Object.class).invoke(file, id)).longValue();
        Object task = baseFileClass.getMethod("getTask", long.class).invoke(file, number);
        if (task == null) { throw new IllegalStateException("missing configured FTB task: " + id); } return task;
    }
    private Map<String, Object> requireTasks() throws Exception {
        Object file = file(); long chapterId = ((Number) baseFileClass.getMethod("getID", Object.class).invoke(file, chapter)).longValue();
        Map<String, Object> result = new LinkedHashMap<>();
        for (var entry : taskIds.entrySet()) {
            Object task = task(file, entry.getValue()); Object quest = taskClass.getMethod("getQuest").invoke(task);
            Object parent = questClass.getMethod("getChapter").invoke(quest);
            long parentId = ((Number) objectClass.getMethod("getId").invoke(parent)).longValue();
            Collection<?> rewards = (Collection<?>) questClass.getMethod("getRewards").invoke(quest);
            long maximum = ((Number) taskClass.getMethod("getMaxProgress").invoke(task)).longValue();
            if (!customTaskClass.isInstance(task) || parentId != chapterId || maximum != 1 || !rewards.isEmpty()) {
                throw new IllegalStateException("dungeon task must belong to its own non-paying custom chapter: " + entry.getValue());
            }
            result.put(entry.getKey(), task);
        }
        return result;
    }
    @Override public String team(UUID player) {
        assertThread();
        try {
            Object api = teamsApiClass.getMethod("api").invoke(null);
            if (!(boolean) teamsApiInterface.getMethod("isManagerLoaded").invoke(api)) { return ""; }
            Object manager = teamsApiInterface.getMethod("getManager").invoke(api);
            Optional<?> team = (Optional<?>) teamManagerClass.getMethod("getTeamForPlayerID", UUID.class).invoke(manager, player);
            return team.isPresent() ? ((UUID) teamClass.getMethod("getId").invoke(team.get())).toString() : "";
        } catch (ReflectiveOperationException | RuntimeException error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG FTB team lookup failed for player {}", player, error);
            return "";
        }
    }
    @Override public String route() { assertThread(); return routeHash; }
    public boolean checkAdmission(AdmissionPolicy.Request request) {
        assertThread();
        try {
            Object file = file();
            for (UUID player : request.members()) {
                String audience = team(player); if (audience.isEmpty()) { return false; }
                Object data = baseFileClass.getMethod("getNullableTeamData", UUID.class).invoke(file, UUID.fromString(audience));
                if (data == null) { return false; }
                for (String required : requiredTasks) {
                    Object task = task(file, required);
                    long progress = ((Number) teamDataClass.getMethod("getProgress", taskClass).invoke(data, task)).longValue();
                    long maximum = ((Number) taskClass.getMethod("getMaxProgress").invoke(task)).longValue(); if (progress < maximum) { return false; }
                }
            }
            return true;
        } catch (Exception error) {
            cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG FTB quest admission check failed", error);
            return false;
        }
    }
    @Override public boolean deliver(ConfirmedFact fact) throws Exception { return acceptFact(fact); }
    public boolean acceptFact(ConfirmedFact fact) throws Exception {
        assertThread(); if (!healthy) { return false; }
        if (!fact.type().equals("saodg:run_completed") && !fact.type().equals("saodg:reward_committed")) { return false; }
        if (fact.type().equals("saodg:run_completed") && !dungeon.equals(fact.data().get("dungeon"))) { return false; }
        String route = fact.data().getOrDefault("ftb_route", "");
        if (!route.isEmpty() && !route.equals(routeHash)) { throw new IOException("fact belongs to a different frozen quest route"); }
        CompoundTag payload = new CompoundTag(); payload.putUUID("id", fact.id()); payload.putUUID("run", fact.runId()); payload.putUUID("player", fact.playerId()); payload.putString("type", fact.type());
        CompoundTag details = new CompoundTag(); fact.data().forEach(details::putString); payload.put("data", details);
        String hash = fingerprint(payload); CompoundTag entry = received.get(fact.id());
        if (entry != null && !entry.getString("payload_hash").equals(hash)) { throw new IOException("quest fact ID reused with a different payload"); }
        if (entry == null) {
            entry = payload.copy(); entry.putString("payload_hash", hash); entry.putBoolean("projection_confirmed", false);
            received.put(fact.id(), entry); checkpoint(); // Receiver intent precedes FTB updates.
        }
        if (fact.type().equals("saodg:reward_committed") || !"true".equals(fact.data().get("eligible"))) {
            entry = entry.copy(); entry.putBoolean("projection_confirmed", true); received.put(fact.id(), entry); checkpoint(); return true;
        }
        String audience = fact.data().getOrDefault("ftb_team", "");
        if (audience.isEmpty() || route.isEmpty()) {
            if (!personalOnlyForUnknownAudience) { return false; }
            entry = entry.copy(); entry.putString("projection_note", "personal_only_unknown_completion_audience"); entry.putBoolean("projection_confirmed", true); received.put(fact.id(), entry); checkpoint(); return true;
        }
        UUID frozenTeam = UUID.fromString(audience); project(frozenTeam);
        entry = entry.copy(); entry.putBoolean("projection_confirmed", true); received.put(fact.id(), entry); checkpoint(); return true;
    }
    private void project(UUID team) throws Exception {
        Object file = file(); Object data = baseFileClass.getMethod("getNullableTeamData", UUID.class).invoke(file, team);
        if (data == null) { throw new IllegalStateException("frozen FTB team no longer exists; refusing reassignment"); }
        Set<UUID> runs = new HashSet<>(); boolean trial = false, standard = false, rank = false;
        for (CompoundTag entry : received.values()) {
            if (!entry.getString("type").equals("saodg:run_completed")) { continue; }
            var details = entry.getCompound("data");
            if (!details.getString("ftb_team").equals(team.toString()) || !details.getString("ftb_route").equals(routeHash)
                    || !details.getString("dungeon").equals(dungeon) || !details.getString("eligible").equals("true")) { continue; }
            runs.add(entry.getUUID("run")); trial |= details.getString("difficulty").equals("trial");
            standard |= details.getString("difficulty").equals("standard") || details.getString("difficulty").equals("elite");
            rank |= Integer.parseInt(details.getString("score")) >= 290;
        }
        Map<String, Boolean> targets = Map.of("trial_first", trial, "standard_first", standard, "s_plus", rank, "ten_clears", runs.size() >= 10);
        Method get = teamDataClass.getMethod("getProgress", taskClass), set = teamDataClass.getMethod("setProgress", taskClass, long.class);
        for (var target : requireTasks().entrySet()) {
            long current = ((Number) get.invoke(data, target.getValue())).longValue();
            if (current < 0 || current > 1) { throw new IOException("invalid dungeon task progress preserved"); }
            if (targets.get(target.getKey()) && current == 0) { set.invoke(data, target.getValue(), 1L); }
        }
        CompoundTag expected = (CompoundTag) teamDataClass.getMethod("serializeNBT").invoke(data);
        teamDataClass.getMethod("markDirty").invoke(data); teamDataClass.getMethod("saveIfChanged").invoke(data);
        LevelResource resource = (LevelResource) serverFileClass.getField("FTBQUESTS_DATA").get(null);
        Path path = server.getWorldPath(resource).resolve(team + ".snbt");
        if (!Files.isRegularFile(path) || Files.size(path) > 32L * 1024 * 1024) { throw new IOException("FTB team save unconfirmed"); }
        Object disk = snbtClass.getMethod("tryRead", Path.class).invoke(null, path);
        if (!(disk instanceof CompoundTag actual) || !expected.equals(actual)) { throw new IOException("FTB team file read-back did not confirm projected state"); }
    }
    public CompoundTag personalSummary(UUID player) {
        assertThread(); Set<UUID> runs = new HashSet<>(); int best = 0;
        for (CompoundTag entry : received.values()) {
            if (!entry.getUUID("player").equals(player) || !entry.getString("type").equals("saodg:run_completed")) { continue; }
            var data = entry.getCompound("data"); if (!data.getString("eligible").equals("true")) { continue; }
            runs.add(entry.getUUID("run")); best = Math.max(best, Integer.parseInt(data.getString("score")));
        }
        CompoundTag result = new CompoundTag(); result.putInt("confirmed_clears", runs.size()); result.putInt("best_score", best); return result;
    }
    private void checkpoint() throws IOException {
        if (!healthy) { throw new IOException("quest fact journal frozen"); }
        CompoundTag root = new CompoundTag(); root.putInt("schema", 1); root.putString("route_hash", routeHash); ListTag entries = new ListTag(); received.values().forEach(entries::add); root.put("received", entries);
        try { journal.save(root); } catch (IOException error) { healthy = false; throw error; }
    }
    private static String fingerprint(CompoundTag entry) throws IOException {
        if (!entry.hasUUID("id") || !entry.hasUUID("run") || !entry.hasUUID("player") || !entry.contains("data", Tag.TAG_COMPOUND)) { throw new IOException("invalid quest fact payload"); }
        CompoundTag payload = new CompoundTag(); payload.putUUID("id", entry.getUUID("id")); payload.putUUID("run", entry.getUUID("run")); payload.putUUID("player", entry.getUUID("player"));
        payload.putString("type", entry.getString("type")); payload.put("data", entry.getCompound("data").copy());
        var data = payload.getCompound("data");
        for (String key : data.getAllKeys()) { if (!data.contains(key, Tag.TAG_STRING)) { throw new IOException("invalid quest fact attribute"); } }
        if (payload.getString("type").equals("saodg:run_completed")) {
            try {
                int score = Integer.parseInt(data.getString("score"));
                if (score < 0 || score > 300 || !Set.of("true", "false").contains(data.getString("eligible"))) { throw new IOException("invalid quest result"); }
                if (!data.getString("ftb_team").isEmpty()) { UUID.fromString(data.getString("ftb_team")); }
            } catch (RuntimeException error) { throw new IOException("invalid quest result payload", error); }
        } else if (!payload.getString("type").equals("saodg:reward_committed")) { throw new IOException("unsupported quest fact type"); }
        return RewardPayload.sha256(RewardCodec.canonical(payload));
    }
    private void assertThread() {
        binding.run();
        if (!server.isSameThread()) { throw new IllegalStateException("quest receiver is server-thread only"); }
    }
}
