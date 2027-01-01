package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Intermediary ChatScreen in Legacy Fabric 1.6.4. */
public final class LegacySharingTransformer implements ClassFileTransformer, Opcodes {
    private static final String HOOK = "minecraft/portable/identity/LegacySharingHooks";

    public byte[] transform(ClassLoader loader, String name, Class<?> existing,
                            ProtectionDomain domain, byte[] original) {
        if (!"net/minecraft/class_359".equals(name)) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        if (!"net/minecraft/class_388".equals(node.superName)) return null;
        boolean click = false, hover = false;
        for (MethodNode method : node.methods) {
            if (method.name.equals("method_1026") && method.desc.equals("(III)V")) {
                InsnList guard = new InsnList();
                LabelNode ordinary = new LabelNode();
                guard.add(new VarInsnNode(ALOAD, 0));
                guard.add(new VarInsnNode(ILOAD, 3));
                guard.add(new MethodInsnNode(INVOKESTATIC, HOOK, "click", "(Ljava/lang/Object;I)Z", false));
                guard.add(new JumpInsnNode(IFEQ, ordinary));
                guard.add(new InsnNode(RETURN));
                guard.add(ordinary);
                guard.add(new FrameNode(F_SAME, 0, null, 0, null));
                method.instructions.insert(guard);
                click = true;
            }
            if (method.name.equals("method_1025") && method.desc.equals("(IIF)V")) {
                for (AbstractInsnNode exit : method.instructions.toArray()) {
                    if (exit.getOpcode() != RETURN) continue;
                    InsnList tooltip = new InsnList();
                    tooltip.add(new VarInsnNode(ALOAD, 0));
                    tooltip.add(new VarInsnNode(ILOAD, 1));
                    tooltip.add(new VarInsnNode(ILOAD, 2));
                    tooltip.add(new MethodInsnNode(INVOKESTATIC, HOOK, "hover", "(Ljava/lang/Object;II)V", false));
                    method.instructions.insertBefore(exit, tooltip);
                    hover = true;
                }
            }
        }
        if (!click || !hover) return null;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
