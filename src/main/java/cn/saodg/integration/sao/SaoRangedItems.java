package cn.saodg.integration.sao;

import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;

import java.security.MessageDigest;
import java.util.HexFormat;

/** Exact r234 bows retain the vanilla Arrow payload and BowItem debit hooks. */
public final class SaoRangedItems {
    private static final String BOW = "cn.blockforge.generated.mod1cab0b39.SaoBow";
    private static final String ICE = "cn.blockforge.generated.mod1cab0b39.ElementalBow";
    private static final String BOW_HASH = "283352c0516fb24e3b0c8184dc6c9653f8ff3b493ae5870372ab8aa30ef2ace3";
    private static final String ICE_HASH = "1f07f1415ec246fd5efc13f41509b7b2abe9414b28baaea504e8ef6f3e886eeb";
    private static final ClassValue<Boolean> SUPPORTED = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (!BowItem.class.isAssignableFrom(type)) { return false; }
            if (type.getName().equals(BOW)) { return type.getSuperclass() == BowItem.class && matches(type, BOW_HASH); }
            return type.getName().equals(ICE) && type.getSuperclass().getName().equals(BOW)
                    && SUPPORTED.get(type.getSuperclass()) && matches(type, ICE_HASH);
        }
    };

    public static boolean bow(ItemStack stack) { return !stack.isEmpty() && SUPPORTED.get(stack.getItem().getClass()); }

    private static boolean matches(Class<?> type, String expected) {
        try (var input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            return input != null && HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes())).equals(expected);
        } catch (Exception | LinkageError error) { return false; }
    }
    private SaoRangedItems() {}
}
