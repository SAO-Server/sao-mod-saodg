package cn.saodg.client;

import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.platform.forge.network.*;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import java.util.Map;

/** This cache has no Forge server-config reference and never writes the client's config directory. */
@OnlyIn(Dist.CLIENT)
public final class AdminConfigClient {
    private static long sequence, pending, sentAt;
    private static boolean opening, refreshing;
    private static AdminConfigScreen target;
    public static void open() { send(null, false, "", Map.of()); }
    public static void refresh(AdminConfigScreen screen) { send(screen, false, "", Map.of()); }
    public static int maxEdits() { return AdminConfigRequest.MAX_EDITS; }
    public static void save(AdminConfigScreen screen, String revision, Map<String, String> edits) { send(screen, true, revision, edits); }
    private static void send(AdminConfigScreen screen, boolean save, String revision, Map<String, String> edits) {
        if (Minecraft.getInstance().getConnection() == null || waiting()) { return; }
        if (screen != null && Minecraft.getInstance().screen != screen) { return; }
        var request = new AdminConfigRequest(sequence + 1, save, revision, edits);
        sequence = request.request();
        pending = sequence; sentAt = net.minecraft.Util.getMillis(); target = screen; opening = screen == null; refreshing = !save;
        SaodgNetwork.request(request);
    }
    public static boolean waiting() {
        if (pending != 0 && net.minecraft.Util.getMillis() - sentAt > 8000) {
            pending = 0;
            if (target != null) { target.status("saodg.config.timeout"); }
        }
        return pending != 0;
    }
    public static void accept(AdminConfigView view) {
        var minecraft = Minecraft.getInstance();
        if (view.open()) { pending = 0; minecraft.setScreen(new AdminConfigScreen(view.data(), minecraft.screen)); return; }
        if (view.request() != pending || pending == 0) { return; }
        pending = 0;
        if (opening) { minecraft.setScreen(new AdminConfigScreen(view.data(), minecraft.screen)); }
        else if (minecraft.screen == target) {
            String status = view.data().getString("status");
            target.accept(view.data(), refreshing || status.equals("saodg.config.saved") || status.equals("saodg.config.unchanged"));
        }
        target = null;
    }
    public static void clear() { sequence = 0; pending = 0; target = null; opening = false; }
    private AdminConfigClient() {}
}
