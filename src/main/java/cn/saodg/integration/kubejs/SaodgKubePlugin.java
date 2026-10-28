package cn.saodg.integration.kubejs;

import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.kubejs.server.ServerScriptManager;

/** Loaded by KubeJS's plugin loader only; common bootstrap never references this class. */
public final class SaodgKubePlugin extends KubeJSPlugin {
    private ScriptBridge previousBinding;
    @Override public void onServerReload() {
        // KubeJS invokes this after evaluating the new scripts; invalidating here revokes the new facade.
    }
    @Override public void registerBindings(BindingsEvent event) {
        if (event.getType() == ScriptType.SERVER && event.manager instanceof ServerScriptManager manager) {
            if (previousBinding != null) { previousBinding.invalidateBinding(); }
            if (manager.server != null) { BridgeRegistry.beginReload(manager.server); previousBinding = BridgeRegistry.bind(manager.server); }
            else { previousBinding = BridgeRegistry.bindDeferred(net.minecraftforge.server.ServerLifecycleHooks::getCurrentServer); }
            event.add("saodg", previousBinding);
        }
    }
}
