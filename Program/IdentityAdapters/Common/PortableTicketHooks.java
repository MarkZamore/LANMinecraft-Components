package minecraft.portable.identity;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** One pair of single-use tickets per authenticated direct bridge.
 * Native calls and validation notifications stay on the e4steam worker.
 * No additional user, Steam initialization or callback loop.
 */
public final class PortableTicketHooks {
    static final int MAX = 4096;
    private static final ConcurrentHashMap<Long, PortableTicketHooks> tickets = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, PortableTicketHooks> peers = new ConcurrentHashMap<>();
    private final Object runtime;
    private final long peer;
    private final Runnable rejected;
    private volatile boolean closed;
    private Object user, ticket, remote;
    private volatile long handle;
    private byte[] proof;
    private Consumer<byte[]> onIssue;
    private Runnable onValid;

    PortableTicketHooks(Object runtime, long peer, Runnable rejected) {
        this.runtime = runtime;
        this.peer = peer;
        this.rejected = rejected;
    }

    private static boolean ok(Object result) {
        return result instanceof Enum<?> && "OK".equals(((Enum<?>) result).name());
    }

    private static long id(Object value) throws ReflectiveOperationException {
        Class<?> type = Class.forName("com.codedisaster.steamworks.SteamNativeHandle", false,
            value.getClass().getClassLoader());
        return (Long) type.getMethod("getNativeHandle", type).invoke(null, value);
    }

    private Object current() throws ReflectiveOperationException {
        Field field = runtime.getClass().getDeclaredField("user");
        field.setAccessible(true);
        Object active = field.get(runtime);
        if (active == null || user != null && user != active) throw new IllegalStateException("Steam user changed");
        user = active;
        return active;
    }

    private void submit(Callable<Void> action) {
        try {
            Method submit = runtime.getClass().getDeclaredMethod("submitSteamTask", Callable.class);
            submit.setAccessible(true);
            CompletableFuture<?> pending = (CompletableFuture<?>) submit.invoke(runtime, action);
            pending.whenComplete((unused, failure) -> {
                if (failure != null && !closed) rejected.run();
            });
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (!closed) rejected.run();
        }
    }

    void issue(Consumer<byte[]> ready) {
        submit(() -> {
            if (closed) return null;
            ByteBuffer buffer = ByteBuffer.allocateDirect(MAX);
            try {
                int[] size = new int[1];
                ticket = current().getClass().getMethod("getAuthSessionTicket", ByteBuffer.class, int[].class)
                    .invoke(user, buffer, size);
                if (ticket == null || !(Boolean) ticket.getClass().getMethod("isValid").invoke(ticket)) {
                    ticket = null;
                    throw new IllegalStateException("Invalid session ticket");
                }
                // HAuthTicket is uint32. The Java return and JNI callback
                // can use differing long extensions for the same high bit.
                handle = id(ticket) & 0xffffffffL;
                if (size[0] < 1 || size[0] > MAX || tickets.putIfAbsent(handle, this) != null)
                    throw new IllegalStateException("Invalid ticket length or duplicate");
                proof = new byte[size[0]];
                buffer.clear();
                buffer.get(proof);
                onIssue = ready;
                if (closed) tickets.remove(handle, this);
            } finally { wipe(buffer); }
            return null;
        });
    }

    void verify(byte[] received, Runnable ready) {
        submit(() -> {
            ByteBuffer buffer = ByteBuffer.allocateDirect(received.length);
            try {
                if (closed) return null;
                buffer.put(received);
                buffer.flip();
                Class<?> type = Class.forName("com.codedisaster.steamworks.SteamID", true,
                    current().getClass().getClassLoader());
                Object id = type.getMethod("createFromNativeHandle", long.class).invoke(null, peer);
                if (peers.putIfAbsent(peer, this) != null) throw new IllegalStateException("Concurrent validation");
                // Only an asynchronous OK for precisely this Steam peer permits progress.
                Object result = user.getClass().getMethod("beginAuthSession", ByteBuffer.class, type)
                    .invoke(user, buffer, id);
                if (!ok(result)) throw new IllegalStateException("Steam refused authentication");
                remote = id;
                onValid = ready;
                if (closed) peers.remove(peer, this);
            } finally {
                Arrays.fill(received, (byte) 0);
                wipe(buffer);
            }
            return null;
        });
    }

    private static void wipe(ByteBuffer buffer) {
        buffer.clear();
        while (buffer.hasRemaining()) buffer.put((byte) 0);
    }

    public static void issued(Object handle, Object result) {
        PortableTicketHooks session = null;
        try {
            session = tickets.get(id(handle) & 0xffffffffL);
            if (session == null || session.closed) return;
            if (!ok(result)) { session.rejected.run(); return; }
            Consumer<byte[]> ready = session.onIssue;
            if (ready == null) return;
            session.current();
            session.onIssue = null;
            try { ready.accept(session.proof); }
            finally { session.clearProof(); }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (session != null && !session.closed) session.rejected.run();
        }
    }

    public static void validated(Object steamId, Object result) {
        PortableTicketHooks session = null;
        try {
            session = peers.get(id(steamId));
            if (session == null || session.closed) return;
            // Keep monitoring after initial approval. Revocation terminates the relay.
            if (!ok(result)) { session.rejected.run(); return; }
            Runnable ready = session.onValid;
            if (ready == null) return;
            session.current();
            session.onValid = null;
            ready.run();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (session != null && !session.closed) session.rejected.run();
        }
    }

    private void clearProof() {
        if (proof != null) Arrays.fill(proof, (byte) 0);
        proof = null;
    }

    void close() {
        closed = true;
        // Drop references even when shutdown already stopped the Steam worker.
        peers.remove(peer, this);
        tickets.remove(handle, this);
        submit(() -> {
            peers.remove(peer, this);
            tickets.remove(handle, this);
            clearProof();
            if (user == null) return null;
            current();
            try {
                if (remote != null) user.getClass().getMethod("endAuthSession", remote.getClass()).invoke(user, remote);
            } finally {
                if (ticket != null) user.getClass().getMethod("cancelAuthTicket", ticket.getClass()).invoke(user, ticket);
            }
            return null;
        });
    }
}
