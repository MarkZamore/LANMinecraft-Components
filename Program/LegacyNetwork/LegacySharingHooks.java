package minecraft.portable.identity;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Only lf164.1 lacks rich text. Track our own replaceable chat ID, never other players' text. */
public final class LegacySharingHooks {
    private static final String BUTTON = "[Закрыть доступ]";
    private static final String HELP = "Закрыть доступ к миру";
    private static int id = 0x4e410000;
    private static WeakReference<Object> session = new WeakReference<>(null);
    private static String plain;

    private LegacySharingHooks() {}

    public static void show(Object platform, String message) throws ReflectiveOperationException {
        ClassLoader loader = platform.getClass().getClassLoader();
        if (!platform.getClass().getName().equals("link.e4steam.legacy164.Legacy164Client")) {
            loader.loadClass("link.e4steam.retro.RetroPlatform").getMethod("showMessage", String.class)
                    .invoke(platform, message);
            return;
        }
        Object current = current(loader);
        if (current == null) return;
        Object chat = chat(client(loader));
        session = new WeakReference<>(current);
        plain = message.replaceAll("§.", "");
        chat.getClass().getMethod("method_899", String.class, int.class).invoke(chat, message, ++id);
    }

    private static Object current(ClassLoader loader) throws ReflectiveOperationException {
        Object value = loader.loadClass("link.e4steam.E4steamClient").getField("session").get(null);
        return value != null && "STARTED".equals(String.valueOf(value.getClass().getMethod("state").invoke(value)))
                ? value : null;
    }

    private static Object client(ClassLoader loader) throws ReflectiveOperationException {
        return loader.loadClass("net.minecraft.class_1600").getMethod("method_2965").invoke(null);
    }

    private static Object chat(Object client) throws ReflectiveOperationException {
        Object hud = client.getClass().getField("field_3820").get(client);
        return hud.getClass().getMethod("method_983").invoke(hud);
    }

    private static Object field(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    // The game converts raw mouse coordinates to scrolled, GUI- and chat-scaled offsets.
    private static boolean over(ClassLoader loader) throws ReflectiveOperationException {
        Object active = session.get();
        if (active == null || active != current(loader)) return false;
        Object mc = client(loader);
        Object chat = chat(mc);
        Class<?> mouse = loader.loadClass("org.lwjgl.input.Mouse");
        Object hit;
        try {
            hit = chat.getClass().getMethod("method_897", int.class, int.class).invoke(chat,
                    mouse.getMethod("getX").invoke(null), mouse.getMethod("getY").invoke(null));
        } catch (java.lang.reflect.InvocationTargetException failure) {
            // At a stale scroll offset method_897 can address a line removed during a chat refresh.
            if (failure.getCause() instanceof IndexOutOfBoundsException) return false;
            throw failure;
        }
        if (hit == null) return false;
        Object line = field(hit, "field_1175");
        Method lineId = line.getClass().getMethod("method_836");
        if ((Integer) lineId.invoke(line) != id) return false;
        List<?> lines = (List<?>) field(chat, "field_5713");
        Method text = line.getClass().getMethod("method_834");
        int cursor = 0;
        for (int i = lines.size() - 1; i >= 0; i--) {
            Object fragment = lines.get(i);
            if ((Integer) lineId.invoke(fragment) != id) continue;
            String part = ((String) text.invoke(fragment)).replaceAll("§.", "");
            // method_4933 indents every continuation, even if it wrapped mid-word.
            int indent = cursor != 0 && part.startsWith(" ") ? 1 : 0;
            int offset = plain.indexOf(part.substring(indent), cursor);
            if (offset < 0) return false;
            offset -= indent;
            cursor = offset + part.length();
            if (fragment != line) continue;
            int start = plain.length() - BUTTON.length();
            if (!plain.endsWith(BUTTON) || cursor <= start) return false;
            Object font = mc.getClass().getField("field_3814").get(mc);
            Method width = font.getClass().getMethod("method_954", String.class);
            int x = (Integer) field(hit, "field_1176");
            return x >= (Integer) width.invoke(font, part.substring(0, Math.max(indent, start - offset)))
                    && x < (Integer) width.invoke(font, part);
        }
        return false;
    }

    public static boolean click(Object screen, int button) throws ReflectiveOperationException {
        ClassLoader loader = screen.getClass().getClassLoader();
        if (button != 0 || !over(loader)) return false;
        return (Boolean) loader.loadClass("link.e4steam.retro.RetroBootstrap")
                .getMethod("handleClientCommand", String.class).invoke(null, "/e4steam stop");
    }

    public static void hover(Object screen, int x, int y) throws ReflectiveOperationException {
        Class<?> type = screen.getClass();
        ClassLoader loader = type.getClassLoader();
        if (!over(loader)) return;
        Object mc = client(loader);
        Object font = mc.getClass().getField("field_3814").get(mc);
        int width = (Integer) font.getClass().getMethod("method_954", String.class).invoke(font, HELP);
        int left = Math.max(4, Math.min(x + 10, type.getField("field_1230").getInt(screen) - width - 5));
        int top = y < 18 ? y + 10 : y - 15;
        type.getMethod("method_988", int.class, int.class, int.class, int.class, int.class)
                .invoke(null, left - 3, top - 3, left + width + 3, top + 11, 0xf0100010);
        font.getClass().getMethod("method_956", String.class, int.class, int.class, int.class)
                .invoke(font, HELP, left, top, 0xffffff);
    }
}
