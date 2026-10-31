package cn.saodg;

import cn.saodg.platform.forge.network.StateProjection;
import cn.saodg.platform.forge.network.StateUpdate;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("saodg_sync")
@PrefixGameTestTemplate(false)
public final class StateSyncGameTest {
    @GameTest(template = "empty")
    public static void scopedNoticeCarriesRunIdentityAndOriginalTranslatedMessage(GameTestHelper helper) {
        var original = new cn.saodg.platform.forge.network.DungeonNotice(UUID.randomUUID(),
                net.minecraft.network.chat.Component.translatable("saodg.secret.found", net.minecraft.network.chat.Component.literal("队友"), 3));
        var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            original.encode(buffer);
            var decoded = cn.saodg.platform.forge.network.DungeonNotice.decode(buffer);
            helper.assertTrue(decoded.run().equals(original.run())
                            && decoded.message().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents
                            && net.minecraft.network.chat.Component.Serializer.toJson(decoded.message()).equals(net.minecraft.network.chat.Component.Serializer.toJson(original.message()))
                            && decoded.message().getString().equals(original.message().getString()) && buffer.readableBytes() == 0,
                    "Scoped notices must keep the instance and translated arguments through encoding");
        } finally { buffer.release(); }
        int current = Integer.parseInt(cn.saodg.platform.forge.SaodgNetwork.PROTOCOL_VERSION);
        helper.assertTrue(cn.saodg.platform.forge.SaodgNetwork.accepts(Integer.toString(current))
                        && !cn.saodg.platform.forge.SaodgNetwork.accepts(Integer.toString(current - 1)),
                "Scoped notifications require matching current endpoints");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void snapshotsDuplicatesGapsAndNewSessions(GameTestHelper helper) {
        UUID stream = UUID.randomUUID(); var cache = new StateProjection();
        CompoundTag firstState = new CompoundTag(), run = new CompoundTag();
        run.putUUID("id", UUID.randomUUID()); run.putString("phase", "EXPLORING"); firstState.put("run", run); firstState.putString("notice", "old");
        var first = wire(StateUpdate.diff(stream, 0, false, false, new CompoundTag(), firstState));
        helper.assertTrue(first.full() && first.base() == -1 && first.revision() == 1,
                "First periodic send must be complete without a client resync request");
        helper.assertTrue(cache.accept(first) == StateProjection.Result.APPLIED && cache.data().equals(firstState), "First wire snapshot applies immediately");
        first.changed().getCompound("run").putString("external_mutation", "must not enter cache");
        helper.assertTrue(!cache.data().getCompound("run").contains("external_mutation"), "Applied projection must own its nested NBT");

        CompoundTag secondState = firstState.copy(); secondState.remove("notice"); secondState.getCompound("run").putString("phase", "BOSS_READY");
        var second = wire(StateUpdate.diff(stream, 1, false, false, firstState, secondState));
        helper.assertTrue(!second.full() && second.base() == 1 && second.removed().equals(List.of("notice"))
                        && cache.accept(second) == StateProjection.Result.APPLIED && cache.data().equals(secondState),
                "Delta carries a real removal and changed room state");
        helper.assertTrue(cache.accept(second) == StateProjection.Result.IGNORED && cache.accept(first) == StateProjection.Result.IGNORED
                        && cache.revision() == 2 && cache.data().equals(secondState),
                "Duplicate delta and stale full must neither resync nor roll back the projection");
        helper.assertTrue(StateUpdate.diff(stream, 2, false, false, secondState, secondState) == null,
                "Unchanged periodic state must not consume a revision");
        var openOnly = wire(StateUpdate.diff(stream, 2, false, true, secondState, secondState));
        helper.assertTrue(openOnly.open() && openOnly.changed().isEmpty() && openOnly.revision() == 3, "Explicit menu opening still sends unchanged state");

        CompoundTag thirdState = secondState.copy(); thirdState.getCompound("run").putString("phase", "BOSS_ACTIVE");
        var dropped = wire(StateUpdate.diff(stream, 2, false, false, secondState, thirdState));
        CompoundTag fourthState = thirdState.copy(); fourthState.putInt("keys", 0);
        var afterGap = wire(StateUpdate.diff(stream, 3, false, false, thirdState, fourthState));
        helper.assertTrue(cache.accept(afterGap) == StateProjection.Result.GAP && cache.revision() == 2 && cache.data().equals(secondState),
                "Missing revision must reject the entire future delta without partial changes");
        var recovered = wire(StateUpdate.diff(stream, 4, true, false, fourthState, fourthState));
        helper.assertTrue(cache.accept(recovered) == StateProjection.Result.APPLIED && cache.data().equals(fourthState)
                        && cache.accept(dropped) == StateProjection.Result.IGNORED, "Full resync recovers loss and late old deltas remain ignored");

        UUID nextStream = UUID.randomUUID(); CompoundTag lobby = new CompoundTag(); lobby.putString("lobby", "new-session");
        helper.assertTrue(cache.accept(new StateUpdate(nextStream, 5, 6, false, false, lobby, List.of())) == StateProjection.Result.GAP,
                "Another stream cannot send deltas into an existing projection");
        helper.assertTrue(cache.accept(wire(StateUpdate.diff(nextStream, 0, false, false, new CompoundTag(), lobby))) == StateProjection.Result.APPLIED
                        && cache.data().equals(lobby) && !cache.data().contains("run"), "New full session must clear previous run objectives and keys");
        cache.clear();
        helper.assertTrue(cache.data().isEmpty() && cache.revision() == 0 && cache.accept(second) == StateProjection.Result.GAP,
                "Disconnect reset cannot authorize an old session delta");

        rejected(helper, () -> raw(stream, -1, 2, false, new CompoundTag(), 0), "Delta without a base");
        rejected(helper, () -> raw(stream, 0, 1, true, new CompoundTag(), 0), "Full snapshot with a delta base");
        rejected(helper, () -> raw(stream, 1, 3, false, new CompoundTag(), 0), "Incoherent revision jump");
        rejected(helper, () -> raw(stream, -1, 1, true, new CompoundTag(), 17), "Oversized removed-key count");
        CompoundTag oversized = new CompoundTag(); oversized.putByteArray("oversized", new byte[256 * 1024]);
        rejected(helper, () -> raw(stream, -1, 1, true, oversized, 0), "Oversized snapshot NBT");
        rejected(helper, () -> new StateUpdate(stream, 0, 1, false, false, new CompoundTag(), List.of("run", "run")), "Duplicate removal keys");
        helper.succeed();
    }
    private static StateUpdate wire(StateUpdate update) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try { update.encode(buffer); return StateUpdate.decode(buffer); }
        finally { buffer.release(); }
    }
    private static void raw(UUID stream, long base, long revision, boolean full, CompoundTag data, int removed) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUUID(stream); buffer.writeVarLong(base); buffer.writeVarLong(revision); buffer.writeBoolean(full); buffer.writeBoolean(false);
            buffer.writeNbt(data); buffer.writeVarInt(removed); StateUpdate.decode(buffer);
        } finally { buffer.release(); }
    }
    private static void rejected(GameTestHelper helper, Runnable decode, String name) {
        boolean rejected = false;
        try { decode.run(); } catch (RuntimeException expected) { rejected = true; }
        helper.assertTrue(rejected, name + " must be rejected");
    }
}
