package minecraft.portable.identity;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Publishes and displays transient Steam worlds through native Minecraft entry points. */
public final class PortableSteamDiscoveryTransformer implements ClassFileTransformer {
    private static final String HOOKS = "minecraft/portable/identity/PortableSteamDiscoveryHooks";

    @Override
    public byte[] transform(Module module, ClassLoader loader, String name, Class<?> redefined,
                            ProtectionDomain domain, byte[] original) {
        if (!Boolean.getBoolean("minecraft.portable.identity.steamDiscoveryEnabled")) return null;
        if ("link/e4steam/steam/SteamSession".equals(name)) return transformReady(original);
        if (name != null && (matches("publishCommandClasses", name.replace('/', '.')) ||
                matches("publishCommandClasses", name))) return transformSuccess(original);
        if (name != null && (matches("chatComponentClasses", name.replace('/', '.')) ||
                matches("chatComponentClasses", name))) return transformChat(original);
        if (isPublicationTarget(name)) return transformPublication(name, original);
        if (!Boolean.parseBoolean(System.getProperty("minecraft.portable.identity.steamDiscoveryClientEnabled", "true"))) return null;
        boolean listTarget = matches("steamDiscoveryLanListClasses", name);
        if (!listTarget && !matches("steamDiscoveryScreenClasses", name)) return null;
        ClassNode node = new ClassNode(Opcodes.ASM9);
        new ClassReader(original).accept(node, 0);
        if (listTarget) {
            int filtered = 0;
            for (MethodNode method : node.methods) {
                if (!matches("steamDiscoveryLanAddMethods", method.name) ||
                    !matches("steamDiscoveryLanAddDescriptors", method.desc)) continue;
                InsnList hook = new InsnList();
                LabelNode ordinary = new LabelNode();
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(call("nativeDiscoveryManaged", "(Ljava/lang/Object;)Z"));
                hook.add(new JumpInsnNode(Opcodes.IFEQ, ordinary));
                hook.add(new InsnNode(Opcodes.RETURN));
                hook.add(ordinary);
                hook.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                method.instructions.insert(hook);
                filtered++;
            }
            if (filtered != 1) throw new IllegalStateException("Unsupported native automatic LAN add method.");
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        }
        int initialized = 0, removed = 0, joined = 0;
        for (MethodNode method : node.methods) {
            if (matches("steamDiscoveryInitMethods", method.name) && method.desc.equals("()V")) {
                // As with LAN publishing, let vanilla and mod screen widgets
                // initialize before observing the finished screen.
                for (AbstractInsnNode instruction : method.instructions.toArray()) {
                    if (instruction.getOpcode() != Opcodes.RETURN) continue;
                    InsnList hook = new InsnList();
                    hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    hook.add(call("begin", "(Ljava/lang/Object;)V"));
                    method.instructions.insertBefore(instruction, hook);
                    initialized++;
                }
            } else if (matches("steamDiscoveryRemovedMethods", method.name) && method.desc.equals("()V")) {
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(call("end", "(Ljava/lang/Object;)V"));
                method.instructions.insert(hook);
                removed++;
            } else if (matches("steamDiscoveryJoinMethods", method.name) &&
                       matches("steamDiscoveryJoinDescriptors", method.desc)) {
                InsnList hook = new InsnList();
                LabelNode vanilla = new LabelNode();
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
                hook.add(call("join", "(Ljava/lang/Object;Ljava/lang/Object;)Z"));
                hook.add(new JumpInsnNode(Opcodes.IFEQ, vanilla));
                hook.add(new InsnNode(Opcodes.RETURN));
                hook.add(vanilla);
                hook.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                method.instructions.insert(hook);
                joined++;
            }
        }
        if (initialized == 0 || removed != 1 || joined != 1)
            throw new IllegalStateException("Unsupported multiplayer screen for Steam discovery.");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        System.out.println("[PortableIdentity] Patched multiplayer Steam discovery.");
        return writer.toByteArray();
    }

