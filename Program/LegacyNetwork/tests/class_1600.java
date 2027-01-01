package net.minecraft;

import java.util.ArrayList;
import java.util.List;

/** Minimal intermediary chat, wrapped lines in newest-first order. */
public final class class_1600 {
    public static final class_1600 CLIENT = new class_1600();
    public static class_1600 method_2965() { return CLIENT; }
    public final class_1600 field_3820 = this, field_3814 = this;
    public class_1600 method_983() { return this; }
    public int method_954(String text) { return text.length() * 5; }
    String tooltip;
    public int method_956(String text, int x, int y, int color) { tooltip = text; return 0; }
    public static final class Line {
        final int id;
        final String text;
        Line(int id, String text) { this.id = id; this.text = text; }
        public int method_836() { return id; }
        public String method_834() { return text; }
    }
    private final List<Line> field_5713 = new ArrayList<>();
    Line selected;
    private Line field_1175;
    private int field_1176;
    public class_1600 method_897(int x, int y) {
        field_1175 = selected;
        field_1176 = x;
        return selected == null ? null : this;
    }
    public void method_899(String text, int id) {
        if (!"§fМир открыт через §bSteam§r §c[Закрыть доступ]§r".equals(text)) throw new AssertionError(text);
        int split = text.indexOf("рыть");
        field_5713.add(new Line(id, " §c" + text.substring(split)));
        field_5713.add(new Line(id, text.substring(0, split)));
        selected = field_5713.get(0);
    }
}
