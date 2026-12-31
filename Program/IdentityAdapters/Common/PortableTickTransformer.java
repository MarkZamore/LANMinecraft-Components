package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Only the base logical tick, including 1.6.4 intermediary and both Java 8 Forge profiles. */
public final class PortableTickTransformer implements ClassFileTransformer, Opcodes {
    private static final String HOOK = "minecraft/portable/identity/PortableTickHooks";

    public byte[] transform(ClassLoader loader, String name, Class<?> originalType,
                            ProtectionDomain domain, byte[] original) {
        if (!"net/minecraft/server/MinecraftServer".equals(name)) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        MethodNode target = null;
        for (MethodNode method : node.methods) {
            if ((method.access & (ACC_STATIC | ACC_NATIVE | ACC_ABSTRACT)) != 0) continue;
            boolean old = method.desc.equals("()V") &&
                (method.name.equals("method_3044") || method.name.equals("func_71217_p"));
            boolean current = method.desc.equals("(Ljava/util/function/BooleanSupplier;)V") &&
                (method.name.equals("tickServer") || method.name.equals("m_5705_") ||
                 method.name.equals("method_3748") || method.name.equals("func_71217_p"));
            if (!old && !current) continue;
            if (target != null) return null;
            target = method;
        }
        if (target == null) return null;
        InsnList start = new InsnList();
        start.add(new VarInsnNode(ALOAD, 0));
        start.add(new MethodInsnNode(INVOKESTATIC, HOOK, "begin", "(Ljava/lang/Object;)V", false));
        target.instructions.insert(start);
        for (AbstractInsnNode exit : target.instructions.toArray()) {
            if (exit.getOpcode() == RETURN)
                target.instructions.insertBefore(exit, new MethodInsnNode(INVOKESTATIC, HOOK, "end", "()V", false));
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
