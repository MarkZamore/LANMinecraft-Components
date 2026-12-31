package minecraft.portable.identity;

import java.lang.reflect.Method;

/** No endpoint in lobby metadata. The existing Steam owner, policy and
 * protocol checks still run; only the launcher's display marker is adapted.
 */
public final class LegacyDirectHooks {
    private static final String DISPLAY = "lanminecraft_display";
    private static final String ROUTE = "lanminecraft_route";
    private static final String VERSION = Boolean.getBoolean("lanminecraft.tickets") ? "2" : "1";

    public static String label() {
        return System.getProperty("lanminecraft.route", "").replaceAll("[\\p{Cc}\\p{Cf}§]", "").trim();
    }

    public static String publish(Object api, Object lobby, String key, String value) {
        if (!DISPLAY.equals(key) || !"1".equals(value)) return value;
        try {
            if (!PortableDirectBridgeHooks.active(api.getClass().getClassLoader())) return "0";
            Method set = api.getClass().getMethod("setLobbyData", lobby.getClass(), String.class, String.class);
            if (!Boolean.TRUE.equals(set.invoke(api, lobby, ROUTE, VERSION))) return "0";
            return Boolean.parseBoolean(System.getProperty("lanminecraft.allowSteam", "true")) ? "1" : "2";
        } catch (ReflectiveOperationException failure) {
            return "0";
        }
    }

    public static String read(String value, Object api, Object lobby, String key) {
        if (!DISPLAY.equals(key)) return value;
        return ("1".equals(value) || "2".equals(value)) && supports(api, lobby) ? "1" : "0";
    }

    private static boolean supports(Object api, Object lobby) {
        try {
            Method get = api.getClass().getMethod("getLobbyData", lobby.getClass(), String.class);
            return VERSION.equals(get.invoke(api, lobby, ROUTE));
        } catch (ReflectiveOperationException failure) {
            return false;
        }
    }

    public static boolean select(Object api, Object lobby, Object friend, boolean directory) {
        if (directory) return true;
        try {
            if (lobby == null || friend == null || !supports(api, lobby)) return false;
            ClassLoader loader = api.getClass().getClassLoader();
            if (!PortableDirectBridgeHooks.active(loader)) return false;
            Object owner = api.getClass().getMethod("getLobbyOwner", lobby.getClass()).invoke(api, lobby);
            Class<?> handle = Class.forName("com.codedisaster.steamworks.SteamNativeHandle", false, loader);
            Method id = handle.getMethod("getNativeHandle", handle);
            long peer = (Long) id.invoke(null, friend);
            if (owner == null || peer == 0 || peer != (Long) id.invoke(null, owner)) return false;
            PortableDirectBridgeHooks.guest(peer, true);
            return true;
        } catch (ReflectiveOperationException failure) {
            return false;
        }
    }
}
