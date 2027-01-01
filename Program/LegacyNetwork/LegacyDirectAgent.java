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
        boolean direct = !System.getProperty("lanminecraft.route", "").trim().isEmpty();
        boolean telemetry = Boolean.getBoolean("lanminecraft.telemetry");
        Path hooks = Files.createTempFile("portable-direct-hooks", ".jar");
        hooks.toFile().deleteOnExit();
        try (InputStream input = LegacyDirectAgent.class.getResourceAsStream("/portable-direct-hooks.jar")) {
            Files.copy(input, hooks, StandardCopyOption.REPLACE_EXISTING);
        }
        bootstrap = new JarFile(hooks.toFile());
        instrumentation.appendToBootstrapClassLoaderSearch(bootstrap);
        instrumentation.addTransformer(new LegacyDirectTransformer(direct), false);
        instrumentation.addTransformer(new LegacySharingTransformer(), false);
        if (direct) {
            instrumentation.addTransformer(new PortableDirectBridgeTransformer(), false);
            if (Boolean.getBoolean("lanminecraft.tickets"))
                instrumentation.addTransformer(new PortableTicketTransformer(), false);
        }
        if (telemetry) {
            instrumentation.addTransformer(new PortableTrafficTransformer(), false);
            instrumentation.addTransformer(new PortableTickTransformer(), false);
        }
    }
}
