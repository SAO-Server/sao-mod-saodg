package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerPlayer;

/** Chat follows current admission, including generation, downed states and settlement. */
public final class DungeonChatPolicy {
    public static boolean canDeliver(ServerPlayer sender, ServerPlayer recipient) {
        // Console announcements have no instance owner. Explicit private messages use another path.
        if (sender == null) { return true; }
        if (sender.server != recipient.server) { return false; }
        var instances = InstanceService.find(sender.server);
        var source = instances == null ? null : instances.runForPlayer(sender.getUUID());
        var target = instances == null ? null : instances.runForPlayer(recipient.getUUID());
        if (source != null || target != null) { return source != null && source == target; }
        // An unbound visitor in the shared dungeon dimension must not become a global channel.
        if (sender.level().dimension().equals(InstanceServiceDimension.KEY)
                || recipient.level().dimension().equals(InstanceServiceDimension.KEY)) { return sender == recipient; }
        return true;
    }

    private DungeonChatPolicy() {}
}
