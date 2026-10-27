package cn.saodg.integration.kubejs;

import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.kubejs.server.ServerScriptManager;

/** Loaded by KubeJS's plugin loader only; common bootstrap never references this class. */
public final class SaodgKubePlugin extends KubeJSPlugin {
    @Override public void onServerReload() {
        var manager = ServerScriptManager.instance;
        if (manager != null && manager.server != null) { BridgeRegistry.beginReload(manager.server); }
    }
    @Override public void registerBindings(BindingsEvent event) {
        if (event.getType() == ScriptType.SERVER && event.manager instanceof ServerScriptManager manager && manager.server != null) {
            event.add("saodg", BridgeRegistry.bind(manager.server));
        }
    }
}
