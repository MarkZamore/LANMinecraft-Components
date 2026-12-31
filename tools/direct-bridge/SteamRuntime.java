package link.e4steam.steam;

import java.io.IOException;
import java.net.*;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-only replacement for Steam's authenticated dispatch, loaded before the
 * pinned mod. The socket endpoints, e4steam bridge, agent and Rust tunnel are real.
 * Never put these test classes in the agent or the game.
 */
public final class SteamRuntime implements SteamBridgeRuntime {
    private SteamConnectionBridge peer;
    private final AtomicInteger packets = new AtomicInteger();

    public boolean sendData(SteamConnectionBridge local, byte[] data) {
        packets.incrementAndGet();
        peer.acceptSteamData(data);
        return true;
    }
    public boolean sendReset(SteamConnectionBridge bridge) { return false; }
    public boolean sendFin(SteamConnectionBridge bridge) { return true; }
    public void closeUdpBridge(SteamConnectionBridge bridge) {}
    public void unregister(SteamConnectionBridge bridge) {}

    static final class End implements AutoCloseable {
        final Socket minecraft;
        final SteamRuntime runtime = new SteamRuntime();
        final SteamConnectionBridge bridge;

        End(boolean host, long id) throws IOException {
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            try (ServerSocket listener = new ServerSocket(0, 1, loopback)) {
                minecraft = new Socket(loopback, listener.getLocalPort());
                minecraft.setSoTimeout(10000);
                bridge = new SteamConnectionBridge(runtime, id, 77,
                        listener.accept(), host ? new Object() : null, null);
            }
        }

        void send(End to, byte[] data) throws IOException {
            minecraft.getOutputStream().write(data);
            byte[] received = new byte[data.length];
            new java.io.DataInputStream(to.minecraft.getInputStream()).readFully(received);
            check(Arrays.equals(received, data), "payload changed");
        }

        public void close() throws IOException {
            bridge.close(true);
            minecraft.close();
        }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static void open(End host, End guest) {
        host.runtime.peer = guest.bridge;
        guest.runtime.peer = host.bridge;
        host.bridge.start();
        guest.bridge.start();
        guest.bridge.start(); // OPEN / OPEN_ACK in different e4steam builds
    }

    public static void main(String[] args) throws Exception {
        boolean enabled = !System.getProperty("lanminecraft.route", "").trim().isEmpty();
        Class<?> hook = null;
        if (enabled) {
            hook = Class.forName("minecraft.portable.identity.PortableDirectBridgeHooks");
            check((boolean) hook.getMethod("active", ClassLoader.class)
                .invoke(null, SteamRuntime.class.getClassLoader()), "missing bridge");
        } else {
            for (Class<?> type : SteamConnectionBridge.class.getInterfaces())
                check(!type.getName().contains("PortableDirectBridgeHooks"), "unexpected transform");
        }
        try (End host = new End(true, 12); End guest = new End(false, 13)) {
            open(host, guest);
            TrafficChecks.begin();
            guest.send(host, new byte[]{2, 11, 24});
            host.send(guest, new byte[]{0, 120});
            check(host.runtime.packets.get() == 1 && guest.runtime.packets.get() == 1,
                    "ordinary Steam changed");
            TrafficChecks.check(false);
            if (!enabled) {
                TrafficChecks.finish();
                System.out.println("PASS original Steam bridge, no direct networking");
                return;
            }
            try (End early = new End(true, 15)) {
                early.bridge.acceptSteamData(new byte[]{1, 2});
                check(early.bridge.isClosed(), "early DATA queued before start");
            }
            try (End duplicate = new End(true, 12)) {
                duplicate.bridge.start();
                check(duplicate.bridge.isClosed(), "duplicate host session accepted");
            }
            System.setProperty("lanminecraft.allowSteam", "false");
            try (End denied = new End(true, 14)) {
                denied.bridge.start();
                denied.bridge.acceptSteamData(new byte[]{1});
                check(denied.bridge.isClosed(), "direct-only downgrade");
            }
            System.setProperty("lanminecraft.allowSteam", "true");
            try (End unknown = new End(true, 14)) {
                unknown.bridge.start();
                unknown.bridge.acceptSteamData(new byte[]{0, 1});
                check(unknown.bridge.isClosed(), "unknown direct negotiation accepted");
            }
            try (End mismatch = new End(true, 14)) {
                mismatch.bridge.start();
                String message = "\0LANMinecraft/direct/1 " +
                        "0000000000000000000000000000000000000000000000000000000000000000";
                mismatch.bridge.acceptSteamData(message.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                check(mismatch.bridge.isClosed(), "mismatched pack accepted");
            }
            if (System.getProperty("lanminecraft.exe") == null) {
                System.out.println("PASS Steam coexistence, duplicate, policy and version checks only");
                return;
            }
            for (int attempt = 0; attempt < 2; attempt++) {
                try (End directHost = new End(true, 14); End directGuest = new End(false, 13)) {
                    hook.getMethod("guest", long.class, boolean.class).invoke(null, 13L, true);
                    open(directHost, directGuest);
                    byte[] random = new byte[65537];
                    Random generator = new Random(568);
                    for (int i = 0; i < 16; i++) {
                        generator.nextBytes(random);
                        directGuest.send(directHost, random);
                        directHost.send(directGuest, random);
                    }
                    guest.send(host, new byte[]{0, 42, 43}); // Steam connection remains independent
                    check(directGuest.runtime.packets.get() == 1 && directHost.runtime.packets.get() == 1,
                            "game bytes unexpectedly forwarded via Steam");
                    TrafficChecks.check(true);
                    directHost.bridge.acceptSteamData(new byte[]{1});
                    check(directHost.bridge.isClosed(), "unexpected late Steam DATA accepted");
                }
            }
        }
        TrafficChecks.finish();
        System.out.println("PASS concurrent Steam + authenticated direct TCP, cleanup and reconnect");
    }
}
