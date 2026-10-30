package cn.saodg.integration.pfm;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class PaletteSupplierGuardTest {
    @Test void transformedPredicateLeavesPaletteImagesForVanillaAndStillEvaluatesOrdinarySuppliers() throws Exception {
        var target = fixture();
        assertTrue(PaletteSupplierGuard.apply(target));
        int size = target.methods.get(0).instructions.size();
        assertTrue(PaletteSupplierGuard.apply(target));
        assertEquals(size, target.methods.get(0).instructions.size());
        var loader = new FixtureLoader();
        Class<?> palette = loader.define(paletteFixture());
        Class<?> transformed = loader.define(target);
        var predicate = transformed.getMethod("lambda$pfm$AdditionalSources$1", Supplier.class);
        // This fixture's get() throws: the patched filter must return without consuming it.
        assertEquals(false, predicate.invoke(null, palette.getConstructor().newInstance()));
        var calls = new AtomicInteger();
        Supplier<Object> ordinary = () -> { calls.incrementAndGet(); return new Object(); };
        assertEquals(true, predicate.invoke(null, ordinary));
        assertEquals(1, calls.get());
    }

    @Test void missingOrAmbiguousDiscoveryMethodsAreRejectedBeforeMutation() {
        var target = fixture();
        target.methods.get(0).name = "unrelated";
        assertFalse(PaletteSupplierGuard.apply(target));
        target = fixture();
        var second = fixture().methods.get(0); second.name = "lambda$pfm$AdditionalSources$9";
        target.methods.add(second);
        int original = target.methods.get(0).instructions.size();
        assertFalse(PaletteSupplierGuard.apply(target));
        assertEquals(original, target.methods.get(0).instructions.size());
        assertEquals(original, target.methods.get(1).instructions.size());
    }

    private static ClassNode fixture() {
        var type = new ClassNode(); type.version = Opcodes.V17; type.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER;
        type.name = "saodg/fixture/PaletteAtlas"; type.superName = "java/lang/Object";
        var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "lambda$pfm$AdditionalSources$1", "(Ljava/util/function/Supplier;)Z", null, null);
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true));
        method.instructions.add(new InsnNode(Opcodes.POP)); method.instructions.add(new InsnNode(Opcodes.ICONST_1));
        method.instructions.add(new InsnNode(Opcodes.IRETURN)); method.maxLocals = 1; method.maxStack = 1;
        type.methods.add(method); return type;
    }

    private static ClassNode paletteFixture() {
        var type = new ClassNode(); type.version = Opcodes.V17; type.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER;
        type.name = PaletteSupplierGuard.PALETTED_SUPPLIER.replace('.', '/'); type.superName = "java/lang/Object";
        type.interfaces.add("java/util/function/Supplier");
        var constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(Opcodes.RETURN)); constructor.maxLocals = 1; constructor.maxStack = 1;
        type.methods.add(constructor);
        var get = new MethodNode(Opcodes.ACC_PUBLIC, "get", "()Ljava/lang/Object;", null, null);
        get.instructions.add(new TypeInsnNode(Opcodes.NEW, "java/lang/IllegalStateException")); get.instructions.add(new InsnNode(Opcodes.DUP));
        get.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "()V", false));
        get.instructions.add(new InsnNode(Opcodes.ATHROW)); get.maxLocals = 1; get.maxStack = 2; type.methods.add(get);
        return type;
    }

    private static final class FixtureLoader extends ClassLoader {
        Class<?> define(ClassNode node) {
            var writer = new ClassWriter(0); node.accept(writer); byte[] bytes = writer.toByteArray();
            return defineClass(node.name.replace('/', '.'), bytes, 0, bytes.length);
        }
    }
}
