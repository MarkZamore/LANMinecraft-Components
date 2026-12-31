package minecraft.portable.identity;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.ConcurrentHashMap;

/** Payload rates are per connection. Native queue and ping belong only to Steam. */
public final class PortableTrafficHooks {
    private PortableTrafficHooks() {}
    public interface Reader { String lmStatus(long remote); }

    private static final ConcurrentHashMap<Object, Peer> peers = new ConcurrentHashMap<>();
    private static volatile boolean collecting;
    private static volatile long requested, captured;

    public static void opened(Object bridge, long id, int connection, boolean host) {
        peers.putIfAbsent(bridge, new Peer(id, connection, host));
    }
    public static void closed(Object bridge) { peers.remove(bridge); }
    public static void ifClosed(Object bridge, boolean closed) { if (closed) closed(bridge); }
    public static void direct(Object bridge) {
        Peer peer = peers.get(bridge);
        if (peer != null) peer.direct = true;
    }

    // Each direction has one writer and never blocks on diagnostics.
    public static void bytes(Object bridge, int size, boolean outgoing) {
        if (!collecting) return;
        Peer peer = peers.get(bridge);
        if (peer == null || size <= 0) return;
        if (outgoing) peer.tx += size;
        else peer.rx += size;
    }

    // Only the Steam worker may call the transport's native status operation.
    public static void onWorker(Reader reader) {
        if (!collecting || captured == requested) return;
        captured = requested;
        for (Peer peer : peers.values()) {
            if (peer.direct) continue;
            try { peer.status = reader.lmStatus(peer.id); }
            catch (RuntimeException | LinkageError ignored) { peer.status = null; }
        }
    }

    private static final class Peer {
        final long id;
        final int connection;
        final boolean host;
        volatile boolean direct;
        volatile long tx, rx;
        volatile String status;
        long previousTx, previousRx, previousTime;

        Peer(long id, int connection, boolean host) {
            this.id = id;
            this.connection = connection;
            this.host = host;
            if (collecting) previousTime = System.nanoTime();
        }

        void append(StringBuilder result, long now, boolean first) {
            boolean local = direct;
            String data = local ? null : status;
            status = null;
            long currentTx = tx, currentRx = rx;
            long elapsed = first || previousTime == 0 ? 0 : now - previousTime;
            previousTime = now;
            result.append(Long.toUnsignedString(id)).append('\t')
                  .append(Integer.toUnsignedString(connection)).append('\t')
                  .append(host ? "host\t" : "guest\t")
                  .append(local ? "direct\t" : "steam\t")
                  .append(rate(currentTx - previousTx, elapsed)).append('\t')
                  .append(rate(currentRx - previousRx, elapsed)).append('\t')
                  .append(metric(data, "pingMs")).append('\t')
                  .append(metric(data, "pendingReliable")).append('\t')
                  .append(metric(data, "queueMicros")).append('\n');
            previousTx = currentTx;
            previousRx = currentRx;
        }
    }

    private static long rate(long bytes, long elapsed) {
        return elapsed <= 0 ? 0 : Math.round(bytes * 1_000_000_000.0 / elapsed);
    }

    private static long metric(String state, String key) {
        if (state == null || !state.startsWith("state=3,")) return -1;
        int p = state.indexOf("," + key + "=");
        if (p < 0) return -1;
        int start = p + key.length() + 2, end = state.indexOf(',', start);
        try { return Math.max(-1L, Long.parseLong(state.substring(start, end < 0 ? state.length() : end))); }
        catch (NumberFormatException ignored) { return -1; }
    }

    private static boolean requested(Path directory, long now) {
        Path request = directory.resolve("network.request");
        if (!Files.isRegularFile(request, LinkOption.NOFOLLOW_LINKS)) return false;
        try (InputStream input = Files.newInputStream(request, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = new byte[24];
            int count = 0;
            for (int c; (c = input.read()) >= 0; ) {
                if (count == data.length) return false;
                data[count++] = (byte) c;
            }
            long deadline = Long.parseLong(new String(data, 0, count, StandardCharsets.US_ASCII).trim());
            return deadline > now && deadline <= now + 30_000;
        } catch (IOException | NumberFormatException ignored) {
            return false;
        }
    }

    // Runs on the existing notice worker at most once per second.
    public static void sample(Path directory) throws IOException {
        long stamp = System.currentTimeMillis();
        if (!requested(directory, stamp)) {
            collecting = false;
            return;
        }
        boolean first = !collecting;
        collecting = true;
        StringBuilder result = new StringBuilder().append(stamp).append('\t')
                .append(PortableTickHooks.snapshot().replace(' ', '\t')).append('\n');
        long now = System.nanoTime();
        for (Peer peer : peers.values()) peer.append(result, now, first);
        requested++;
        Path temp = Files.createTempFile(directory, "network-", ".tmp");
        try {
            Files.write(temp, result.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temp, directory.resolve("network.tsv"),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
