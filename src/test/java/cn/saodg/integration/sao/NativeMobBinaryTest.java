package cn.saodg.integration.sao;

import cn.saodg.domain.encounter.NativeEncounterIds;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Inspect the installed binary without loading optional SAO or Minecraft gameplay classes. */
class NativeMobBinaryTest {
    @Test void approvedSaoBodiesExistInThePinnedBinaryWithModelsAndBoundedDimensions() throws Exception {
        String jarPath = System.getenv("SAODG_NATIVE_MOB_JAR");
        assumeTrue(jarPath != null && !jarPath.isBlank(), "Set SAODG_NATIVE_MOB_JAR to audit the optional SAO binary");
        try (var jar = new JarFile(Path.of(jarPath).toFile())) {
            byte[] bytes;
            try (var input = jar.getInputStream(jar.getJarEntry("cn/blockforge/generated/mod1cab0b39/SaoMonster.class"))) {
                bytes = input.readAllBytes();
            }
            assertEquals("5b0356fc643c342560027431d94b32385ad18ba633bfd89a982beace18ee63cb",
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), "Keep the production adapter's exact binary fence");
            var original = new ClassNode(); new ClassReader(bytes).accept(original, 0);
            // Only execute literal array initialization, with its fields remapped onto an Object subclass.
            // The audited binary's constructor/AI and Minecraft superclass are never loaded here.
            var constants = new ClassNode(); constants.version = Opcodes.V17;
            constants.access = Opcodes.ACC_PUBLIC; constants.name = "saodg/fixture/NativeMobConstants";
            constants.superName = "java/lang/Object";
            for (var field : original.fields) {
                if ((field.access & Opcodes.ACC_STATIC) != 0) {
                    constants.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, field.name, field.desc, null, null));
                }
            }
            var initializer = original.methods.stream().filter(m -> m.name.equals("<clinit>")).findFirst().orElseThrow();
            for (var instruction : initializer.instructions) {
                assertFalse(instruction instanceof MethodInsnNode || instruction instanceof InvokeDynamicInsnNode,
                        "Unexpected executable code in native constant initialization");
                if (instruction instanceof FieldInsnNode field) {
                    assertEquals(original.name, field.owner); field.owner = constants.name;
                }
            }
            constants.methods.add(initializer);
            var writer = new ClassWriter(0); constants.accept(writer);
            var type = new ConstantsLoader().define(writer.toByteArray());
            var ids = Arrays.asList((String[]) type.getField("IDS").get(null));
            var models = (String[]) type.getField("MODELS").get(null);
            var widths = (float[]) type.getField("BODY_WIDTHS").get(null);
            var heights = (float[]) type.getField("BODY_HEIGHTS").get(null);
            for (int i = 0; i < ids.size(); i++) {
                System.out.println("Native body: " + ids.get(i) + " width=" + widths[i] + " height=" + heights[i]);
            }
            for (String id : Stream.concat(NativeEncounterIds.ORDINARY.stream(), NativeEncounterIds.MINIBOSSES.stream())
                    .filter(id -> id.startsWith("mod_1cab0b39:")).toList()) {
                int index = ids.indexOf(id.substring(id.indexOf(':') + 1));
                assertTrue(index >= 0, "Missing native body: " + id);
                float maxWidth = NativeEncounterIds.MINIBOSSES.contains(id) ? 4 : 3;
                assertTrue(widths[index] > 0 && widths[index] <= maxWidth && heights[index] > 0 && heights[index] <= 4, id);
                assertNotNull(jar.getJarEntry("assets/mod_1cab0b39/textures/entity/monsters/" + models[index] + ".png"), id);
            }
        }
    }

    private static final class ConstantsLoader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }
}
