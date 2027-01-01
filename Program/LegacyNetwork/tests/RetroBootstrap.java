package link.e4steam.retro;

public final class RetroBootstrap {
    public static int stops;
    public static boolean handleClientCommand(String text) {
        if (!"/e4steam stop".equals(text)) throw new AssertionError(text);
        stops++;
        return true;
    }
}
