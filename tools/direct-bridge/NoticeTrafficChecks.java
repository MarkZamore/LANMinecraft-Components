import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

/** Run with notice plus identity/network -javaagent in a fresh temporary session. */
public final class NoticeTrafficChecks {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        Path root = Paths.get(System.getProperty("lanminecraft.notice.directory"));
        Path marker = root.resolve("network.request");
        Path output = root.resolve("network.tsv");
        Path heartbeat = root.resolve("heartbeat.properties");
        Thread.sleep(1500);
        check(Files.exists(heartbeat), "notice worker did not start");
        check(!Files.exists(output), "idle telemetry wrote a snapshot");
        Files.write(marker, Long.toString(System.currentTimeMillis() + 5000).getBytes(StandardCharsets.US_ASCII),
                StandardOpenOption.CREATE_NEW);
        for (int i = 0; i < 40 && !Files.exists(output); i++) Thread.sleep(100);
        check(Files.exists(output), "no network snapshot on demand");
        List<String> lines = Files.readAllLines(output, StandardCharsets.UTF_8);
        check(lines.size() == 1 && lines.get(0).matches("[0-9]+\\t-1\\t-1"), "unexpected no-server snapshot");
        long stamp = Files.getLastModifiedTime(heartbeat).toMillis();
        Files.delete(marker);
        Thread.sleep(1300);
        Files.delete(output);
        Thread.sleep(1300);
        check(!Files.exists(output), "snapshot still updated without demand");
        check(Files.getLastModifiedTime(heartbeat).toMillis() > stamp, "notice heartbeat stalled");
        System.out.println("PASS notice worker demand, lease removal and continued heartbeat");
    }
}
