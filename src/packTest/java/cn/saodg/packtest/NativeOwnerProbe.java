package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.InstanceServiceDimension;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Opt-in native-mapped fixture. Not packaged in the SAODG runtime JAR. */
@Mod("saodg_pack_acceptance")
public final class NativeOwnerProbe {
    private static final Logger LOG = LoggerFactory.getLogger("SAODG-Pack-Acceptance");
    record Actor(ServerPlayer player, EmbeddedChannel channel, Connection connection) {}
    private Zombie observedTarget;
    private float observedAmount;
    public NativeOwnerProbe() {
        MinecraftForge.EVENT_BUS.addListener(this::started);
        new WalletOwnerProbe();
        new FtbBridgeProbe();
        new LegacyKillProbe();
        new SpawnPublicationProbe();
        new ProfilePartyProbe();
        new BindingAssetProbe();
        new LegacyWalletFenceProbe();
        new NativeExperienceProbe();
        new NativeExperiencePipelineProbe();
        new NativeExperienceRestartProbe();
        new NativeRescueProbe();
        new NativeTrialProbe();
        new NativeDualRecoveryProbe();
        new NativeDualTrialProbe();
        new NativeCrystalDropProbe();
        new NativePointsCleanupProbe();
        new NativePetRestartProbe();
    }
    private void started(ServerStartedEvent event) {
        if (!Boolean.getBoolean("saodg.packAcceptance")) { return; }
        var root = Path.of("").toAbsolutePath().normalize();
        if (!root.getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65")) { throw new IllegalStateException("Private fixture directory mismatch"); }
        event.getServer().execute(() -> run(event.getServer(), root));
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void attacked(LivingAttackEvent event) {
        if (event.getEntity() == observedTarget) { observedAmount = event.getAmount(); }
    }
    private void run(MinecraftServer server, Path root) {
        Map<String, Object> report = new LinkedHashMap<>(); Actor actor = null; Zombie target = null;
        try {
            require(server.getPlayerList().getPlayerCount() == 0, "Private behavior probe requires no real connected players");
            var runtime = InstanceService.require(server); require(runtime.runs().isEmpty(), "No instances may be active");
            report.put("stage", "native_login"); actor = prepareActor(server); var player = actor.player();
            report.put("actor", player.getUUID().toString());
            server.getPlayerList().placeNewPlayer(actor.connection(), player);
            report.put("stage", "native_self_heal");
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200); player.setHealth(50);
            var expansion = Class.forName("cn.blockforge.generated.mod1cab0b39.ProfessionExpansion");
            float max = player.getMaxHealth(), before = player.getHealth();
            merged(expansion, "sao_selfHeal").invoke(null, player, 2F);
            float expectedHeal = Math.min(max - before, Math.max(2F, max * .06F));
            report.put("self_heal", Map.of("before", before, "after", player.getHealth(), "expected_gain", expectedHeal));
            require(Math.abs(player.getHealth() - before - expectedHeal) < .02F, "Native self-heal must retain the owner's six-percent minimum");
            target = EntityType.ZOMBIE.create(server.overworld()); require(target != null, "Zombie factory unavailable");
            target.setPos(player.position().add(2, 0, 0)); target.setNoAi(true);
            require(server.overworld().addFreshEntity(target), "Native target insertion rejected");
            target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2000); target.setHealth(2000);
            observedTarget = target; MinecraftForge.EVENT_BUS.register(this); report.put("stage", "native_damage");
            var combat = Class.forName("cn.blockforge.generated.mod1cab0b39.Combat");
            var professions = Class.forName("cn.blockforge.generated.mod1cab0b39.Professions");
            var damage = player.damageSources().playerAttack(player);
            int level = (Integer) Class.forName("cn.blockforge.generated.mod1cab0b39.PlayerData").getMethod("level", net.minecraft.world.entity.player.Player.class).invoke(null, player);
            float factor = ((Number) Class.forName("local.sao.gameplay.GrowthPolicy").getDeclaredMethod("skillFactor", int.class).invoke(null, level)).floatValue();
            invokeDamage(report, "sword", merged(combat, "sao_scale"), target, damage, 5F, 5F * factor);
            var progression = Class.forName("local.sao.gameplay.ProgressionRules").getDeclaredMethod("damage", ServerPlayer.class, float.class); progression.setAccessible(true);
            float professionDamage = ((Number) progression.invoke(null, player, 5F)).floatValue();
            invokeDamage(report, "profession", merged(professions, "sao_damage"), target, damage, 5F, professionDamage);
            var dungeon = server.getLevel(InstanceServiceDimension.KEY); require(dungeon != null, "Dungeon dimension unavailable");
            var forbidden = EntityType.ZOMBIE.create(dungeon); require(forbidden != null, "Negative target unavailable"); forbidden.setHealth(10);
            for (var method : List.of(merged(combat, "sao_scale"), merged(professions, "sao_damage"))) {
                require(Boolean.FALSE.equals(method.invoke(null, forbidden, damage, 5F)) && forbidden.getHealth() == 10, "A target without membership in the dungeon cannot receive native owner damage");
            }
            var unlisted = new ServerPlayer(server, dungeon, new GameProfile(UUID.randomUUID(), "dg_unlisted"));
            unlisted.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200); unlisted.setHealth(50);
            merged(expansion, "sao_selfHeal").invoke(null, unlisted, 2F);
            require(unlisted.getHealth() == 50, "An unlisted dungeon-shaped player cannot receive native owner healing");
            report.put("unlisted_dungeon_damage_rejected", true); report.put("unlisted_dungeon_healing_rejected", true);
            report.put("passed", true); LOG.info("SAODG_NATIVE_OWNER_PROBE_PASS {}", report);
        } catch (Throwable error) {
            report.put("passed", false); report.put("error", error.toString()); LOG.error("SAODG_NATIVE_OWNER_PROBE_FAILED", error);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(this); if (target != null) { target.discard(); }
            if (actor != null) {
                try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
                catch (Throwable error) { report.put("cleanup_error", error.toString()); report.put("passed", false); LOG.error("Private actor removal failed", error); }
                finally { actor.channel().finishAndReleaseAll(); }
            }
            try {
                var file = root.resolve("native-owner-probe-" + UUID.randomUUID() + ".json");
                Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW);
                LOG.info("SAODG_NATIVE_OWNER_PROBE_RESULT {}", file.getFileName());
            }
            catch (Exception error) { LOG.error("Private behavior report could not be saved", error); }
        }
    }
    private void invokeDamage(Map<String, Object> report, String name, Method method, Zombie target, net.minecraft.world.damagesource.DamageSource damage, float base, float expected) throws Exception {
        observedAmount = Float.NaN; target.invulnerableTime = 0; float before = target.getHealth();
        Object result = method.invoke(null, target, damage, base);
        report.put(name, Map.of("expected_attack", expected, "observed_attack", Float.isFinite(observedAmount) ? Float.valueOf(observedAmount) : "not_observed", "health_before", before, "health_after", target.getHealth(), "accepted", result));
        require(Boolean.TRUE.equals(result) && target.getHealth() < before && Math.abs(observedAmount - expected) < .02F, "Native " + name + " owner scaling and actual damage must remain effective");
    }
    private static Method merged(Class<?> owner, String suffix) {
        var values = Arrays.stream(owner.getDeclaredMethods()).filter(method -> method.getName().endsWith("$" + suffix)).toList();
        require(values.size() == 1, "Expected exactly one actual merged owner method: " + suffix);
        var method = values.get(0); method.setAccessible(true); return method;
    }
    static Actor prepareActor(MinecraftServer server) throws Exception {
        return prepareActor(server, "dg_native_probe");
    }
    static Actor prepareActor(MinecraftServer server, String name) throws Exception {
        return prepareActor(server, UUID.randomUUID(), name);
    }
    static Actor prepareActor(MinecraftServer server, UUID id, String name) throws Exception {
        var connection = new Connection(PacketFlow.SERVERBOUND); var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
        NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("private-pack-probe", 0, ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(id, name));
        return new Actor(player, channel, connection);
    }
    private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }
}
