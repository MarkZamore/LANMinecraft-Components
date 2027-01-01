package link.e4steam;

import java.util.function.UnaryOperator;

public record Mirror(String text) {
    public static String ready, clicked, command, hover;
    public static Mirror translatable(String key, Object... args) { return literal(key); }
    public static Mirror literal(String value) { return new Mirror(value); }
    public static Mirror append(Mirror a, Mirror b) { return literal(a.text() + b.text()); }
    public static Mirror withStyle(Mirror label, UnaryOperator<Mirror> transform) { return transform.apply(label); }
    public Mirror action(String value, Mirror tooltip) {
        clicked = text;
        command = value;
        hover = tooltip.text();
        return this;
    }
    public static void addMessageIf(Mirror message, boolean current) {
        if (current) ready = message.text();
    }
}
