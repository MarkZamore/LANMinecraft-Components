package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Observe the typed events already dispatched by steamworks4j. Preserve the
 * original callback, including unrelated tickets (for example dedicated servers).
 */
public final class PortableTicketTransformer implements ClassFileTransformer, Opcodes {
    private static final String PKG = "com/codedisaster/steamworks/";
    private static final String HOOK = "minecraft/portable/identity/PortableTicketHooks";

    public byte[] transform(ClassLoader loader, String name, Class<?> existing, ProtectionDomain domain, byte[] original) {
        if (!(PKG + "SteamUserCallbackAdapter").equals(name)) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        int issued = 0, validated = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.getOpcode() != INVOKEINTERFACE || !(PKG + "SteamUserCallback").equals(call.owner)) continue;
                boolean ticket = call.name.equals("onAuthSessionTicket") &&
                    call.desc.equals("(L" + PKG + "SteamAuthTicket;L" + PKG + "SteamResult;)V");
                boolean validate = call.name.equals("onValidateAuthTicket") &&
                    call.desc.equals("(L" + PKG + "SteamID;L" + PKG + "SteamAuth$AuthSessionResponse;L" + PKG + "SteamID;)V");
                if (!ticket && !validate) continue;
                InsnList code = new InsnList();
                if (validate) code.add(new VarInsnNode(ASTORE, method.maxLocals));
                code.add(new InsnNode(DUP2));
                code.add(new MethodInsnNode(INVOKESTATIC, HOOK, ticket ? "issued" : "validated",
                    "(Ljava/lang/Object;Ljava/lang/Object;)V", false));
                if (validate) code.add(new VarInsnNode(ALOAD, method.maxLocals++));
                method.instructions.insertBefore(call, code);
                if (ticket) issued++; else validated++;
            }
        }
        if (issued != 1 || validated != 1) return null;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
