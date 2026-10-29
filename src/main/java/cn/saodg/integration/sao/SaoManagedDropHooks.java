package cn.saodg.integration.sao;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

/** Native item rewards must not create an extra unjournaled loot path for managed encounters. */
public final class SaoManagedDropHooks {
    public static boolean suppress(LivingDeathEvent event) {
        var victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) { return false; }
        var runtime = InstanceService.find(level.getServer());
        var id = runtime == null ? null : runtime.ownerOf(victim);
        var run = id == null ? null : runtime.run(id);
        return run != null && runtime.isRegisteredEnemy(run, victim);
    }

    private SaoManagedDropHooks() {}
}
