package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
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

    private final boolean direct;
    public LegacyDirectTransformer(boolean direct) { this.direct = direct; }

    public byte[] transform(ClassLoader loader, String name, Class<?> existing,
                            ProtectionDomain domain, byte[] original) {
        if (name == null) return null;
        boolean legacy164 = name.equals("link/e4steam/legacy164/LegacyDiscovery");
        boolean retro = name.startsWith("link/e4steam/retro/");
        boolean stop164 = name.equals("net/minecraft/class_481");
        boolean share = name.equals("net/minecraft/class_393") ||
                name.equals("net/minecraft/client/gui/GuiShareToLan") ||
                name.equals("net/minecraft/client/gui/GuiShareToLan$1") ||
                name.equals("net/minecraft/client/gui/screen/ShareToLanScreen") ||
                name.equals("net/minecraft/class_436");
        if (!retro && !share && !stop164 && (!direct || (!legacy164 && !name.equals(API) && !name.equals(MANAGER) &&
            !name.equals("net/minecraft/client/gui/ServerListEntryLanDetected") &&
            !name.equals("net/minecraft/client/gui/screen/ServerSelectionList$LanDetectedEntry")))) return null;
        ClassNode node = new ClassNode(ASM9);
        new ClassReader(original).accept(node, 0);
        boolean changed = false;
        for (MethodNode method : node.methods) {
            if (retro) {
                if (method.name.equals("showSharingReady") && method.desc.equals("(" + S + ")V"))
                    changed |= sharing(node.name, method);
            } else if (share) {
                changed |= skipPort(method);
            } else if (stop164) {
                if (method.name.equals("method_1262") && method.desc.equals("(" + S + ")V")) {
                    // lf164.1 prints this command but lacks a client chat command callback.
                    InsnList code = new InsnList();
                    LabelNode send = new LabelNode();
                    code.add(new LdcInsnNode("/e4steam stop"));
                    code.add(new VarInsnNode(ALOAD, 1));
                    code.add(new MethodInsnNode(INVOKEVIRTUAL, "java/lang/String", "equals", "(" + O + ")Z", false));
                    code.add(new JumpInsnNode(IFEQ, send));
                    code.add(new VarInsnNode(ALOAD, 1));
                    code.add(new MethodInsnNode(INVOKESTATIC, "link/e4steam/retro/RetroBootstrap",
                            "handleClientCommand", "(" + S + ")Z", false));
                    code.add(new InsnNode(POP));
                    code.add(new InsnNode(RETURN));
                    code.add(send);
                    code.add(new FrameNode(F_SAME, 0, null, 0, null));
                    method.instructions.insert(code);
                    changed = true;
                }
            } else if (name.equals(API)) {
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

    private static void message(InsnList code, String owner) {
        code.add(new LdcInsnNode(Type.getObjectType(owner)));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, "java/lang/Class", "getClassLoader", "()Ljava/lang/ClassLoader;", false));
        code.add(new MethodInsnNode(INVOKESTATIC, "minecraft/portable/identity/PortableDirectBridgeHooks",
                "openedMessage", "(Ljava/lang/ClassLoader;)" + S, false));
    }

    private static boolean sharing(String owner, MethodNode method) {
        InsnList code = method.instructions;
        if (owner.equals("link/e4steam/retro/RetroPlatform")) {
            // The plain 1.6.4 platform has no rich text controls.
            code.clear();
            if (method.localVariables != null) method.localVariables.clear();
            code.add(new VarInsnNode(ALOAD, 0));
            message(code, owner);
            code.add(new LdcInsnNode(" §c[Закрыть доступ]§r"));
            code.add(new MethodInsnNode(INVOKEVIRTUAL, "java/lang/String", "concat", "(" + S + ")" + S, false));
            code.add(new MethodInsnNode(INVOKESTATIC, "minecraft/portable/identity/LegacySharingHooks",
                    "show", "(" + O + S + ")V", false));
            code.add(new InsnNode(RETURN));
            return true;
        }

        // In the pinned rich clients the first NEW is always the literal component.
        // Replace the address, heading and invite with it. Retain the full stop control,
        // including its native click and hover handlers, and the original chat delivery.
        TypeInsnNode literal = null, stop = null;
        int output = -1;
        boolean heading = false;
        for (AbstractInsnNode i : code.toArray()) {
            if (i.getOpcode() == NEW) {
                if (literal == null) literal = (TypeInsnNode)i;
                if (!"java/lang/StringBuilder".equals(((TypeInsnNode)i).desc)) stop = (TypeInsnNode)i;
            }
            if (i instanceof LdcInsnNode) {
                Object text = ((LdcInsnNode)i).cst;
                if ("text.e4steam_minecraft.domainAssigned".equals(text)) heading = true;
                if ("text.e4steam_minecraft.clickToStop".equals(text)) {
                    if (output < 0 || stop == null || stop == literal) return false;
                    if (!stopLabel(stop, literal.desc, code)) return false;
                    InsnList replacement = new InsnList();
                    replacement.add(new TypeInsnNode(NEW, literal.desc));
                    replacement.add(new InsnNode(DUP));
                    message(replacement, owner);
                    replacement.add(new LdcInsnNode(" "));
                    replacement.add(new MethodInsnNode(INVOKEVIRTUAL, "java/lang/String", "concat", "(" + S + ")" + S, false));
                    replacement.add(new MethodInsnNode(INVOKESPECIAL, literal.desc, "<init>", "(" + S + ")V", false));
                    replacement.add(new VarInsnNode(ASTORE, output));
                    code.insertBefore(literal, replacement);
                    for (AbstractInsnNode j = literal; j != stop;) {
                        AbstractInsnNode next = j.getNext();
                        if (j.getOpcode() >= 0) code.remove(j);
                        j = next;
                    }
                    return true;
                }
            }
            if (heading && i.getOpcode() == ASTORE) {
                output = ((VarInsnNode)i).var;
                heading = false;
            }
            if (literal != null && (i instanceof JumpInsnNode || i instanceof FrameNode)) return false;
        }
        return false;
    }

    // Earlier builds format brackets around an I18n lookup, later builds
    // append them outside a styled translation. Put both inside the red,
    // clickable literal, leaving the native hover text and command alone.
    private static boolean stopLabel(TypeInsnNode stop, String literal, InsnList code) {
        String original = stop.desc;
        for (AbstractInsnNode i = stop.getNext(); i != null; i = i.getNext()) {
            if (i instanceof JumpInsnNode || i instanceof FrameNode) return false;
            if (i.getOpcode() != INVOKESPECIAL) continue;
            MethodInsnNode init = (MethodInsnNode)i;
            if (!init.owner.equals(original) || !init.name.equals("<init>")) continue;
            for (AbstractInsnNode j = stop.getNext(); j != init;) {
                AbstractInsnNode next = j.getNext();
                if (j.getOpcode() >= 0) code.remove(j);
                j = next;
            }
            stop.desc = init.owner = literal;
            init.desc = "(" + S + ")V";
            code.insertBefore(init, new InsnNode(DUP));
            code.insertBefore(init, new LdcInsnNode("§c[Закрыть доступ]§r"));
            for (AbstractInsnNode j = init.getNext(); j != null; j = j.getNext()) {
                if (j.getOpcode() == INVOKEVIRTUAL && original.equals(((MethodInsnNode)j).owner))
                    ((MethodInsnNode)j).owner = literal;
                if (j instanceof LdcInsnNode) {
                    LdcInsnNode text = (LdcInsnNode)j;
                    if (" [".equals(text.cst) || "]".equals(text.cst) || " ".equals(text.cst)) text.cst = "";
                }
            }
            return true;
        }
        return false;
    }

    // The success branch in 1.6.4 and 1.12.2 jumps to the shared final chat
    // print. Leave the failure branch and every other chat path untouched.
    private static boolean skipPort(MethodNode method) {
        if (!method.desc.endsWith(")V")) return false;
        boolean started = false, failed = false;
        JumpInsnNode success = null;
        for (AbstractInsnNode i : method.instructions.toArray()) {
            if (i instanceof LdcInsnNode) {
                Object key = ((LdcInsnNode)i).cst;
                if ("commands.publish.started".equals(key)) started = true;
                if ("commands.publish.failed".equals(key)) failed = true;
            }
            if (started && !failed && i.getOpcode() == GOTO) success = (JumpInsnNode)i;
            if (success != null && failed && i == success.label) {
                for (AbstractInsnNode j = i.getNext(); j != null; j = j.getNext()) {
                    if (j instanceof JumpInsnNode || j.getOpcode() == RETURN) return false;
                    if (j.getOpcode() != INVOKEVIRTUAL) continue;
                    MethodInsnNode print = (MethodInsnNode)j;
                    if (!print.desc.endsWith(")V") || Type.getArgumentTypes(print.desc).length != 1) continue;
                    // 1.15/1.16 still update the client after printing. Jump only
                    // over the chat call, with the same locals as its entry.
                    AbstractInsnNode next = j.getNext();
                    LabelNode target = null;
                    while (next != null && next.getOpcode() < 0) {
                        if (next instanceof LabelNode) target = (LabelNode)next;
                        if (next instanceof FrameNode) {
                            if (target == null) return false;
                            success.label = target;
                            return true;
                        }
                        next = next.getNext();
                    }
                    if (next == null) return false;
                    if (next.getOpcode() == RETURN) {
                        method.instructions.set(success, new InsnNode(RETURN));
                    } else {
                        LabelNode resume = new LabelNode();
                        method.instructions.insert(j, resume);
                        method.instructions.insert(resume, new FrameNode(F_SAME, 0, null, 0, null));
                        success.label = resume;
                    }
                    return true;
                }
            }
        }
        return false;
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
