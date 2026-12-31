import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.nio.ByteBuffer;
import java.util.concurrent.Callable;
import java.util.jar.JarFile;

/** Optional offline check of a pinned e4steam JAR. No SteamAPI.Init or native callbacks. */
public final class TicketAbi {
    private static Class<?> type(String name) throws Exception {
        return Class.forName(name, false, ClassLoader.getSystemClassLoader());
    }

    public static void main(String[] args) throws Exception {
        String api = "com.codedisaster.steamworks.";
        Class<?> user = type(api + "SteamUser");
        Class<?> peer = type(api + "SteamID");
        Class<?> runtime = type("link.e4steam.steam.SteamRuntime");
        runtime.getDeclaredMethod("submitSteamTask", Callable.class);
        if (runtime.getDeclaredField("user").getType() != user) throw new AssertionError("Steam user field");
        user.getMethod("getAuthSessionTicket", ByteBuffer.class, int[].class);
        user.getMethod("beginAuthSession", ByteBuffer.class, peer);
        user.getMethod("endAuthSession", peer);
        user.getMethod("cancelAuthTicket", type(api + "SteamAuthTicket"));
        String callback = api + "SteamUserCallbackAdapter";
        type(callback).getDeclaredMethods();
        String path = callback.replace('.', '/');
        try (JarFile jar = new JarFile(args[0]); InputStream in = jar.getInputStream(jar.getEntry(path + ".class"))) {
            ByteArrayOutputStream copy = new ByteArrayOutputStream();
            byte[] bytes = new byte[8192];
            int read;
            while ((read = in.read(bytes)) >= 0) copy.write(bytes, 0, read);
            ClassFileTransformer transformer = (ClassFileTransformer)
                type("minecraft.portable.identity.PortableTicketTransformer").getConstructor().newInstance();
            if (transformer.transform(null, path, null, null, copy.toByteArray()) == null)
                throw new AssertionError("Missing typed Steam callbacks");
        }
        System.out.println("PASS SteamUser, auth session and callback descriptors");
    }
}
