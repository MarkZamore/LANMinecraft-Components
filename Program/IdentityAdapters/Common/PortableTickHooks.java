package minecraft.portable.identity;

/** Sample the server once per tick, not once per dimension or player. */
public final class PortableTickHooks {
    private static volatile long until;
    private static long start, first, last, elapsed;
    private static int ticks, server;

    private PortableTickHooks() {}

    public static void begin(Object current) {
        if (until == 0) return;
        long now = System.nanoTime();
        synchronized (PortableTickHooks.class) {
            if (now - until > 0) { until = start = 0; return; }
            int id = System.identityHashCode(current);
            if (server != id) { first = last = elapsed = 0; ticks = 0; server = id; }
            start = now;
        }
    }

    public static void end() {
        if (until == 0 || start == 0) return;
        long now = System.nanoTime();
        synchronized (PortableTickHooks.class) {
            if (start == 0) return;
            if (ticks == 0) first = start;
            last = start;
            elapsed += now - start;
            ticks++;
            start = 0;
        }
    }

    /** Hundredths of TPS measured between starts; microseconds of work per tick.
     * The first request enables a short lease. A paused or absent server is unknown.
     */
    public static synchronized String snapshot() {
        long now = System.nanoTime();
        boolean sampled = until != 0 && now - until <= 0;
        until = now + 4000000000L;
        String result = "-1 -1";
        if (sampled && ticks > 1 && last > first) {
            long tps = Math.round((ticks - 1) * 100000000000d / (last - first));
            result = tps + " " + (elapsed / ticks / 1000);
        }
        ticks = 0;
        first = last = elapsed = 0;
        return result;
    }
}
