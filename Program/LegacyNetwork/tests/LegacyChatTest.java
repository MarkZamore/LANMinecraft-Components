package link.e4steam.retro;

import net.minecraft.class_481;
import net.minecraft.client.gui.GuiShareToLan;
import java.util.ArrayList;
import java.util.List;

public final class LegacyChatTest {
    private static final class Literal {
        String text;
        Literal(String text) { this.text = text; }
        Literal append(Literal child) { text += child.text; return this; }
    }
    private static final List<String> lines = new ArrayList<>();

    public void showSharingReady(String endpoint) {
        Literal root = new Literal("text.e4steam_minecraft.domainAssigned");
        root.append(new Literal(endpoint));
        Literal invite = new Literal("text.e4steam_minecraft.inviteFriends");
        root.append(invite);
        Literal stop = new Literal("text.e4steam_minecraft.clickToStop");
        root.append(stop);
        lines.add(root.text);
    }

    public static void run() {
        GuiShareToLan gui = new GuiShareToLan();
        gui.open("12345");
        if (gui.printed != null) throw new AssertionError("Duplicate vanilla success");
        if (gui.updates != 1) throw new AssertionError("Skipped client update");
        gui.open(null);
        if (!"commands.publish.failed".equals(gui.printed)) throw new AssertionError("Lost failure");

        RetroPlatform plain = lines::add;
        plain.showSharingReady("private");
        new LegacyChatTest().showSharingReady("private");
        String expected = "§fМир открыт через §bSteam§r";
        if (lines.size() != 2 || !lines.get(0).equals(expected + " §c[Закрыть доступ]§r") ||
                !lines.get(1).equals(expected + " §c[Закрыть доступ]§r"))
            throw new AssertionError(lines);

        class_481 player = new class_481();
        player.method_1262("/e4steam stop");
        player.method_1262("Hello");
        if (RetroBootstrap.stops != 1 || player.sent != 1) throw new AssertionError("Stop or chat lost");
        System.out.println("PASS: plain and rich legacy host chat, failure, local stop and ordinary chat");
    }
}
