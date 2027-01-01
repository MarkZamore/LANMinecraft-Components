package net.minecraft.client.gui;

public final class GuiShareToLan {
    public String printed;
    public int updates;
    public void print(String text) { printed = text; }
    public void open(String port) {
        String text;
        if (port != null) text = "commands.publish.started".concat(port);
        else text = "commands.publish.failed";
        print(text);
        updates++;
    }
}
