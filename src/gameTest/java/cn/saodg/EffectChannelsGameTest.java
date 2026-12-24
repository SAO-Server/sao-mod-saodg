package cn.saodg;

import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.platform.forge.network.CombatEffect.Kind;
import io.netty.buffer.Unpooled;
import io.netty.util.AttributeKey;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.MCRegisterPacketHandler.ChannelList;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.simple.SimpleChannel;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Which clients are trusted to draw the combat effects. The login is replayed with the loader's own classes, so a change there shows up here too. */
@GameTestHolder("saodg_combat_effects")
@PrefixGameTestTemplate(false)
public final class EffectChannelsGameTest {
    private static final ResourceLocation MAIN = new ResourceLocation("saodg", "main"), EFFECTS = new ResourceLocation("saodg", "combat_effects"), BLOCKS = new ResourceLocation("saodg", "combat_blocks");

    @GameTest(template = "empty")
    public static void onlyTheClientsOwnChannelListCounts(GameTestHelper helper) throws Exception {
        var peer = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2))); var player = peer.player();
        try {
            helper.assertTrue(kinds(peer).isEmpty(), "A connection without any login data gets the particles");

            // A client that may still join without these channels. It repeats every name the server sends it.
            login(peer, Map.of(MAIN, SaodgNetwork.PROTOCOL_VERSION));
            var field = SaodgNetwork.class.getDeclaredField("effects"); field.setAccessible(true);
            helper.assertTrue(((SimpleChannel) field.get(null)).isRemotePresent(player.connection.connection), "The loader's own check is expected to be fooled by the repeated names");
            helper.assertTrue(!SaodgNetwork.showsCombatEffects(player) && kinds(peer).isEmpty(), "An older client must keep the particles, but was trusted with " + kinds(peer));

            login(peer, Map.of(MAIN, SaodgNetwork.PROTOCOL_VERSION, EFFECTS, SaodgNetwork.EFFECTS_VERSION));
            helper.assertTrue(SaodgNetwork.showsCombatEffects(player) && kinds(peer).size() == Kind.values().length - 1 && !SaodgNetwork.shows(player, Kind.BLOCK), "The version before the block effects draws all others, was " + kinds(peer));

            login(peer, Map.of(MAIN, SaodgNetwork.PROTOCOL_VERSION, EFFECTS, SaodgNetwork.EFFECTS_VERSION, BLOCKS, SaodgNetwork.BLOCKS_VERSION));
            helper.assertTrue(kinds(peer).size() == Kind.values().length, "The current client draws everything, was " + kinds(peer));
            helper.succeed();
        } finally { helper.getLevel().getServer().getPlayerList().remove(player); peer.channel().finishAndReleaseAll(); }
    }

    private static List<Kind> kinds(CombatGameTest.PortalPeer peer) { return java.util.Arrays.stream(Kind.values()).filter(kind -> SaodgNetwork.shows(peer.player(), kind)).toList(); }
    /** What the server knows after a login: the list from the client's handshake, and its answer to the server's minecraft:register. */
    private static void login(CombatGameTest.PortalPeer peer, Map<ResourceLocation, String> own) throws ReflectiveOperationException {
        var data = ConnectionData.class.getDeclaredConstructor(Map.class, Map.class); data.setAccessible(true);
        peer.channel().attr(AttributeKey.<ConnectionData>valueOf("fml:conndata")).set(data.newInstance(Map.of(), own));
        // The client keeps the server's list, adds its own names and sends the whole set.
        var client = new ChannelList(); hear(client, bytes(Set.of(MAIN, EFFECTS, BLOCKS)));
        var answer = new HashSet<>(client.getRemoteLocations()); answer.addAll(own.keySet());
        var server = new ChannelList(); hear(server, bytes(answer)); peer.channel().attr(AttributeKey.<ChannelList>valueOf("minecraft:netregistry")).set(server);
    }
    private static void hear(ChannelList list, byte[] names) { list.updateFrom(() -> null, new FriendlyByteBuf(Unpooled.wrappedBuffer(names)), NetworkEvent.RegistrationChangeType.REGISTER); }
    private static byte[] bytes(Set<ResourceLocation> names) { return names.stream().map(name -> name + "\0").collect(Collectors.joining()).getBytes(StandardCharsets.UTF_8); }
}
