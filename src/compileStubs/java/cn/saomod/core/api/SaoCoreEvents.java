package cn.saomod.core.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** Compile-time stub matching sao-mod-core API signatures. Never packaged. */
public final class SaoCoreEvents {
    private SaoCoreEvents() {}

    public static final class DownedRescueEvent extends Event {
        public DownedRescueEvent(ServerPlayer downed, ServerPlayer rescuer) {
            throw new UnsupportedOperationException("Compile-time stub only");
        }

        public ServerPlayer getDowned() {
            throw new UnsupportedOperationException("Compile-time stub only");
        }

        public ServerPlayer getRescuer() {
            throw new UnsupportedOperationException("Compile-time stub only");
        }
    }

    public static final class DownedTimeoutEvent extends Event {
        public DownedTimeoutEvent(ServerPlayer player) {
            throw new UnsupportedOperationException("Compile-time stub only");
        }

        public ServerPlayer getPlayer() {
            throw new UnsupportedOperationException("Compile-time stub only");
        }
    }
}
