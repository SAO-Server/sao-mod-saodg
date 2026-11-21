package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.NetworkHooks;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_return")
@PrefixGameTestTemplate(false)
public final class SafeReturnGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    @SuppressWarnings("unchecked")
    public static void originalHubSpawnPriorityAndConfirmedPlayerReturn(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var level = server.overworld();
        var dungeon = server.getLevel(InstanceServiceDimension.KEY); var runtime = InstanceService.require(server);
        boolean enabled = SaodgConfig.RETURN_HUB_ENABLED.get(); String dimension = SaodgConfig.RETURN_HUB_DIMENSION.get();
        double x = SaodgConfig.RETURN_HUB_X.get(), y = SaodgConfig.RETURN_HUB_Y.get(), z = SaodgConfig.RETURN_HUB_Z.get();
        BlockPos oldSpawn = level.getSharedSpawnPos(); float oldAngle = level.getSharedSpawnAngle();
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>(), dungeonBlocks = new LinkedHashMap<>();
        ReturnPlayer player = null; var channel = new EmbeddedChannel(); UUID member = UUID.randomUUID();
        ExitPortalGameTest.Actor bystander = null;
        var field = InstanceService.class.getDeclaredField("returns"); field.setAccessible(true);
        var returns = (Map<UUID, CompoundTag>) field.get(runtime); int pending = runtime.pendingReturns();
        try {
            BlockPos originalPoint = helper.absolutePos(new BlockPos(1, 1, 1));
            BlockPos hub = originalPoint.offset(10, 0, 0), spawn = originalPoint.offset(20, 0, 0);
            pad(level, originalPoint, blocks); pad(level, hub, blocks); pad(level, spawn, blocks);
            level.setDefaultSpawnPos(spawn, oldAngle);
            var original = new ReturnLocation(level.dimension(), originalPoint.getX() + .5, originalPoint.getY(), originalPoint.getZ() + .5, 31, 13, GameType.CREATIVE);
            var missing = new ReturnLocation(ResourceKey.create(Registries.DIMENSION, new ResourceLocation("saodg:missing_return_test")), 0, 70, 0, 31, 13, GameType.CREATIVE);
            configureHub(level.dimension().location().toString(), hub);
            helper.assertTrue(original.safeDestination(server).equals(original), "A safe original return always takes priority over the hub");
            helper.assertTrue(at(missing.safeDestination(server), hub), "A missing original dimension must choose the configured safe hub");
            level.setBlock(originalPoint, Blocks.LAVA.defaultBlockState(), 2);
            helper.assertTrue(at(original.safeDestination(server), hub), "An unsafe original point must choose the hub");
            SaodgConfig.RETURN_HUB_ENABLED.set(false);
            helper.assertTrue(at(original.safeDestination(server), spawn), "A disabled hub must preserve the existing spawn fallback");
            SaodgConfig.RETURN_HUB_ENABLED.set(true);
            for (String invalid : new String[] {"saodg:missing_return_test", "invalid dimension!"}) {
                SaodgConfig.RETURN_HUB_DIMENSION.set(invalid);
                helper.assertTrue(at(original.safeDestination(server), spawn), "Unavailable or malformed hub dimensions must fall back safely");
            }
            BlockPos forbidden = new BlockPos(800, 70, 800); pad(dungeon, forbidden, dungeonBlocks);
            configureHub(InstanceServiceDimension.KEY.location().toString(), forbidden);
            helper.assertTrue(ReturnLocation.safe(dungeon, 800.5, 70, 800.5) && at(original.safeDestination(server), spawn),
                    "Even a physically safe dungeon hub must never return players into instance space");
            configureHub(level.dimension().location().toString(), hub);
            level.setBlock(hub, Blocks.LAVA.defaultBlockState(), 2);
            helper.assertTrue(at(original.safeDestination(server), spawn), "A hazardous hub must fall back to spawn");
            level.setBlock(hub, Blocks.AIR.defaultBlockState(), 2); level.setBlock(hub.above(), Blocks.STONE.defaultBlockState(), 2);
            helper.assertTrue(at(original.safeDestination(server), spawn), "A blocked hub must fall back to spawn");
            level.setBlock(hub.above(), Blocks.AIR.defaultBlockState(), 2);

            var connection = new Connection(PacketFlow.SERVERBOUND); channel.pipeline().addLast("packet_handler", connection);
            connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
            NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("return-test", 0, ConnectionProtocol.LOGIN));
            player = new ReturnPlayer(server, level, new GameProfile(member, "safe_return")); server.getPlayerList().placeNewPlayer(connection, player);
            bystander = ExitPortalGameTest.actor(helper, "return_bystander");
            PlayerSaveBarrier.singlePlayerFiles(server).save(bystander.player());
            var bystanderFile = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(bystander.player().getUUID() + ".dat");
            var bystanderBytes = Files.readAllBytes(bystanderFile);
            bystander.player().getInventory().setItem(0, new ItemStack(Items.EMERALD));
            player.teleportTo(level, hub.getX() + .5, hub.getY() + 6, hub.getZ() + .5, 0, 0);
            player.setGameMode(GameType.SURVIVAL);
            var item = new ItemStack(Items.DIAMOND, 2); item.getOrCreateTag().putString("saodg_return_fixture", "full-nbt");
            player.getInventory().setItem(0, item); ListTag inventory = player.getInventory().save(new ListTag());
            // Arrange only the durable return marker, independent of admission/generation, then execute real production return.
            CompoundTag marker = new CompoundTag(); marker.putUUID("id", member); marker.putUUID("run", UUID.randomUUID()); marker.put("location", original.save());
            var personal = new CompoundTag(); personal.putUUID("active_run", marker.getUUID("run")); personal.put("return_location", original.save());
            var persisted = new CompoundTag(); persisted.put("saodg", personal); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
            returns.put(member, marker); runtime.checkpoint();
            player.badIdentity = true;
            try {
                runtime.returnPlayer(player);
                helper.fail("Return must reject a mismatched disk UUID");
            } catch (IOException error) {
                helper.assertTrue(error.getMessage().equals("return player identity unconfirmed")
                                && runtime.pendingReturns() == pending + 1
                                && player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").equals(personal),
                        "Failed read-back must retain the journal and the personal return markers");
            }
            player.badIdentity = false;
            runtime.returnPlayer(player);
            helper.assertTrue(player.level() == level && player.position().distanceToSqr(hub.getX() + .5, hub.getY(), hub.getZ() + .5) < .01
                            && player.gameMode.getGameModeForPlayer() == GameType.CREATIVE && player.getYRot() == 31 && player.getXRot() == 13,
                    "Real return must teleport to the hub and restore original mode and rotation");
            var disk = AtomicNbtStore.decode(Files.readAllBytes(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(member + ".dat")));
            helper.assertTrue(runtime.pendingReturns() == pending && disk.getUUID("UUID").equals(member)
                            && inventory.equals(player.getInventory().save(new ListTag()))
                            && inventory.equals(disk.getList("Inventory", Tag.TAG_COMPOUND)),
                    "Return marker may clear only after real player save; memory and disk inventory must stay unchanged");

            var legacyLocation = original.save();
            personal = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
            personal.put("authoring_return", legacyLocation);
            var files = PlayerSaveBarrier.singlePlayerFiles(server);
            player.badIdentity = true;
            try {
                runtime.authoring().recoverVisitor(player);
                helper.fail("Legacy preview return must reject a mismatched disk UUID");
            } catch (IOException error) {
                var saved = files.read(member).getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
                helper.assertTrue(error.getMessage().equals("return player identity unconfirmed") && saved.getCompound("authoring_return").equals(legacyLocation),
                        "A preview with only a personal marker must preserve it on disk during a failed return");
            }
            player.badIdentity = false;
            helper.assertTrue(runtime.authoring().recoverVisitor(player), "The same preview return must be retryable");
            var previewDisk = files.read(member).getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
            helper.assertTrue(!previewDisk.contains("authoring_return"), "Only the confirmed retry can clear the preview return");
            helper.assertTrue(Arrays.equals(bystanderBytes, Files.readAllBytes(bystanderFile)),
                    "Returning and retrying must leave another online player's unsaved changes off disk");
        } finally {
            returns.remove(member); runtime.checkpoint();
            if (player != null && server.getPlayerList().getPlayer(member) == player) { server.getPlayerList().remove(player); }
            if (bystander != null) { server.getPlayerList().remove(bystander.player()); bystander.channel().finishAndReleaseAll(); }
            channel.finishAndReleaseAll();
            level.setDefaultSpawnPos(oldSpawn, oldAngle);
            blocks.forEach((pos, state) -> level.setBlock(pos, state, 2)); dungeonBlocks.forEach((pos, state) -> dungeon.setBlock(pos, state, 2));
            SaodgConfig.RETURN_HUB_ENABLED.set(enabled); SaodgConfig.RETURN_HUB_DIMENSION.set(dimension);
            SaodgConfig.RETURN_HUB_X.set(x); SaodgConfig.RETURN_HUB_Y.set(y); SaodgConfig.RETURN_HUB_Z.set(z);
        }
        helper.succeed();
    }

    private static final class ReturnPlayer extends ServerPlayer {
        boolean badIdentity;

        ReturnPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
            super(server, level, profile);
        }

        @Override
        public void addAdditionalSaveData(CompoundTag tag) {
            super.addAdditionalSaveData(tag);
            if (badIdentity) { tag.putUUID("UUID", new UUID(0, 1)); }
        }
    }
    private static void configureHub(String dimension, BlockPos pos) {
        SaodgConfig.RETURN_HUB_ENABLED.set(true); SaodgConfig.RETURN_HUB_DIMENSION.set(dimension);
        SaodgConfig.RETURN_HUB_X.set(pos.getX() + .5); SaodgConfig.RETURN_HUB_Y.set((double) pos.getY()); SaodgConfig.RETURN_HUB_Z.set(pos.getZ() + .5);
    }
    private static boolean at(ReturnLocation location, BlockPos point) {
        return location.dimension().equals(net.minecraft.world.level.Level.OVERWORLD) && location.x() == point.getX() + .5
                && location.y() == point.getY() && location.z() == point.getZ() + .5
                && location.yaw() == 31 && location.pitch() == 13 && location.gameMode() == GameType.CREATIVE;
    }
    private static void pad(ServerLevel level, BlockPos pos, Map<BlockPos, BlockState> blocks) {
        for (BlockPos block : new BlockPos[] {pos.below(), pos, pos.above()}) { blocks.put(block, level.getBlockState(block)); }
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2); level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 2);
    }
}
