package net.minecraft.server;

public final class MinecraftServer {
    public void method_3044() throws InterruptedException { Thread.sleep(3); }
    public static void main(String[] args) throws Exception {
        link.e4steam.retro.LegacyChatTest.run();
        MinecraftServer server = new MinecraftServer();
        java.lang.reflect.Method read = Class.forName("minecraft.portable.identity.PortableTickHooks").getMethod("snapshot");
        server.method_3044();
        if (!"-1 -1".equals(read.invoke(null))) throw new AssertionError("Unrequested ticks reported");
        server.method_3044();
        Thread.sleep(50);
        server.method_3044();
        String[] result = ((String) read.invoke(null)).split(" ");
        if (Long.parseLong(result[0]) < 1 || Long.parseLong(result[1]) < 1)
            throw new AssertionError("No tick sample");
        if (!"-1 -1".equals(read.invoke(null))) throw new AssertionError("Stale ticks");
        System.out.println("PASS: on-demand server TPS and tick time");
    }
}
