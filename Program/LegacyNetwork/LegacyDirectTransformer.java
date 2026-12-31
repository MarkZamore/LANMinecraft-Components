package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** These profiles ship their own Steam discovery and loopback-only listener.
 * Preserve their mappings, publication owner checks and LAN duplicate filters.
 */
public final class LegacyDirectTransformer implements ClassFileTransformer, Opcodes {
    private static final String API = "com/codedisaster/steamworks/SteamMatchmaking";
    private static final String MANAGER = "link/e4steam/steam/SteamLobbyManager";
    private static final String ID = "Lcom/codedisaster/steamworks/SteamID;";
    private static final String HOOK = "minecraft/portable/identity/LegacyDirectHooks";
    private static final String S = "Ljava/lang/String;";
    private static final String O = "Ljava/lang/Object;";

    public byte[] transform(ClassLoader loader, String name, Class<?> existing,
                            ProtectionDomain domain, byte[] original) {
        if (name == null) return null;
        boolean legacy164 = name.equals("link/e4steam/legacy164/LegacyDiscovery");
        if (!legacy164 && !name.equals(API) && !name.equals(MANAGER) &&
            !name.equals("net/minecraft/client/gui/ServerListEntryLanDetected") &&
            !name.equals("net/minecraft/client/gui/screen/ServerSelectionList$LanDetectedEntry")) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        boolean changed = false;
        for (MethodNode method : node.methods) {
            if (name.equals(API)) {
                if (method.name.equals("setLobbyData") && method.desc.equals("(" + ID + S + S + ")Z")) {
                    InsnList code = triple();
                    code.add(new VarInsnNode(ALOAD, 3));
                    code.add(call("publish", "(" + O + O + S + S + ")" + S));
                    code.add(new VarInsnNode(ASTORE, 3));
                    method.instructions.insert(code);
                    changed = true;
                } else if (method.name.equals("getLobbyData") && method.desc.equals("(" + ID + S + ")" + S)) {
                    for (AbstractInsnNode exit : method.instructions.toArray()) {
                        if (exit.getOpcode() != ARETURN) continue;
                        InsnList code = triple();
                        code.add(call("read", "(" + S + O + O + S + ")" + S));
                        method.instructions.insertBefore(exit, code);
                        changed = true;
                    }
                }
            } else if (name.equals(MANAGER)) {
                if (!method.name.equals("requestJoin") || !method.desc.equals("(" + ID + ID + "Z)Z")) continue;
                InsnList code = new InsnList();
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new FieldInsnNode(GETFIELD, MANAGER, "matchmaking", "L" + API + ";"));
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(new VarInsnNode(ALOAD, 2));
                code.add(new VarInsnNode(ILOAD, 3));
                code.add(call("select", "(" + O + O + O + "Z)Z"));
                LabelNode allowed = new LabelNode();
                code.add(new JumpInsnNode(IFNE, allowed));
                code.add(new InsnNode(ICONST_0));
                code.add(new InsnNode(IRETURN));
                code.add(allowed);
                code.add(new FrameNode(F_SAME, 0, null, 0, null));
                method.instructions.insert(code);
                changed = true;
            } else if (legacy164 ? method.name.equals("displayAddress") :
                       method.name.contains("e4steam$showSteamTransport") || method.name.contains("e4steam$drawSteamWorld")) {
                for (AbstractInsnNode insn : method.instructions.toArray()) {
                    if (insn instanceof LdcInsnNode && "Steam".equals(((LdcInsnNode) insn).cst)) {
                        method.instructions.set(insn, call("label", "()" + S));
                        changed = true;
                    }
                }
            }
        }
        if (!changed) return null;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static InsnList triple() {
        InsnList code = new InsnList();
        for (int index = 0; index < 3; index++) code.add(new VarInsnNode(ALOAD, index));
        return code;
    }
    private static MethodInsnNode call(String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, HOOK, name, desc, false);
    }
}
