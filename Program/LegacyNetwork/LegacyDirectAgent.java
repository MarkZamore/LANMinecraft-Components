package minecraft.portable.identity;

import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarFile;

/** Network-only entry point for the pinned pre-authlib and Java 8 profiles. */
public final class LegacyDirectAgent {
    private static JarFile bootstrap;

    public static void premain(String options, Instrumentation instrumentation) throws Exception {
        if (System.getProperty("lanminecraft.route", "").trim().isEmpty()) return;
        Path hooks = Files.createTempFile("portable-direct-hooks", ".jar");
        hooks.toFile().deleteOnExit();
        try (InputStream input = LegacyDirectAgent.class.getResourceAsStream("/portable-direct-hooks.jar")) {
            Files.copy(input, hooks, StandardCopyOption.REPLACE_EXISTING);
        }
        bootstrap = new JarFile(hooks.toFile());
        instrumentation.appendToBootstrapClassLoaderSearch(bootstrap);
        instrumentation.addTransformer(new PortableDirectBridgeTransformer(), false);
        instrumentation.addTransformer(new LegacyDirectTransformer(), false);
    }
}
