package cn.saodg.integration.sao;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PatchedDamageGuardTest {
    private ClassNode target(boolean sword) {
        var target = new ClassNode(); var method = new MethodNode(Opcodes.ACC_STATIC, "redirect$abc000$" + (sword ? "sao_scale" : "sao_damage"), "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;F)Z", null, null);
        var owner = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;"); owner.values = new ArrayList<>(List.of("mixin", sword ? PatchedDamageGuard.SWORD_PATCH : PatchedDamageGuard.PROFESSION_PATCH)); method.visibleAnnotations = List.of(owner);
        method.instructions.add(new InsnNode(Opcodes.ICONST_1)); method.instructions.add(new InsnNode(Opcodes.IRETURN)); target.methods.add(method); return target;
    }
    @Test void deniedDamageReturnsFalseAndAcceptedDamageKeepsTheOriginalOwnerBody() {
        for (boolean sword : new boolean[] {false, true}) {
            var target = target(sword); var method = target.methods.get(0); var body = method.instructions.getFirst();
            assertTrue(PatchedDamageGuard.apply(target, sword));
            assertEquals(0, ((VarInsnNode) method.instructions.get(0)).var); assertEquals(1, ((VarInsnNode) method.instructions.get(1)).var);
            assertEquals("allowed", ((MethodInsnNode) method.instructions.get(2)).name);
            assertEquals(Opcodes.ICONST_0, method.instructions.get(4).getOpcode()); assertEquals(Opcodes.IRETURN, method.instructions.get(5).getOpcode());
            assertSame(body, method.instructions.get(method.instructions.size() - 2));
        }
    }
    @Test void incorrectOwnerOrDescriptorCannotReceivePartialTransformation() {
        var target = target(true); target.methods.get(0).visibleAnnotations.get(0).values.set(1, PatchedDamageGuard.PROFESSION_PATCH);
        assertFalse(PatchedDamageGuard.apply(target, true)); assertEquals(2, target.methods.get(0).instructions.size());
        target = target(false); target.methods.get(0).desc = "()V"; assertFalse(PatchedDamageGuard.apply(target, false)); assertEquals(2, target.methods.get(0).instructions.size());
    }
    @Test void duplicateOrAbsentHandlersCannotBeClaimedAsGuarded() {
        var target = target(true); target.methods.add(target(true).methods.get(0)); assertFalse(PatchedDamageGuard.apply(target, true));
        assertTrue(target.methods.stream().allMatch(method -> method.instructions.size() == 2)); assertFalse(PatchedDamageGuard.apply(new ClassNode(), false));
    }
}
