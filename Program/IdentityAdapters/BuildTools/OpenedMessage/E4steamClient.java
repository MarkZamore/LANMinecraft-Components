package link.e4steam;

import link.e4steam.steam.SteamSession;

public final class E4steamClient {
    public static SteamSession session = new SteamSession();
    public static final class Publish {
        public static Mirror success(int port) { return Mirror.literal("port " + port); }
    }
    public static final class Chat {
        int lines;
        public void add(Mirror message) { lines++; }
    }
    public static void check() {
        for (String address : new String[] { "", "address" }) {
            Mirror.ready = null;
            session.showReadyMessage(address);
            if (!"§fМир открыт через §bSteam§r §c[Закрыть доступ]§r".equals(Mirror.ready) ||
                    !"§c[Закрыть доступ]§r".equals(Mirror.clicked) ||
                    !"/e4steam stop".equals(Mirror.command) ||
                    !"Нажмите, чтобы закрыть доступ".equals(Mirror.hover))
                throw new AssertionError(Mirror.ready);
        }
        session.showFailureMessage();
        if (!"text.e4steam_minecraft.error".equals(Mirror.ready)) throw new AssertionError("failure hidden");

        Chat chat = new Chat();
        Mirror duplicate = Publish.success(session.localPort());
        chat.add(duplicate);
        if (chat.lines != 0) throw new AssertionError("duplicate success");
        chat.add(duplicate);
        chat.add(Publish.success(12346));
        chat.add(Mirror.literal(Publish.success(session.localPort()).text()));
        session = null;
        chat.add(Publish.success(12345));
        if (chat.lines != 4) throw new AssertionError("unrelated chat suppressed");
    }
}
