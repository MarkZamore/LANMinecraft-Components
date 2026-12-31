package minecraft.portable.identity;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Only negotiates on the existing, private e4steam bridge. No public lobby
 * address, raw LAN ingress into Minecraft, or alternate player identity.
 */
public final class PortableDirectBridgeHooks {
    private PortableDirectBridgeHooks() {}

    public interface Bridge {
        void lmSteam();
        boolean lmSend(byte[] packet);
        boolean lmClosed();
        void lmAbort();
    }

    private static final String REQUEST = "\0LANMinecraft/direct/1";
    private static final String PACK = System.getProperty("lanminecraft.packHash", "");
    private static final byte[] REQUEST_BYTES = ascii(PACK.isEmpty() ? REQUEST : REQUEST + " " + PACK);
    private static final byte[] OFFER = ascii("\0LANMinecraft/offer/1 ");
    private static final int MAX_LINE = 4096;
    private static final Map<Bridge, Session> sessions = new HashMap<>();
    private static final Map<Long, Session> inbound = new HashMap<>();
    private static final AtomicReference<Selection> selected = new AtomicReference<>();

    private static final ScheduledThreadPoolExecutor timers = new ScheduledThreadPoolExecutor(1,
            r -> daemonThread("direct-timer", r));
    static {
        timers.setRemoveOnCancelPolicy(true);
        timers.setKeepAliveTime(5, TimeUnit.SECONDS);
        timers.allowCoreThreadTimeOut(true);
    }

    private static final class Selection {
        final long host, time;
        final boolean direct;
        Selection(long host, boolean direct, long time) {
            this.host = host;
            this.direct = direct;
            this.time = time;
        }
    }

    public static void guest(long ownerSteamId, boolean direct) {
        selected.set(new Selection(ownerSteamId, direct, System.nanoTime()));
    }

