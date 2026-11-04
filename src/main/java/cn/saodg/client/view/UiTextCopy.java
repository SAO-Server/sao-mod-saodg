package cn.saodg.client.view;

import net.minecraft.network.chat.Component;

/** Component.copy() shares translatable arguments; snapshots must also detach nested components. */
final class UiTextCopy {
    static Component copy(Component value) { return Component.Serializer.fromJson(Component.Serializer.toJson(value)); }
    private UiTextCopy() {}
}
