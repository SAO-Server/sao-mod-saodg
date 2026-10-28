package cn.saodg.integration.ftb;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

class FtbServerDtoGuardTest {
    private ClassNode target() {
        var node = new ClassNode(); var method = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "saoConnectedPlayerId", "(Lnet/minecraft/client/Minecraft;)Ljava/util/UUID;", null, null);
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, "net/minecraft/client/Minecraft", "f_91074_", "Lnet/minecraft/client/player/LocalPlayer;"));
        method.instructions.add(new InsnNode(Opcodes.ARETURN)); node.methods.add(method);
        var sync = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "forSyncing", "()V", null, null); sync.instructions.add(new InsnNode(Opcodes.RETURN)); node.methods.add(sync); return node;
    }
    @Test void dedicatedClientHelperIsExplicitlyUnavailableButSyncBodyIsUnchanged() {
        var node = target(); var sync = node.methods.get(1); var original = sync.instructions.getFirst();
        assertTrue(FtbServerDtoGuard.apply(node)); assertSame(original, sync.instructions.getFirst());
        assertEquals(1, sync.instructions.size()); assertEquals(Opcodes.ATHROW, node.methods.get(0).instructions.getLast().getOpcode());
        for (var instruction : node.methods.get(0).instructions) { assertFalse(instruction instanceof FieldInsnNode); }
    }
    @Test void unknownSignatureAndMissingClientAccessAreRejected() {
        var node = target(); node.methods.get(0).desc = "()V"; assertFalse(FtbServerDtoGuard.apply(node)); assertEquals(3, node.methods.get(0).instructions.size());
        node = target(); node.methods.get(0).instructions.clear(); node.methods.get(0).instructions.add(new InsnNode(Opcodes.ARETURN)); assertFalse(FtbServerDtoGuard.apply(node)); assertEquals(1, node.methods.get(0).instructions.size());
    }
    @Test void duplicateHelperCannotBePartiallyRewritten() {
        var node = target(); node.methods.add(target().methods.get(0)); assertFalse(FtbServerDtoGuard.apply(node));
        assertEquals(3, node.methods.get(0).instructions.size()); assertEquals(3, node.methods.get(2).instructions.size());
    }
}