    public static boolean active(ClassLoader loader) {
        if (System.getProperty("lanminecraft.route", "").trim().isEmpty()) return false;
        try {
            return Bridge.class.isAssignableFrom(Class.forName(
                    "link.e4steam.steam.SteamConnectionBridge", false, loader));
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean wantsDirect(long peer) {
        Selection s = selected.get();
        return s != null && s.host == peer && selected.compareAndSet(s, null) &&
                System.nanoTime() - s.time < TimeUnit.MINUTES.toNanos(2) && s.direct;
    }

    public static void begin(Bridge bridge, Socket socket, long peer, boolean host, Object runtime) {
        // Dedicated server proxies also reuse the same bridge class. Leave them alone.
        if (!runtime.getClass().getName().equals("link.e4steam.steam.SteamRuntime")) {
            bridge.lmSteam();
            return;
        }
        Session session;
        synchronized (sessions) {
            // Some versions call start at both OPEN and OPEN_ACK.
            if (bridge.lmClosed() || sessions.containsKey(bridge)) return;
            session = new Session(bridge, socket, peer, host);
            if (host && inbound.putIfAbsent(peer, session) != null) session = null;
            if (session != null) sessions.put(bridge, session);
        }
        if (session == null) {
            bridge.lmAbort();
            return;
        }
        session.start();
    }

    public static boolean receive(Bridge bridge, byte[] packet, Object runtime) {
        Session session;
        synchronized (sessions) { session = sessions.get(bridge); }
        if (session != null) return session.accept(packet);
        // Do not queue unsolicited bytes before the authorized start callback.
        if (!runtime.getClass().getName().equals("link.e4steam.steam.SteamRuntime")) return false;
        if (!bridge.lmClosed()) bridge.lmAbort();
        return true;
    }

    public static void end(Bridge bridge) {
        Session session;
        synchronized (sessions) {
            session = sessions.remove(bridge);
            if (session == null) return;
            if (session.host) inbound.remove(session.peer, session);
        }
        session.stop();
    }

    private enum Step { WAIT, STEAM, CONNECTING, DIRECT, CLOSED }

    private static final class Session {
        private final Bridge bridge;
        private final Socket socket;
        private final long peer;
        private final boolean host;
        private volatile Step step = Step.WAIT;
        private volatile Process process;
        private ScheduledFuture<?> timeout;

        Session(Bridge bridge, Socket socket, long peer, boolean host) {
            this.bridge = bridge;
            this.socket = socket;
            this.peer = peer;
            this.host = host;
        }

        synchronized void start() {
            if (bridge.lmClosed() || step != Step.WAIT) return;
            if (!host && !wantsDirect(peer)) {
                steam();
                return;
            }
            if (!PACK.isEmpty() && !PACK.matches("[0-9a-f]{64}")) {
                System.err.println("[LANMinecraft] Invalid direct connection pack hash.");
                bridge.lmAbort();
                return;
            }
            timeout = timers.schedule(this::expire, 30, TimeUnit.SECONDS);
            if (!host && !bridge.lmSend(REQUEST_BYTES.clone())) bridge.lmAbort();
        }

        private synchronized void expire() {
            if (step == Step.WAIT || step == Step.CONNECTING) {
                System.err.println("[LANMinecraft] Direct connection negotiation timed out.");
                bridge.lmAbort();
            }
        }

        private void steam() {
            if (timeout != null) timeout.cancel(false);
            step = Step.STEAM;
            bridge.lmSteam();
        }

        synchronized boolean accept(byte[] packet) {
            if (step == Step.STEAM) return false;
            if (step != Step.WAIT || packet == null || packet.length == 0) {
                bridge.lmAbort();
                return true;
            }
            String offer = "";
            if (host) {
                // Vanilla's first packet has non-zero length. A leading zero is
                // reserved for negotiation, never forward unknown versions to MC.
                if (packet[0] != 0 && Boolean.parseBoolean(
                        System.getProperty("lanminecraft.allowSteam", "true"))) {
                    steam();
                    return false;
                }
                if (!Arrays.equals(packet, REQUEST_BYTES)) {
                    System.err.println("[LANMinecraft] Direct connection refused: pack hash or protocol mismatch.");
                    bridge.lmAbort();
                    return true;
                }
            } else {
                if (packet.length <= OFFER.length || packet.length > OFFER.length + MAX_LINE ||
                        !Arrays.equals(OFFER, Arrays.copyOf(packet, OFFER.length))) {
                    bridge.lmAbort();
                    return true;
                }
                offer = new String(packet, OFFER.length, packet.length - OFFER.length,
                        StandardCharsets.US_ASCII);
                if (!token(offer)) {
                    bridge.lmAbort();
                    return true;
                }
            }
            step = Step.CONNECTING;
            String value = offer;
            daemon("direct-in", () -> connect(value));
            return true;
        }

        private void connect(String offer) {
            try {
                String bind = System.getProperty("lanminecraft.bind", "");
                String hello = host ? bind : bind + " " + offer;
                Path exe = Paths.get(System.getProperty("lanminecraft.exe", ""));
                if (!exe.isAbsolute() || !token(bind) || hello.length() > MAX_LINE) throw new IOException();
                if (bridge.lmClosed()) return;
                Process child = new ProcessBuilder(exe.toString(), host ? "--lan-host" : "--lan-guest")
                        .redirectError(ProcessBuilder.Redirect.INHERIT).start();
                process = child;
                if (bridge.lmClosed()) {
                    child.destroyForcibly();
                    return;
                }
                OutputStream out = child.getOutputStream();
                InputStream in = child.getInputStream();
                out.write(ascii(hello + "\n"));
                out.flush();
                if (host) {
                    byte[] endpoint = ascii(line(in));
                    byte[] message = Arrays.copyOf(OFFER, OFFER.length + endpoint.length);
                    System.arraycopy(endpoint, 0, message, OFFER.length, endpoint.length);
                    if (!bridge.lmSend(message)) throw new IOException();
                }
                if (!"OK".equals(line(in))) throw new IOException();
                synchronized (this) {
                    if (step != Step.CONNECTING || bridge.lmClosed()) return;
                    if (timeout != null) timeout.cancel(false);
                    step = Step.DIRECT;
                }
                System.out.println("[LANMinecraft] Authenticated direct game connection established.");
                daemon("direct-out", () -> {
                    try { pump(socket.getInputStream(), out); }
                    catch (IOException ignored) { }
                    finally { bridge.lmAbort(); }
                });
                pump(in, socket.getOutputStream());
            } catch (IOException | RuntimeException failure) {
                if (!bridge.lmClosed()) {
                    System.err.println("[LANMinecraft] Direct connection ended at " + step + ".");
                }
            } finally {
                bridge.lmAbort();
            }
        }

        synchronized void stop() {
            if (timeout != null) timeout.cancel(false);
            step = Step.CLOSED;
            Process child = process;
            if (child != null && child.isAlive()) daemon("direct-stop", child::destroyForcibly);
        }
    }

    private static void daemon(String role, Runnable action) {
        daemonThread(role, action).start();
    }

    private static Thread daemonThread(String role, Runnable action) {
        Thread t = new Thread(action, "LANMinecraft-" + role);
        t.setDaemon(true);
        return t;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static boolean token(String text) {
        return !text.isEmpty() && text.chars().allMatch(c -> c >= 33 && c <= 126);
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder text = new StringBuilder();
        for (;;) {
            int c = in.read();
            if (c == '\n' && text.length() != 0) return text.toString();
            if (c < 33 || c > 126 || text.length() == MAX_LINE) throw new IOException();
            text.append((char)c);
        }
    }

    private static void pump(InputStream from, OutputStream to) throws IOException {
        byte[] buffer = new byte[32768];
        for (int n; (n = from.read(buffer)) != -1;) {
            to.write(buffer, 0, n);
            to.flush();
        }
    }
}
