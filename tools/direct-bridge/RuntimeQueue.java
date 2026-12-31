package link.e4steam.steam;

import java.lang.reflect.*;
import java.net.*;
import java.nio.ByteBuffer;

/**
 * Offline check of the real pinned SteamRuntime send queue and packet encoding.
 * No Steam API initialization, callbacks or network calls. Worker readiness and
 * delivery of authenticated messages are simulated at the native boundary.
 */
public final class RuntimeQueue {
    static Field field(String name) throws Exception {
        Field f = SteamRuntime.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    static SteamRuntime setup() throws Exception {
        SteamRuntime runtime = new SteamRuntime(new SteamworksApi(), false);
        Field state = field("status");
        state.set(runtime, state.getType().getField("RUNNING").get(null));
        Field generation = field("generation");
        Constructor<?> c = generation.getType().getDeclaredConstructor(long.class);
        c.setAccessible(true);
        generation.set(runtime, c.newInstance(1L));
        return runtime;
    }
    static void forward(SteamRuntime src, SteamConnectionBridge target) throws Exception {
        SteamOutboundQueue<?> q = (SteamOutboundQueue<?>) field("outbound").get(src);
        long stop = System.nanoTime() + 10000000000L;
        while (System.nanoTime() < stop) {
            SteamOutboundQueue.Packet<?> packet = q.poll();
            if (packet == null) { Thread.sleep(10); continue; }
            SteamProtocol.Frame frame = SteamProtocol.decode(ByteBuffer.wrap(packet.payload()));
            if (frame == null || frame.type() != SteamProtocol.DATA || frame.connectionId() != 123)
                throw new AssertionError("wrong frame");
            target.acceptSteamData(frame.payload());
            return;
        }
        throw new AssertionError("timeout waiting for DATA");
    }
    public static void main(String[] args) throws Exception {
        if (SteamRuntime.class.getResource("SteamRuntime.class").getProtocol().equals("file"))
            throw new AssertionError("test carrier shadowed real runtime");
        SteamRuntime host = setup(), guest = setup();
        if (Boolean.getBoolean("lanminecraft.telemetry")) {
            Method status = SteamRuntime.class.getMethod("lmStatus", long.class);
            if (status.invoke(host, 23L) != null) throw new AssertionError("invented native status");
            Method tick = SteamRuntime.class.getDeclaredMethod("cleanupGracefulBridgeClosures", long.class);
            tick.setAccessible(true);
            tick.invoke(host, System.currentTimeMillis());
        }
        InetAddress ip = InetAddress.getByName("127.0.0.1");
        try (ServerSocket listener = new ServerSocket(0, 1, ip);
             Socket local = new Socket(ip, listener.getLocalPort());
             Socket h = listener.accept();
             Socket remote = new Socket(ip, listener.getLocalPort());
             Socket g = listener.accept()) {
            local.setSoTimeout(10000);
            remote.setSoTimeout(10000);
            SteamConnectionBridge a = new SteamConnectionBridge(host, 23, 123, h, new Object(), null);
            SteamConnectionBridge b = new SteamConnectionBridge(guest, 24, 123, g, null, null);
            try {
                Class.forName("minecraft.portable.identity.PortableDirectBridgeHooks")
                        .getMethod("guest", long.class, boolean.class).invoke(null, 24L, true);
                b.waitForPeerReadyUntil(System.currentTimeMillis() + 10000);
                b.start();
                if (b.isOutboundDataReady(System.currentTimeMillis())) throw new AssertionError("early release");
                a.start();
                b.markPeerReady();
                b.start();
                if (!b.isOutboundDataReady(System.currentTimeMillis())) throw new AssertionError("stalled");
                forward(guest, a);
                forward(host, b);
                local.getOutputStream().write(56);
                if (remote.getInputStream().read() != 56) throw new AssertionError("bad guest DATA");
                remote.getOutputStream().write(78);
                if (local.getInputStream().read() != 78) throw new AssertionError("bad host DATA");
                a.closeIfGracefulCloseTimedOut(System.currentTimeMillis() + 600000L);
                if (a.isClosed()) throw new AssertionError("live direct transport cleaned up");
                a.acceptRemoteFin();
                a.closeIfGracefulCloseTimedOut(System.currentTimeMillis() + 3000L);
                if (!a.isClosed()) throw new AssertionError("no FIN cleanup");
            } finally {
                a.close(true);
                b.close(true);
            }
        }
        System.out.println("PASS real e4steam SteamRuntime outbound, request, response, idle and FIN");
    }
}
