package cn.saodg.platform.forge;

import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/** Provenance exists only while generated shared loot remains in its chest. */
public final class SecretLootPolicy {
    private static final String OWNER = "saodg_secret_loot_run";
    public static void markGenerated(ItemStack stack, UUID run) {
        if (!stack.isEmpty()) { stack.getOrCreateTag().putUUID(OWNER, run); }
    }
    public static boolean owned(ItemStack stack, UUID run) {
        return !stack.isEmpty() && stack.hasTag() && stack.getTag().hasUUID(OWNER) && run.equals(stack.getTag().getUUID(OWNER));
    }
    public static void release(ItemStack stack, UUID run) {
        if (!owned(stack, run)) { return; }
        stack.removeTagKey(OWNER);
        if (stack.getTag() != null && stack.getTag().isEmpty()) { stack.setTag(null); }
    }
    private SecretLootPolicy() {}
}
