package cn.saodg.integration.sao;

import cn.saodg.api.Query;
import com.google.gson.JsonParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.fml.loading.FMLPaths;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Read-only FTB team quest completions. Never substitutes location, SAO XP, or reward claim flags. */
public final class SaoFloorProgress {
    private static Map<Integer, String> mapping;
    private static long mappingStamp = Long.MIN_VALUE;
    private static synchronized Map<Integer, String> mapping() throws Exception {
        Path pack = FMLPaths.GAMEDIR.get().resolve("kubejs/config/sao_growth_and_weapons.json");
        long stamp = Files.exists(pack) ? Files.getLastModifiedTime(pack).toMillis() : -1;
        if (mapping != null && stamp == mappingStamp) { return mapping; }
        String json;
        if (stamp >= 0) { json = Files.readString(pack, StandardCharsets.UTF_8); }
        else {
            try (var stream = SaoFloorProgress.class.getResourceAsStream("/saodg/sao_floor_quests.json")) {
                if (stream == null) { throw new IllegalStateException("missing floor mapping"); }
                json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        var next = new HashMap<Integer, String>();
        for (var entry : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("clearQuests")) {
            var value = entry.getAsJsonObject(); int floor = value.get("floor").getAsInt(); String id = value.get("id").getAsString();
            if (floor < 1 || floor > 100 || !id.matches("[0-9A-Fa-f]{16}") || next.putIfAbsent(floor, id) != null) {
                throw new IllegalArgumentException("invalid SAO floor mapping");
            }
        }
        if (next.isEmpty()) { throw new IllegalArgumentException("empty SAO floor mapping"); }
        mapping = Map.copyOf(next); mappingStamp = stamp; return mapping;
    }
    public static Query<Boolean> cleared(ServerPlayer player, int floor) {
        if (floor == 0) { return Query.known(true); }
        if (!player.server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        try {
            var floors = mapping();
            if (!floors.containsKey(floor)) { throw new IllegalStateException("unmapped SAO floor"); }
            Class<?> fileType = Class.forName("dev.ftb.mods.ftbquests.quest.ServerQuestFile");
            Class<?> base = Class.forName("dev.ftb.mods.ftbquests.quest.BaseQuestFile");
            Class<?> teamType = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData");
            Class<?> object = Class.forName("dev.ftb.mods.ftbquests.quest.QuestObject");
            Object file = fileType.getField("INSTANCE").get(null);
            Object team = teamType.getMethod("get", Player.class).invoke(null, player);
            if (file == null || team == null) { throw new IllegalStateException("missing SAO quest file/team"); }
            for (int candidate : floors.keySet().stream().filter(value -> value >= floor).sorted(java.util.Comparator.reverseOrder()).toList()) {
                long questId = ((Number) base.getMethod("getID", Object.class).invoke(file, floors.get(candidate))).longValue();
                Object quest = base.getMethod("getQuest", long.class).invoke(file, questId);
                if (quest == null) { throw new IllegalStateException("missing SAO floor quest"); }
                if ((Boolean) teamType.getMethod("isCompleted", object).invoke(team, quest)) { return Query.known(true); }
            }
            return Query.known(false);
        } catch (Exception | LinkageError error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG SAO floor {} progress lookup unavailable for player {}", floor, player.getUUID(), error);
            return Query.unknown(Query.Status.UNAVAILABLE, "saodg.progression.floor_unavailable");
        }
    }
    private SaoFloorProgress() {}
}
