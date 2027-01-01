package cn.saodg.platform.forge;

import cn.saodg.bootstrap.Saodg;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import cn.saodg.platform.forge.network.ClientAction;
import cn.saodg.platform.forge.network.CombatEffect;
import cn.saodg.platform.forge.network.StateUpdate;
import cn.saodg.platform.forge.network.DungeonNotice;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Consumer;

/** Mandatory protocol with bounded intent packets and per-player snapshot/delta projections. */
public final class SaodgNetwork {
    public static final String PROTOCOL_VERSION = "30";
    /** Optional presentation only; versioned apart from the mandatory protocol so effects never block a login. */
    public static final String EFFECTS_VERSION = "1";
    /**
     * {@link CombatEffect.Kind#BLOCK} travels apart from the other effects. Clients of the previous version share the effects
     * channel but fail on a kind they do not know, and raising its version would refuse them the login.
     */
    public static final String BLOCKS_VERSION = "1";
    private static final ResourceLocation EFFECTS = new ResourceLocation(Saodg.MOD_ID, "combat_effects"), BLOCKS = new ResourceLocation(Saodg.MOD_ID, "combat_blocks");
    private static SimpleChannel channel;
    private static SimpleChannel effects;
    private static SimpleChannel blocks;
    private static Consumer<StateUpdate> clientReceiver = ignored -> {};
    private static Consumer<DungeonNotice> noticeReceiver = ignored -> {};
    private static Consumer<cn.saodg.platform.forge.network.AdminConfigView> configReceiver = ignored -> {};
    private static Consumer<CombatEffect> effectReceiver = ignored -> {};

    public static synchronized void register() {
        if (channel == null) {
            channel = NetworkRegistry.newSimpleChannel(new ResourceLocation(Saodg.MOD_ID, "main"),
                    () -> PROTOCOL_VERSION, SaodgNetwork::accepts, SaodgNetwork::accepts);
            channel.messageBuilder(StateUpdate.class, 0, NetworkDirection.PLAY_TO_CLIENT).encoder(StateUpdate::encode).decoder(StateUpdate::decode)
                    .consumerMainThread((packet, context) -> clientReceiver.accept(packet)).add();
            channel.messageBuilder(ClientAction.class, 1, NetworkDirection.PLAY_TO_SERVER).encoder(ClientAction::encode).decoder(ClientAction::decode)
                    .consumerMainThread((packet, context) -> {
                        var player = context.get().getSender();
                        if (player != null) {
                            var service = cn.saodg.application.InstanceService.find(player.server);
                            if (service != null) { service.ui().action(player, packet); }
                        }
                    }).add();
            channel.messageBuilder(DungeonNotice.class, 2, NetworkDirection.PLAY_TO_CLIENT).encoder(DungeonNotice::encode).decoder(DungeonNotice::decode)
                    .consumerMainThread((packet, context) -> noticeReceiver.accept(packet)).add();
            channel.messageBuilder(cn.saodg.platform.forge.network.AdminConfigRequest.class, 3, NetworkDirection.PLAY_TO_SERVER)
                    .encoder(cn.saodg.platform.forge.network.AdminConfigRequest::encode).decoder(cn.saodg.platform.forge.network.AdminConfigRequest::decode)
                    .consumerMainThread((packet, context) -> {
                        var player = context.get().getSender();
                        if (player != null) {
                            var service = cn.saodg.application.InstanceService.find(player.server);
                            if (service != null) { service.adminConfig().handle(player, packet); }
                        }
                    }).add();
            channel.messageBuilder(cn.saodg.platform.forge.network.AdminConfigView.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                    .encoder(cn.saodg.platform.forge.network.AdminConfigView::encode).decoder(cn.saodg.platform.forge.network.AdminConfigView::decode)
                    .consumerMainThread((packet, context) -> configReceiver.accept(packet)).add();
            var optional = NetworkRegistry.acceptMissingOr(EFFECTS_VERSION);
            effects = NetworkRegistry.newSimpleChannel(EFFECTS, () -> EFFECTS_VERSION, optional, optional);
            effects.messageBuilder(CombatEffect.class, 0, NetworkDirection.PLAY_TO_CLIENT).encoder(CombatEffect::encode).decoder(CombatEffect::decode)
                    .consumerMainThread((packet, context) -> effectReceiver.accept(packet)).add();
            var blocksOptional = NetworkRegistry.acceptMissingOr(BLOCKS_VERSION);
            blocks = NetworkRegistry.newSimpleChannel(BLOCKS, () -> BLOCKS_VERSION, blocksOptional, blocksOptional);
            blocks.messageBuilder(CombatEffect.class, 0, NetworkDirection.PLAY_TO_CLIENT).encoder(CombatEffect::encode).decoder(CombatEffect::decode)
                    .consumerMainThread((packet, context) -> effectReceiver.accept(packet)).add();
        }
    }

    public static boolean accepts(String remoteVersion) {
        return PROTOCOL_VERSION.equals(remoteVersion);
    }
    public static void clientReceiver(Consumer<StateUpdate> receiver) { clientReceiver = receiver; }
    public static void noticeReceiver(Consumer<DungeonNotice> receiver) { noticeReceiver = receiver; }
    public static void configReceiver(Consumer<cn.saodg.platform.forge.network.AdminConfigView> receiver) { configReceiver = receiver; }
    public static void effectReceiver(Consumer<CombatEffect> receiver) { effectReceiver = receiver; }
    public static void request(cn.saodg.platform.forge.network.AdminConfigRequest request) { channel.sendToServer(request); }
    public static void request(ClientAction action) { channel.sendToServer(action); }
    public static boolean remotePresent(ServerPlayer player) { return player.connection != null && channel.isRemotePresent(player.connection.connection); }
    public static boolean showsCombatEffects(ServerPlayer player) { return shows(player, CombatEffect.Kind.WINDUP); }
    /** Whether this client draws this kind of effect itself. */
    public static boolean shows(ServerPlayer player, CombatEffect.Kind kind) { return player.connection != null && shows(player.connection.connection, kind); }
    /**
     * Only the list the client itself sent while logging in counts. {@link SimpleChannel#isRemotePresent} also believes its reply to
     * minecraft:register, and a client repeats every name it was just told in that reply: a client without the channel would pass for one
     * that has it and be left with neither the effects nor the particles.
     */
    private static boolean shows(Connection connection, CombatEffect.Kind kind) {
        ConnectionData login = connection.channel() == null ? null : NetworkHooks.getConnectionData(connection); boolean block = kind == CombatEffect.Kind.BLOCK;
        return login != null && (block ? BLOCKS_VERSION : EFFECTS_VERSION).equals(login.getChannels().get(block ? BLOCKS : EFFECTS));
    }
    private static SimpleChannel channel(CombatEffect.Kind kind) { return kind == CombatEffect.Kind.BLOCK ? blocks : effects; }
    public static void send(ServerPlayer player, CombatEffect effect) { channel(effect.kind()).send(PacketDistributor.PLAYER.with(() -> player), effect); }
    public static void send(ServerPlayer player, StateUpdate update) { channel.send(PacketDistributor.PLAYER.with(() -> player), update); }
    public static void send(ServerPlayer player, DungeonNotice notice) { channel.send(PacketDistributor.PLAYER.with(() -> player), notice); }
    public static void send(ServerPlayer player, cn.saodg.platform.forge.network.AdminConfigView view) { channel.send(PacketDistributor.PLAYER.with(() -> player), view); }

    private SaodgNetwork() {}
}
