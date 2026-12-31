package link.e4steam.steam;

import java.io.IOException;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** A request is scoped to a fresh test-only session in the QA directory. */
final class TrafficChecks {
    private static final boolean ENABLED = Boolean.getBoolean("lanminecraft.telemetry");

    private static List<String> sample(Path root) throws Exception {
        Class.forName("minecraft.portable.identity.PortableTrafficHooks")
                .getMethod("sample", Path.class).invoke(null, root);
        return Files.readAllLines(root.resolve("network.tsv"), StandardCharsets.UTF_8);
    }

    static void begin() throws Exception {
        if (!ENABLED) return;
        Path dir = Files.createTempDirectory(Paths.get(System.getProperty("java.io.tmpdir")), "meter-");
        System.setProperty("lanminecraft.notice.directory", dir.toString());
        request(dir);
        sample(dir);
    }

    private static void request(Path dir) throws IOException {
        Files.write(dir.resolve("network.request"),
                Long.toString(System.currentTimeMillis() + 25_000).getBytes(StandardCharsets.US_ASCII));
    }

    static void check(boolean mixed) throws Exception {
        if (!ENABLED) return;
        Class<?> hooks = Class.forName("minecraft.portable.identity.PortableTrafficHooks");
        Class<?> api = Class.forName(hooks.getName() + "$Reader");
        AtomicInteger calls = new AtomicInteger();
        Object status = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, (proxy, method, args) -> {
            calls.incrementAndGet();
            return "state=3,pingMs=31,sendBytesPerSec=123,pendingReliable=41,unackedReliable=3,queueMicros=522";
        });
        Method worker = hooks.getMethod("onWorker", api);
        worker.invoke(null, status);
        worker.invoke(null, status);
        if (calls.get() != 2) throw new AssertionError("idle or direct connection queried Steam status");
        Path dir = Paths.get(System.getProperty("lanminecraft.notice.directory"));
        List<String> lines = sample(dir);
        if (lines.size() != (mixed ? 5 : 3) || lines.get(0).split("\t").length != 3)
            throw new AssertionError("unexpected telemetry row count or missing TPS");
        int lanes = 0;
        for (String row : lines.subList(1, lines.size())) {
            String[] data = row.split("\t");
            if (data.length != 9 || !data[1].equals("77")) throw new AssertionError("bad row " + row);
            boolean direct = data[3].equals("direct");
            if (direct) lanes++;
            if (!row.endsWith(direct ? "\t-1\t-1\t-1" : "\t31\t41\t522"))
                throw new AssertionError("wrong status " + row);
            if ((direct || !mixed) && (Long.parseLong(data[4]) <= 0 || Long.parseLong(data[5]) <= 0))
                throw new AssertionError("missing rates " + row);
        }
        if (lanes != (mixed ? 2 : 0)) throw new AssertionError("wrong direct stream count");
    }

    static void finish() throws Exception {
        if (!ENABLED) return;
        Path dir = Paths.get(System.getProperty("lanminecraft.notice.directory"));
        Path request = dir.resolve("network.request"), output = dir.resolve("network.tsv");
        Files.write(request, new byte[]{'0'});
        Files.delete(output);
        Class.forName("minecraft.portable.identity.PortableTrafficHooks")
                .getMethod("sample", Path.class).invoke(null, dir);
        if (Files.exists(output)) throw new AssertionError("expired request still produced telemetry");
        Files.delete(request);
        Files.delete(dir);
        System.out.println("PASS requested rates, isolated native status, expired request");
    }
}
