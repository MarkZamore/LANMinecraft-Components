import java.io.IOException;
import minecraft.portable.identity.PortableSteamDiscoveryTransformer;

/** Actual bytecode execution under -Xverify:all, with no Steam account or game files. */
public final class OpenedMessageTest extends ClassLoader {
    public static void main(String[] args) throws Exception {
        String prefix = "minecraft.portable.identity.";
        System.setProperty(prefix + "steamDiscoveryEnabled", "true");
        System.setProperty(prefix + "publishCommandClasses", "link.e4steam.E4steamClient$Publish");
        System.setProperty(prefix + "publishSuccessMethods", "success");
        System.setProperty(prefix + "chatComponentClasses", "link/e4steam/E4steamClient$Chat");
        System.setProperty(prefix + "chatAddMessageMethods", "add");
        System.setProperty(prefix + "componentClasses", "link.e4steam.Mirror");
        new OpenedMessageTest().loadClass("link.e4steam.E4steamClient").getMethod("check").invoke(null);
        System.out.println("PASS: ready headings, close action, failure and single-use native chat filter");
    }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!name.startsWith("link.e4steam.")) return super.loadClass(name, resolve);
        Class<?> loaded = findLoadedClass(name);
        if (loaded != null) return loaded;
        String path = name.replace('.', '/');
        try (var in = getResourceAsStream(path + ".class")) {
            byte[] bytes = in.readAllBytes();
            byte[] patch = new PortableSteamDiscoveryTransformer().transform(null, this, path, null, null, bytes);
            if (patch != null) bytes = patch;
            Class<?> type = defineClass(name, bytes, 0, bytes.length);
            if (resolve) resolveClass(type);
            return type;
        } catch (IOException error) {
            throw new ClassNotFoundException(name, error);
        }
    }
}
