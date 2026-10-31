package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Server-triggered presentation. Spatial sounds go only to nearby members of the owning run. */
public final class DungeonSounds {
    private static final DeferredRegister<SoundEvent> EVENTS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, Saodg.MOD_ID);
    private static final double RANGE = 16;

    public enum Cue {
        TELEPORT("teleport", .65F),
        DOOR_OPEN("door_open", .8F),
        RUNE_PORTAL_OPEN("rune_portal_open", .85F, 48),
        DOOR_LOCKED("door_locked", .4F),
        ROOM_CLEAR("room_clear", .55F),
        KEY_SPAWN("key_spawn", .55F),
        KEY_PICKUP("key_pickup", .6F),
        PUZZLE_CLICK("puzzle_click", .35F),
        PUZZLE_RESET("puzzle_reset", .4F),
        SECRET_FOUND("secret_found", .6F),
        BOSS_WARNING("boss_warning", .7F),
        SEAL_ACTIVATE("seal_activate", .55F),
        VICTORY("victory", .7F),
        DEFEAT("defeat", .55F),
        REWARD_CLAIM("reward_claim", .5F);

        private final RegistryObject<SoundEvent> event;
        private final float volume;
        private final double range;

        Cue(String id, float volume) {
            this(id, volume, RANGE);
        }

        Cue(String id, float volume, double range) {
            event = EVENTS.register(id, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(Saodg.MOD_ID, id)));
            this.volume = volume;
            this.range = range;
        }

        public SoundEvent event() { return event.get(); }
    }

    public static void register(IEventBus bus) {
        Cue.values(); // Populate the deferred register before attaching it to the bus.
        EVENTS.register(bus);
    }

    /** Personal feedback follows the player, including immediately after a dimension transfer. */
    public static void personal(ServerPlayer player, Cue cue) {
        if (online(player)) { player.playNotifySound(cue.event(), SoundSource.PLAYERS, cue.volume, 1); }
    }

    public static void party(net.minecraft.server.MinecraftServer server, InstanceService.RuntimeRun run, Cue cue) {
        var runtime = InstanceService.find(server);
        if (runtime == null || !server.isSameThread()) { return; }
        for (var id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null && !run.record.eliminated.contains(id)
                    && runtime.runForPlayer(id) == run) { personal(player, cue); }
        }
    }

    public static void at(InstanceService.RuntimeRun run, ServerLevel level, BlockPos position, Cue cue) {
        var recipients = nearby(run, level, position, cue.range);
        if (recipients.isEmpty()) { return; }
        var packet = new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(cue.event()), SoundSource.BLOCKS,
                position.getX() + .5, position.getY() + .5, position.getZ() + .5, cue.volume, 1, level.random.nextLong());
        for (var player : recipients) { player.connection.send(packet); }
    }

    static java.util.List<ServerPlayer> nearby(InstanceService.RuntimeRun run, ServerLevel level, BlockPos position, double range) {
        var runtime = InstanceService.find(level.getServer());
        if (runtime == null || !level.getServer().isSameThread()) { return java.util.List.of(); }
        var recipients = new java.util.ArrayList<ServerPlayer>();
        for (var id : run.record.members) {
            var player = level.getServer().getPlayerList().getPlayer(id);
            if (online(player) && player.level() == level && !run.record.eliminated.contains(id)
                    && runtime.runForPlayer(id) == run && player.distanceToSqr(position.getX() + .5, position.getY() + .5, position.getZ() + .5) < range * range) {
                recipients.add(player);
            }
        }
        return recipients;
    }

    private static boolean online(ServerPlayer player) {
        return player != null && player.server.isSameThread() && player.connection != null && !player.hasDisconnected()
                && player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private DungeonSounds() {}
}
