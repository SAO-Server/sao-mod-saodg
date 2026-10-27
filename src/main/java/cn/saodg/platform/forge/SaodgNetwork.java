package cn.saodg.platform.forge;

import cn.saodg.bootstrap.Saodg;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/** M0 registers a mandatory versioned channel; gameplay messages arrive with M1. */
public final class SaodgNetwork {
    public static final String PROTOCOL_VERSION = "1";
    private static SimpleChannel channel;

    public static synchronized void register() {
        if (channel == null) {
            channel = NetworkRegistry.newSimpleChannel(new ResourceLocation(Saodg.MOD_ID, "main"),
                    () -> PROTOCOL_VERSION, SaodgNetwork::accepts, SaodgNetwork::accepts);
        }
    }

    public static boolean accepts(String remoteVersion) {
        return PROTOCOL_VERSION.equals(remoteVersion);
    }

    private SaodgNetwork() {}
}
