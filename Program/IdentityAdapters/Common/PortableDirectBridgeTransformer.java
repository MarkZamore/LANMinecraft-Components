package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Attaches after e4steam authorizes a peer and creates its authenticated local socket. */
public final class PortableDirectBridgeTransformer implements ClassFileTransformer, Opcodes {
    private static final String TARGET = "link/e4steam/steam/SteamConnectionBridge";
    private static final String RUNTIME = "link/e4steam/steam/SteamBridgeRuntime";
    private static final String HOOK = "minecraft/portable/identity/PortableDirectBridgeHooks";
    private static final String BRIDGE = HOOK + "$Bridge";
    private static final String ARG = "(L" + BRIDGE + ";";

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined,
                            ProtectionDomain domain, byte[] original) {
        if (!TARGET.equals(name) || System.getProperty("lanminecraft.route", "").trim().isEmpty()) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        MethodNode start = find(node, "start", "()V");
        MethodNode data = find(node, "acceptSteamData", "([B)V");
        MethodNode close = find(node, "close", "(Z)V");
        if (start == null || data == null || close == null ||
            find(node, "isClosed", "()Z") == null ||
            !field(node, "runtime", "L" + RUNTIME + ";") ||
            !field(node, "remoteSteamId", "J") || !field(node, "socket", "Ljava/net/Socket;") ||
            !field(node, "hostSide", "Z")) {
            System.err.println("[LANMinecraft] Unsupported Steam bridge. Direct networking unavailable.");
            return null;
        }

        // Make the bridge itself the callback. Forge modules don't have to expose
        // any private fields, and the bootstrap hooks never reference mod classes.
        node.interfaces.add(BRIDGE);
        start.name = "lmSteam";
        start.access = ACC_PUBLIC | ACC_SYNTHETIC;
        MethodNode wrapper = add(node, "start", "()V");
        InsnList code = wrapper.instructions;
        code.add(new VarInsnNode(ALOAD, 0));
        read(code, "socket", "Ljava/net/Socket;");
        read(code, "remoteSteamId", "J");
        read(code, "hostSide", "Z");
        read(code, "runtime", "L" + RUNTIME + ";");
        code.add(new MethodInsnNode(INVOKESTATIC, HOOK, "begin",
                ARG + "Ljava/net/Socket;JZLjava/lang/Object;)V", false));
        code.add(new InsnNode(RETURN));

        code = add(node, "lmAbort", "()V").instructions;
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new InsnNode(ICONST_1));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, TARGET, "close", "(Z)V", false));
        code.add(new InsnNode(RETURN));
        code = add(node, "lmClosed", "()Z").instructions;
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, TARGET, "isClosed", "()Z", false));
        code.add(new InsnNode(IRETURN));
        code = add(node, "lmSend", "([B)Z").instructions;
        read(code, "runtime", "L" + RUNTIME + ";");
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new VarInsnNode(ALOAD, 1));
        code.add(new MethodInsnNode(INVOKEINTERFACE, RUNTIME, "sendData", "(L" + TARGET + ";[B)Z", true));
        code.add(new InsnNode(IRETURN));

        code = new InsnList();
        LabelNode normal = new LabelNode();
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new VarInsnNode(ALOAD, 1));
        read(code, "runtime", "L" + RUNTIME + ";");
        code.add(new MethodInsnNode(INVOKESTATIC, HOOK, "receive", ARG + "[BLjava/lang/Object;)Z", false));
        code.add(new JumpInsnNode(IFEQ, normal));
        code.add(new InsnNode(RETURN));
        code.add(normal);
        code.add(new FrameNode(F_SAME, 0, null, 0, null));
        data.instructions.insert(code);

        for (AbstractInsnNode i : close.instructions.toArray()) {
            if (i.getOpcode() != RETURN) continue;
            code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new MethodInsnNode(INVOKESTATIC, HOOK, "end", ARG + ")V", false));
            close.instructions.insertBefore(i, code);
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static MethodNode add(ClassNode node, String name, String descriptor) {
        MethodNode method = new MethodNode(ACC_PUBLIC | ACC_SYNTHETIC, name, descriptor, null, null);
        node.methods.add(method);
        return method;
    }

    private static void read(InsnList code, String name, String desc) {
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, TARGET, name, desc));
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode m : node.methods) if (m.name.equals(name) && m.desc.equals(desc)) return m;
        return null;
    }

    private static boolean field(ClassNode node, String name, String desc) {
        for (FieldNode f : node.fields) if (f.name.equals(name) && f.desc.equals(desc)) return true;
        return false;
    }
}
