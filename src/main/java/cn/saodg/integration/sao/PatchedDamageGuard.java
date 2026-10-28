package cn.saodg.integration.sao;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Adds a boolean permission guard while leaving the pinned balance method body untouched. */
public final class PatchedDamageGuard {
    public static final String SWORD_PATCH = "local.sao.gameplay.mixin.SwordLevelDamageMixin";
    public static final String SWORD_HASH = "405d1a603800a0d1388111652a5cca329ebd51f931867c8a4c1cf8b3e40857f9";
    public static final String PROFESSION_PATCH = "local.sao.gameplay.mixin.ProfessionProgressionMixin";
    public static final String PROFESSION_HASH = "f8deb932d12cbdd67b102eb5879fe9c74dc8a823a77d9ed9191a713303657763";
    private static final String ARGUMENTS = "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;";
    public static boolean apply(ClassNode target, boolean sword) {
        String handler = sword ? "sao_scale" : "sao_damage", owner = sword ? SWORD_PATCH : PROFESSION_PATCH;
        MethodNode found = null;
        for (var method : target.methods) {
            if (!(method.name.equals(handler) || method.name.endsWith("$" + handler))) { continue; }
            if (found != null || !method.desc.equals(ARGUMENTS + "F)Z") || (method.access & Opcodes.ACC_STATIC) == 0 || !owned(method, owner)) { return false; }
            found = method;
        }
        if (found == null) { return false; }
        var code = new InsnList(); var accepted = new LabelNode();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0)); code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "cn/saodg/integration/sao/SaoBalancedDamageHooks", "allowed", ARGUMENTS + ")Z", false));
        code.add(new JumpInsnNode(Opcodes.IFNE, accepted)); code.add(new InsnNode(Opcodes.ICONST_0)); code.add(new InsnNode(Opcodes.IRETURN));
        code.add(accepted); code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        found.instructions.insert(code); found.maxStack = Math.max(2, found.maxStack); return true;
    }
    private static boolean owned(MethodNode method, String owner) {
        for (var annotations : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (annotations == null) { continue; }
            for (var annotation : annotations) {
                if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;") || annotation.values == null) { continue; }
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    if (annotation.values.get(i).equals("mixin") && annotation.values.get(i + 1).equals(owner)) { return true; }
                }
            }
        }
        return false;
    }
    private PatchedDamageGuard() {}
}
