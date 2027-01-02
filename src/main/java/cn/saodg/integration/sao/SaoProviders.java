package cn.saodg.integration.sao;

import cn.saodg.api.*;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;

import java.lang.reflect.Method;
import java.util.*;

/** Read-only r234 boundary. Detection is not a compatibility or multiplayer acceptance claim. */
public final class SaoProviders implements PlayerProfileProvider, PartyProvider {
    private final MinecraftServer server;
    private Method level;
    private Method profession;
    private Method validProfession;
    private Method downed;
    private Method party;
    private String[] names = new String[0];
    private boolean detected;
    private int downedWindow = 2400;
    private final Map<String, String> health = new LinkedHashMap<>();
    private final Set<String> warned = new HashSet<>();

    public SaoProviders(MinecraftServer server) {
        this.server = server;
        level = method("cn.blockforge.generated.mod1cab0b39.PlayerData", "level", Player.class);
        profession = method("cn.blockforge.generated.mod1cab0b39.Professions", "role", ServerPlayer.class);
        validProfession = method("cn.blockforge.generated.mod1cab0b39.Professions", "valid", int.class);
        downed = method("cn.blockforge.generated.mod1cab0b39.SocialSystem", "downed", Player.class);
        party = method("com.sao.saomenu.party.SAOTeamManager", "teamOf", MinecraftServer.class, ServerPlayer.class);
        try {
            Class<?> type = Class.forName("cn.blockforge.generated.mod1cab0b39.Professions", false, getClass().getClassLoader());
            names = ((String[]) type.getField("NAMES").get(null)).clone();
            Class<?> social = Class.forName("cn.blockforge.generated.mod1cab0b39.SocialSystem", false, getClass().getClassLoader());
            int ticks = social.getField("DOWNED_TICKS").getInt(null); if (ticks > 0 && ticks <= 72000) { downedWindow = ticks; }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Optional labels never fabricate a role. */ }
    }
    private Method method(String type, String name, Class<?>... parameters) {
        try {
            Class<?> owner = Class.forName(type, false, getClass().getClassLoader()); detected = true;
            Method result = owner.getMethod(name, parameters); health.put(name, "DETECTED_UNVERIFIED"); return result;
        } catch (ClassNotFoundException error) { health.put(name, "UNAVAILABLE"); }
        catch (ReflectiveOperationException | LinkageError error) { detected = true; health.put(name, "UNSUPPORTED"); }
        return null;
    }
    public boolean detected() { return detected; }
    public int downedWindow() { return downedWindow; }
    public Map<String, String> health() {
        // A detected class is not proof that the return hook has executed.
        var result = new LinkedHashMap<>(health); result.put("rescue", detected ? SaoRescueHooks.health(server) : "UNAVAILABLE");
        result.put("moonlight-drops", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.MoonlightCrystalDrops"));
        result.put("story-floor-access", SaoHookStatus.binary(StoryFloorAccess.TARGET));
        result.put("profession-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.Professions"));
        result.put("profession-support", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.ProfessionExpansion"));
        result.put("profession-balanced-healing", SaoHookStatus.binary("sao_gameplay_fixes:ProfessionExpansionHealing"));
        result.put("combat-balanced-damage", SaoHookStatus.binary("sao_gameplay_fixes:CombatDamage"));
        result.put("profession-balanced-damage", SaoHookStatus.binary("sao_gameplay_fixes:ProfessionDamage"));
        result.put("profession-totem-record", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.ProfessionExpansion$Totem"));
        result.put("breath-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.BreathArts"));
        result.put("breath-movement", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.BreathMoves"));
        result.put("sword-combat", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.Combat"));
        result.put("blade-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.BladeArts"));
        result.put("blue-rose-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.BlueRoseArts"));
        result.put("void-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.VoidArts"));
        result.put("elemental-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.ElementalArts"));
        result.put("weapon-presentation", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.WeaponPresentation"));
        result.put("native-status-reader", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SaoEvents"));
        result.put("kube-status-reader", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.KubeJsCompat"));
        result.put("ice-bow-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.IceBowArts"));
        result.put("ice-cast-record", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.IceBowArts$Cast"));
        result.put("ice-trail-record", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.IceBowArts$Trail"));
        result.put("projectile-fx-routing", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SaoNetwork"));
        result.put("epic-acg-effects", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.EpicACGWeaponSkills"));
        result.put("skill-observation", SaoSkillHooks.health(server)); return Map.copyOf(result);
    }
    private <T> Query<T> invoke(String key, Method method, Class<T> expected, Object... args) {
        if (!server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        if (method == null) { return Query.unknown(detected ? Query.Status.UNSUPPORTED : Query.Status.UNAVAILABLE, "saodg.integration.missing"); }
        try {
            Object value = method.invoke(null, args);
            if (!expected.isInstance(value)) { return Query.unknown(Query.Status.UNSUPPORTED, "saodg.integration.wrong_type"); }
            return Query.known(expected.cast(value));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (warned.add(key)) { Saodg.LOGGER.error("SAODG SAO query failed: {}", key, error); }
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
        var knownLevel = invoke("level", level, Integer.class, player);
        if (knownLevel.known() && knownLevel.value() < 1) { knownLevel = Query.unknown(Query.Status.ERROR, "saodg.integration.invalid_level"); }
        var knownProfession = invoke("role", profession, Integer.class, player);
        if (knownProfession.known()) {
            var valid = invoke("valid", validProfession, Boolean.class, knownProfession.value());
            if (!valid.known() || !valid.value()) { knownProfession = Query.unknown(Query.Status.UNSUPPORTED, "saodg.integration.unknown_role"); }
        }
        Query<String> name = knownProfession.known() && knownProfession.value() >= 0 && knownProfession.value() < names.length
                ? Query.known(names[knownProfession.value()]) : Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.unknown_role");
        return new Profile(id, knownLevel, knownProfession, name, downed(id));
    }
    @Override public Query<Boolean> downed(UUID id) {
        if (!server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) { return Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.offline"); }
        if (!detected) { return Query.known(false); } // Explicit vanilla mode, not a guessed SAO state.
        return invoke("downed", downed, Boolean.class, player);
    }
    @Override public Query<Party> party(UUID id) {
        if (!server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) { return Query.unknown(Query.Status.UNAVAILABLE, "saodg.integration.offline"); }
        if (party == null) { return Query.unknown(detected ? Query.Status.UNSUPPORTED : Query.Status.UNAVAILABLE, "saodg.integration.missing"); }
        if (!server.isSameThread()) { return Query.unknown(Query.Status.ERROR, "saodg.integration.server_thread"); }
        try {
            Object value = party.invoke(null, server, player);
            if (value == null) { return Query.known(new Party("", List.of(id), 0, false)); }
            if (!(value instanceof PlayerTeam team)) { return Query.unknown(Query.Status.UNSUPPORTED, "saodg.integration.wrong_type"); }
            List<UUID> online = new ArrayList<>(); int unresolved = 0;
            for (String member : team.getPlayers()) {
                ServerPlayer candidate = server.getPlayerList().getPlayerByName(member);
                if (candidate == null) { unresolved++; } else { online.add(candidate.getUUID()); }
            }
            return Query.known(new Party(team.getName(), online, unresolved, false));
        } catch (ReflectiveOperationException | RuntimeException error) {
            cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG SAO party query failed for player {}", id, error);
            return Query.unknown(Query.Status.ERROR, "saodg.integration.query_failed");
        }
    }
    public CompoundTag profileTag(UUID id) {
        Profile value = profile(id); CompoundTag tag = new CompoundTag(); tag.putString("level_status", value.level().status().name());
        tag.putString("role_status", value.profession().status().name()); tag.putString("downed_status", value.downed().status().name());
        if (value.level().known()) { tag.putInt("level", value.level().value()); }
        if (value.profession().known()) { tag.putInt("role", value.profession().value()); }
        if (value.professionName().known()) { tag.putString("role_name", value.professionName().value()); }
        if (value.downed().known()) { tag.putBoolean("downed", value.downed().value()); }
        return tag;
    }
}
