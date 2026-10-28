package cn.saodg.integration.ftb;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** The pinned shared sync DTO must not verify a client-only UUID helper on a dedicated server. */
public final class FtbServerDtoGuard {
    public static final String TARGET = "dev.ftb.mods.ftbteams.data.ClientTeamManagerImpl";
    public static final String HASH = "91d42c27d520148452bc335b29b47f58b47bc84d6933b87417c087e0250c8277";
    public static boolean apply(ClassNode target) {
        var methods = target.methods.stream().filter(method -> method.name.equals("saoConnectedPlayerId")).toList();
        if (methods.size() != 1) { return false; }
        var method = methods.get(0);
        if (!method.desc.equals("(Lnet/minecraft/client/Minecraft;)Ljava/util/UUID;") || (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) { return false; }
        boolean clientField = false;
        for (var instruction : method.instructions) {
            if (instruction instanceof FieldInsnNode field && field.desc.equals("Lnet/minecraft/client/player/LocalPlayer;")) { clientField = true; }
        }
        if (!clientField) { return false; }
        method.instructions.clear(); method.tryCatchBlocks.clear(); if (method.localVariables != null) { method.localVariables.clear(); }
        method.visibleLocalVariableAnnotations = null; method.invisibleLocalVariableAnnotations = null;
        method.instructions.add(new TypeInsnNode(Opcodes.NEW, "java/lang/UnsupportedOperationException"));
        method.instructions.add(new InsnNode(Opcodes.DUP));
        method.instructions.add(new LdcInsnNode("Client UUID lookup is unavailable on a dedicated server"));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/UnsupportedOperationException", "<init>", "(Ljava/lang/String;)V", false));
        method.instructions.add(new InsnNode(Opcodes.ATHROW)); method.maxStack = 3; method.maxLocals = 1;
        return true;
    }
    private FtbServerDtoGuard() {}
}