    private static MethodInsnNode call(String name, String descriptor) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, name, descriptor, false);
    }

    // Keep e4steam's STARTED/current-session guard, stop action and failure path.
    private static byte[] transformReady(byte[] original) {
        ClassNode node = new ClassNode(Opcodes.ASM9);
        new ClassReader(original).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("showReadyMessage") || !method.desc.equals("(Ljava/lang/String;)V")) continue;
            int privateHeading = 0, publicHeading = 0;
            boolean stop = false, guarded = false;
            LdcInsnNode invite = null, bracket = null;
            MethodInsnNode append = null;
            String key = "";
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof LdcInsnNode constant && constant.cst instanceof String value) {
                    key = value;
                    if (key.equals("text.e4steam_minecraft.inviteFriends")) invite = constant;
                    if (key.equals(" [")) bracket = constant;
                }
                if (!(insn instanceof MethodInsnNode invoke) || invoke.getOpcode() != Opcodes.INVOKESTATIC ||
                        !invoke.owner.equals("link/e4steam/Mirror")) continue;
                if (invoke.name.equals("addMessageIf")) guarded = true;
                if (invoke.name.equals("append")) append = invoke;
                if (!invoke.name.equals("translatable") ||
                        !invoke.desc.startsWith("(Ljava/lang/String;[Ljava/lang/Object;)L")) continue;
                if (key.equals("text.e4steam_minecraft.clickToStop")) {
                    literal(method, invoke, "§c[Закрыть доступ]§r");
                    stop = true;
                    continue;
                }
                if (key.equals("text.e4steam_minecraft.privateLobbyReady")) privateHeading++;
                else if (key.equals("text.e4steam_minecraft.domainAssigned")) publicHeading++;
                else continue;
                InsnList heading = new InsnList();
                heading.add(new InsnNode(Opcodes.POP2)); // translation key and arguments
                heading.add(new LdcInsnNode(Type.getObjectType(node.name)));
                heading.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getClassLoader",
                        "()Ljava/lang/ClassLoader;", false));
                heading.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "minecraft/portable/identity/PortableDirectBridgeHooks", "openedMessage",
                        "(Ljava/lang/ClassLoader;)Ljava/lang/String;", false));
                method.instructions.insertBefore(invoke, heading);
                invoke.name = "literal";
                invoke.desc = "(Ljava/lang/String;)" + Type.getReturnType(invoke.desc).getDescriptor();
            }
            if (privateHeading != 1 || publicHeading != 1 || !stop || !guarded ||
                    invite == null || bracket == null || append == null || !stopTooltip(node)) return null;

            // Reuse the already styled stop component. Both brackets now carry the same
            // click and hover events. Only the straight-line suffix construction changes.
            if (!(previous(invite) instanceof VarInsnNode close) || close.getOpcode() != Opcodes.ASTORE ||
                    !(previous(bracket) instanceof VarInsnNode title) || title.getOpcode() != Opcodes.ALOAD ||
                    !(nextInstruction(bracket) instanceof MethodInsnNode text) || !text.name.equals("literal") ||
                    method.instructions.indexOf(invite) >= method.instructions.indexOf(bracket) ||
                    method.instructions.indexOf(bracket) >= method.instructions.indexOf(append)) return null;
            InsnList suffix = new InsnList();
            suffix.add(new VarInsnNode(Opcodes.ALOAD, title.var));
            suffix.add(new LdcInsnNode(" "));
            suffix.add(text.clone(null));
            suffix.add(append.clone(null));
            suffix.add(new VarInsnNode(Opcodes.ALOAD, close.var));
            method.instructions.insertBefore(invite, suffix);
            for (AbstractInsnNode cursor = invite; cursor != append;) {
                AbstractInsnNode next = cursor.getNext();
                if (cursor instanceof JumpInsnNode || cursor instanceof FrameNode) return null;
                if (cursor.getOpcode() >= 0) method.instructions.remove(cursor);
                cursor = next;
            }
            node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL |
                    Opcodes.ACC_SYNTHETIC, "lanminecraftOpenedMessage", "Z", null, 1));
            return write(node);
        }
        return null;
    }

    private static AbstractInsnNode previous(AbstractInsnNode insn) {
        do { insn = insn.getPrevious(); } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }

    private static AbstractInsnNode nextInstruction(AbstractInsnNode insn) {
        do { insn = insn.getNext(); } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }

    private static boolean stopTooltip(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (!method.name.startsWith("lambda$showReadyMessage$")) continue;
            boolean command = false, tooltip = false;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof LdcInsnNode constant) {
                    if ("/e4steam stop".equals(constant.cst)) command = true;
                    tooltip = "text.e4steam_minecraft.stopSharingHelp".equals(constant.cst);
                }
                if (command && tooltip && insn instanceof MethodInsnNode invoke &&
                        invoke.owner.equals("link/e4steam/Mirror") && invoke.name.equals("translatable")) {
                    literal(method, invoke, "Нажмите, чтобы закрыть доступ");
                    return true;
                }
            }
        }
        return false;
    }

    private static void literal(MethodNode method, MethodInsnNode invoke, String value) {
        method.instructions.insertBefore(invoke, new InsnNode(Opcodes.POP2));
        method.instructions.insertBefore(invoke, new LdcInsnNode(value));
        invoke.name = "literal";
        invoke.desc = "(Ljava/lang/String;)" + Type.getReturnType(invoke.desc).getDescriptor();
    }

    // Remember the exact native success object, never localized text or a chat substring.
    private static byte[] transformSuccess(byte[] original) {
        ClassNode node = new ClassNode(Opcodes.ASM9);
        new ClassReader(original).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!matches("publishSuccessMethods", method.name) || (method.access & Opcodes.ACC_STATIC) == 0 ||
                    !method.desc.startsWith("(I)L")) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.ARETURN) continue;
                InsnList mark = new InsnList();
                mark.add(new InsnNode(Opcodes.DUP));
                mark.add(new VarInsnNode(Opcodes.ILOAD, 0));
                mark.add(call("rememberSuccess", "(Ljava/lang/Object;I)V"));
                method.instructions.insertBefore(insn, mark);
            }
            return write(node);
        }
        return null;
    }

    private static byte[] transformChat(byte[] original) {
        ClassNode node = new ClassNode(Opcodes.ASM9);
        new ClassReader(original).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!matches("chatAddMessageMethods", method.name) || (method.access & Opcodes.ACC_STATIC) != 0 ||
                    !method.desc.endsWith(")V")) continue;
            Type[] args = Type.getArgumentTypes(method.desc);
            if (args.length != 1 || !matchesClass("componentClasses", args[0])) continue;
            InsnList guard = new InsnList();
            LabelNode ordinary = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(call("duplicateSuccess", "(Ljava/lang/Object;)Z"));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, ordinary));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(ordinary);
            guard.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insert(guard);
            return write(node);
        }
        return null;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    static boolean isPublicationTarget(String name) {
        return Boolean.getBoolean("minecraft.portable.identity.steamNativePublicationEnabled") &&
            matches("integratedServerClasses", name);
    }

    private static byte[] transformPublication(String name, byte[] original) {
        ClassNode node = new ClassNode(Opcodes.ASM9);
        new ClassReader(original).accept(node, 0);
        FieldNode client = publicationClient(node);
        MethodNode publication = publicationMethod(node);
        int portSlot = publicationPortSlot(publication);
        if (!name.equals(node.name)) throw new IllegalStateException("Unexpected native Steam publication class.");
        int returns = 0;
        for (AbstractInsnNode instruction : publication.instructions.toArray()) {
            if (instruction.getOpcode() != Opcodes.IRETURN) continue;
            InsnList hook = new InsnList();
            // The native boolean stays on the stack. The hook returns that same
            // value so early refusals and failed binds keep their native result.
            hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
            hook.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, client.name, client.desc));
            hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
            hook.add(new VarInsnNode(Opcodes.ILOAD, portSlot));
            hook.add(call("publicationResult", "(ZLjava/lang/Object;Ljava/lang/Object;I)Z"));
            publication.instructions.insertBefore(instruction, hook);
            returns++;
        }
        if (returns == 0) throw new IllegalStateException("Native Steam publication has no boolean return.");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    static FieldNode publicationClient(ClassNode node) {
        var matches = node.fields.stream().filter(field ->
            (field.access & Opcodes.ACC_STATIC) == 0 &&
            matches("steamNativePublicationClientFields", field.name) &&
            matchesClass("minecraftClasses", Type.getType(field.desc))).toList();
        if (matches.size() != 1)
            throw new IllegalStateException("Expected one mapped native Steam publication client field in " + node.name + ".");
        return matches.get(0);
    }

    static MethodNode publicationMethod(ClassNode node) {
        var matches = node.methods.stream().filter(method ->
            (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0 &&
            matches("publishServerMethods", method.name) &&
            matches("publishServerDescriptors", method.desc)).toList();
        if (matches.size() != 1)
            throw new IllegalStateException("Expected one mapped native Steam publication method in " + node.name + ".");
        return matches.get(0);
    }

    static int publicationPortSlot(MethodNode method) {
        Type[] parameters = Type.getArgumentTypes(method.desc);
        if (Type.getReturnType(method.desc).equals(Type.BOOLEAN_TYPE)) {
            if (parameters.length == 2 && matchesClass("multiplayerScopeClasses", parameters[0]) &&
                parameters[1].equals(Type.INT_TYPE)) return 2;
            if (parameters.length == 3 && matchesClass("gameTypeClasses", parameters[0]) &&
                parameters[1].equals(Type.BOOLEAN_TYPE) && parameters[2].equals(Type.INT_TYPE)) return 3;
        }
        throw new IllegalStateException("Unexpected native Steam publication signature: " + method.name + method.desc);
    }

    private static boolean matchesClass(String property, Type type) {
        return type.getSort() == Type.OBJECT &&
            (matches(property, type.getInternalName()) || matches(property, type.getClassName()));
    }

    private static boolean matches(String property, String value) {
        for (String candidate : System.getProperty("minecraft.portable.identity." + property, "").split(","))
            if (candidate.trim().equals(value)) return true;
        return false;
    }
}
