package cn.saodg.integration.pfm;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** PFM's discovery filter must not consume vanilla's reference-counted palette images. */
public final class PaletteSupplierGuard {
    public static final String PALETTED_SUPPLIER = "net.minecraft.client.renderer.texture.atlas.sources.PalettedPermutations$PalettedSpriteSupplier";

    public static boolean apply(ClassNode target) {
        var candidates = target.methods.stream().filter(method -> method.name.contains("pfm$AdditionalSources")
                && method.desc.equals("(Ljava/util/function/Supplier;)Z") && (method.access & Opcodes.ACC_STATIC) != 0
                && java.util.Arrays.stream(method.instructions.toArray()).anyMatch(instruction -> instruction instanceof MethodInsnNode call
                && call.owner.equals("java/util/function/Supplier") && call.name.equals("get") && call.desc.equals("()Ljava/lang/Object;"))).toList();
        if (candidates.size() != 1) { return false; }
        var method = candidates.get(0);
        if (java.util.Arrays.stream(method.instructions.toArray()).anyMatch(instruction -> instruction instanceof LdcInsnNode constant
                && PALETTED_SUPPLIER.equals(constant.cst))) { return true; }
        var code = new InsnList(); var original = new LabelNode();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new JumpInsnNode(Opcodes.IFNULL, original));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "getClass", "()Ljava/lang/Class;", false));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getName", "()Ljava/lang/String;", false));
        code.add(new LdcInsnNode(PALETTED_SUPPLIER));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, original));
        code.add(new InsnNode(Opcodes.ICONST_0)); code.add(new InsnNode(Opcodes.IRETURN));
        code.add(original); code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insert(code); method.maxStack = Math.max(method.maxStack, 2);
        return true;
    }
    private PaletteSupplierGuard() {}
}
