package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Keep the vanilla integrated-server socket behind the authenticated Steam bridge.
 * Only installed in direct mode. No changes to global Netty or dedicated servers.
 */
public final class PortableDirectListenerTransformer implements ClassFileTransformer {
    private static final String BIND = "(Ljava/net/InetAddress;I)V";

    @Override
    public byte[] transform(Module module, ClassLoader loader, String name, Class<?> redefined,
                            ProtectionDomain domain, byte[] original) {
        if (!matches("integratedServerClasses", name)) return null;
        ClassNode node = new ClassNode(Opcodes.ASM9);
        new ClassReader(original).accept(node, 0);
        int guarded = 0;
        for (MethodNode method : node.methods) {
            if (!matches("publishServerMethods", method.name) ||
                !matches("publishServerDescriptors", method.desc) || !method.desc.endsWith(")Z")) continue;
            int calls = 0;
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode call) ||
                    call.getOpcode() != Opcodes.INVOKEVIRTUAL || !BIND.equals(call.desc)) continue;
                // Keep the original port and receiver. e4steam always opens an
                // IPv4 loopback socket, including on hosts preferring IPv6.
                InsnList change = new InsnList();
                change.add(new InsnNode(Opcodes.SWAP));
                change.add(new InsnNode(Opcodes.POP));
                change.add(new LdcInsnNode("127.0.0.1"));
                change.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/net/InetAddress",
                    "getByName", "(Ljava/lang/String;)Ljava/net/InetAddress;", false));
                change.add(new InsnNode(Opcodes.SWAP));
                method.instructions.insertBefore(call, change);
                calls++;
            }
            if (calls != 1) {
                // An unrecognized bind must not publish a wildcard listener.
                System.err.println("[PortableIdentity] Unsupported direct world listener. Publication disabled.");
                method.instructions.clear();
                method.tryCatchBlocks.clear();
                method.localVariables = null;
                method.visibleLocalVariableAnnotations = null;
                method.invisibleLocalVariableAnnotations = null;
                method.instructions.add(new InsnNode(Opcodes.ICONST_0));
                method.instructions.add(new InsnNode(Opcodes.IRETURN));
            }
            guarded++;
        }
        if (guarded == 0) {
            // JVM instrumentation ignores thrown transformer exceptions. Reject
            // the class on a broken mapping instead of using an unguarded bind.
            System.err.println("[PortableIdentity] Direct world publication mapping is missing.");
            return new byte[0];
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static boolean matches(String key, String value) {
        if (value == null || value.isBlank()) return false;
        for (String candidate : System.getProperty("minecraft.portable.identity." + key, "").split(","))
            if (candidate.trim().equals(value)) return true;
        return false;
    }
}
