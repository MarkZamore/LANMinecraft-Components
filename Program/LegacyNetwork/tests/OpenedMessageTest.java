package link.e4steam.steam;

import java.lang.reflect.Method;

/** Uses the real instrumented SteamConnectionBridge from the legacy fixture. */
public final class OpenedMessageTest {
    public static void main(String[] args) throws Exception {
        Method message = Class.forName("minecraft.portable.identity.PortableDirectBridgeHooks")
                .getMethod("openedMessage", ClassLoader.class);
        ClassLoader loader = OpenedMessageTest.class.getClassLoader();
        check(message, loader, "Сеть 2", true, "§fМир открыт через §aСеть 2§f и §bSteam§r");
        check(message, loader, "Unknown-Link 42", false, "§fМир открыт через §aUnknown-Link 42§r");
        for (String unsafe : new String[] {"VPN 192.0.2.1", "fe80::1%2", "LAN§k", "VPN\u202Ebad", "A\nB"}) {
            check(message, loader, unsafe, false, "§fМир открыт по §aлокальной сети§r");
            check(message, loader, unsafe, true, "§fМир открыт по §aлокальной сети§f и §bSteam§r");
        }
        check(message, null, "Unavailable", true, "§fМир открыт через §bSteam§r");
        check(message, loader, "", true, "§fМир открыт через §bSteam§r");
        System.out.println("PASS: host chat route selection and address redaction");
    }

    private static void check(Method message, ClassLoader loader, String name, boolean steam,
                              String expected) throws Exception {
        System.setProperty("lanminecraft.route", name);
        System.setProperty("lanminecraft.allowSteam", Boolean.toString(steam));
        if (!expected.equals(message.invoke(null, loader))) throw new AssertionError(expected);
    }
}
