package cn.saodg.integration.sao;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.util.List;
import java.util.Map;

/** Guards the pinned balance owner's merged methods without replacing its calculations. */
public final class PatchedHealingGuard {
    public static final String STATUS = "sao_gameplay_fixes:ProfessionExpansionHealing";
    public static final String PATCH = "local.sao.gameplay.mixin.ExpansionBalanceMixin";
    public static final String HASH = "a2e95a6721488dd0574f4a776fd59f5cb9964a1a1e28c1b7eabf058827e7ceb3";
    private static final String PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final Map<String, String> METHODS = Map.of(
            "sao_selfHeal", "(" + PLAYER + "F)V", "sao_shamanPassive", "(" + PLAYER + "F)V",
            "sao_partyHealing", "(" + PLAYER + "F" + PLAYER + "Lnet/minecraft/world/phys/Vec3;DF)V");
    public static boolean apply(ClassNode target) {
        var found = new java.util.LinkedHashMap<String, MethodNode>();
        for (var method : target.methods) {
            for (var entry : METHODS.entrySet()) {
                if (!(method.name.equals(entry.getKey()) || method.name.endsWith("$" + entry.getKey()))) { continue; }
                if (!method.desc.equals(entry.getValue()) || (method.access & Opcodes.ACC_STATIC) == 0 || !owned(method)
                        || found.put(entry.getKey(), method) != null) { return false; }
            }
        }
        if (found.size() != METHODS.size()) { return false; }
        for (var entry : found.entrySet()) {
            var guard = new InsnList(); var accepted = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, entry.getKey().equals("sao_partyHealing") ? 2 : 0));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "cn/saodg/integration/sao/SaoSkillHooks", "support",
                    "(" + PLAYER + "Lnet/minecraft/world/entity/LivingEntity;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFNE, accepted)); guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(accepted); guard.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            entry.getValue().instructions.insert(guard); entry.getValue().maxStack = Math.max(2, entry.getValue().maxStack);
        }
        return true;
    }
    private static boolean owned(MethodNode method) {
        for (var annotations : new java.util.ArrayList<List<AnnotationNode>>(java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations))) {
            if (annotations == null) { continue; }
            for (var annotation : annotations) {
                if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;") || annotation.values == null) { continue; }
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    if (annotation.values.get(i).equals("mixin") && annotation.values.get(i + 1).equals(PATCH)) { return true; }
                }
            }
        }
        return false;
    }
}
