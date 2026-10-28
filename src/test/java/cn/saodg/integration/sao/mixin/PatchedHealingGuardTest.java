package cn.saodg.integration.sao.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PatchedHealingGuardTest {
    private ClassNode target() {
        var target = new ClassNode(); String player = "Lnet/minecraft/server/level/ServerPlayer;";
        for (String name : List.of("sao_selfHeal", "sao_shamanPassive", "sao_partyHealing")) {
            var method = new MethodNode(Opcodes.ACC_STATIC, "redirect$abc000$" + name, name.equals("sao_partyHealing") ? "(" + player + "F" + player + "Lnet/minecraft/world/phys/Vec3;DF)V" : "(" + player + "F)V", null, null);
            var owner = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;"); owner.values = new ArrayList<>(List.of("mixin", PatchedHealingGuard.PATCH)); method.visibleAnnotations = List.of(owner);
            method.instructions.add(new InsnNode(Opcodes.RETURN)); target.methods.add(method);
        }
        return target;
    }
    @Test void guardsPreserveEveryOriginalInstructionAndUseTheCorrectCasterSlot() {
        var target = target(); var bodies = target.methods.stream().map(method -> method.instructions.getFirst()).toList();
        assertTrue(PatchedHealingGuard.apply(target));
        for (int i = 0; i < target.methods.size(); i++) {
            var method = target.methods.get(i);
            assertEquals(method.name.endsWith("$sao_partyHealing") ? 2 : 0, ((VarInsnNode) method.instructions.getFirst()).var);
            assertEquals(0, ((VarInsnNode) method.instructions.get(1)).var);
            assertEquals("support", ((MethodInsnNode) method.instructions.get(2)).name);
            assertEquals(Opcodes.IFNE, method.instructions.get(3).getOpcode());
            assertSame(bodies.get(i), method.instructions.getLast(), "The existing owner body remains intact after the conditional early return");
        }
    }
    @Test void changedDescriptorIsRejectedBeforeAnyMethodIsMutated() {
        var target = target(); target.methods.get(2).desc = "()V";
        assertFalse(PatchedHealingGuard.apply(target)); assertTrue(target.methods.stream().allMatch(method -> method.instructions.size() == 1));
    }
    @Test void unknownOwnerAndMissingHandlerAreRejectedWithoutPartialGuards() {
        var target = target(); target.methods.get(1).visibleAnnotations.get(0).values.set(1, "another.mod.UnreviewedMixin");
        assertFalse(PatchedHealingGuard.apply(target)); assertTrue(target.methods.stream().allMatch(method -> method.instructions.size() == 1));
        target = target(); target.methods.remove(1); assertFalse(PatchedHealingGuard.apply(target)); assertTrue(target.methods.stream().allMatch(method -> method.instructions.size() == 1));
    }
}
