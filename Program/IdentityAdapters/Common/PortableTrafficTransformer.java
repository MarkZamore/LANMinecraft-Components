package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Observes the real bridge byte streams without changing e4steam's send decisions. */
public final class PortableTrafficTransformer implements ClassFileTransformer, Opcodes {
    private static final String PREFIX = "link/e4steam/steam/";
    private static final String BRIDGE = PREFIX + "SteamConnectionBridge";
    private static final String RUNTIME = PREFIX + "SteamRuntime";
    private static final String TRANSPORT = PREFIX + "SteamNetworkingMessagesTransport";
    private static final String HOOKS = "minecraft/portable/identity/PortableTrafficHooks";

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined,
                            ProtectionDomain domain, byte[] original) {
        if (!BRIDGE.equals(name) && !RUNTIME.equals(name)) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        if (!(BRIDGE.equals(name) ? bridge(node) : runtime(node))) return null;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private boolean bridge(ClassNode node) {
        MethodNode start = method(node, "start", "()V");
        MethodNode close = method(node, "close", "(Z)V");
        MethodNode out = method(node, "sendDataWithBackpressure", "([B)V");
        MethodNode in = method(node, "writeLoop", "()V");
        if (start == null || close == null || out == null || in == null ||
                method(node, "isClosed", "()Z") == null ||
                !field(node, "remoteSteamId", "J") || !field(node, "hostSide", "Z") ||
                !field(node, "connectionId", "I")) return false;
        InsnList init = new InsnList();
        init.add(new VarInsnNode(ALOAD, 0));
        read(init, "remoteSteamId", "J");
        read(init, "connectionId", "I");
        read(init, "hostSide", "Z");
        init.add(hook("opened", "(Ljava/lang/Object;JIZ)V"));
        init.add(new VarInsnNode(ALOAD, 0));
        init.add(new VarInsnNode(ALOAD, 0));
        init.add(new MethodInsnNode(INVOKEVIRTUAL, BRIDGE, "isClosed", "()Z", false));
        init.add(hook("ifClosed", "(Ljava/lang/Object;Z)V"));
        start.instructions.insert(init);

        for (AbstractInsnNode i : close.instructions.toArray()) {
            if (i.getOpcode() != RETURN) continue;
            InsnList code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(hook("closed", "(Ljava/lang/Object;)V"));
            close.instructions.insertBefore(i, code);
        }

        for (AbstractInsnNode i : out.instructions.toArray()) {
            if (i.getOpcode() != RETURN) continue;
            InsnList code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new VarInsnNode(ALOAD, 1));
            code.add(new InsnNode(ARRAYLENGTH));
            code.add(new InsnNode(ICONST_1));
            code.add(hook("bytes", "(Ljava/lang/Object;IZ)V"));
            out.instructions.insertBefore(i, code);
        }
        // The original writer only consumes actual game bytes. Direct mode
        // sends one private control frame over Steam which must not be counted.
        int calls = 0;
        for (AbstractInsnNode i : in.instructions.toArray()) {
            if (!(i instanceof MethodInsnNode)) continue;
            MethodInsnNode write = (MethodInsnNode) i;
            if (!write.owner.equals("java/io/OutputStream") ||
                    !write.name.equals("write") || !write.desc.equals("([B)V")) continue;
            InsnList code = new InsnList();
            code.add(new InsnNode(DUP));
            code.add(new InsnNode(ARRAYLENGTH));
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new InsnNode(SWAP));
            code.add(new InsnNode(ICONST_0));
            code.add(hook("bytes", "(Ljava/lang/Object;IZ)V"));
            in.instructions.insertBefore(i, code);
            calls++;
        }
        return calls == 1;
    }

    private boolean runtime(ClassNode node) {
        MethodNode tick = method(node, "cleanupGracefulBridgeClosures", "(J)V");
        if (tick == null || !field(node, "transport", "L" + TRANSPORT + ";")) return false;
        node.interfaces.add(HOOKS + "$Reader");
        MethodNode status = new MethodNode(ACC_PUBLIC | ACC_SYNTHETIC, "lmStatus", "(J)Ljava/lang/String;", null, null);
        node.methods.add(status);
        InsnList code = status.instructions;
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, RUNTIME, "transport", "L" + TRANSPORT + ";"));
        LabelNode present = new LabelNode();
        code.add(new InsnNode(DUP));
        code.add(new JumpInsnNode(IFNONNULL, present));
        code.add(new InsnNode(POP));
        code.add(new InsnNode(ACONST_NULL));
        code.add(new InsnNode(ARETURN));
        code.add(present);
        code.add(new FrameNode(F_SAME1, 0, null, 1, new Object[]{TRANSPORT}));
        code.add(new VarInsnNode(LLOAD, 1));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, TRANSPORT, "diagnosticState", "(J)Ljava/lang/String;", false));
        code.add(new InsnNode(ARETURN));
        code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(hook("onWorker", "(L" + HOOKS + "$Reader;)V"));
        tick.instructions.insert(code);
        return true;
    }

    private static MethodInsnNode hook(String method, String descriptor) {
        return new MethodInsnNode(INVOKESTATIC, HOOKS, method, descriptor, false);
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        for (MethodNode m : node.methods) if (m.name.equals(name) && m.desc.equals(descriptor)) return m;
        return null;
    }

    private static boolean field(ClassNode node, String name, String descriptor) {
        for (FieldNode f : node.fields) if (f.name.equals(name) && f.desc.equals(descriptor)) return true;
        return false;
    }

    private static void read(InsnList code, String name, String descriptor) {
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, BRIDGE, name, descriptor));
    }
}
