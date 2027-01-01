package net.minecraft;

import link.e4steam.E4steamClient;
import link.e4steam.legacy164.Legacy164Client;
import link.e4steam.retro.RetroBootstrap;
import org.lwjgl.input.Mouse;

public final class class_359 extends class_388 {
    private int ordinary;
    protected void method_1026(int x, int y, int button) { ordinary++; }
    public void method_1025(int x, int y, float time) {}

    public static void main(String[] args) {
        class_359 screen = new class_359();
        class_1600 mc = class_1600.CLIENT;
        new Legacy164Client().showSharingReady("private");
        Mouse.x = 0;
        screen.method_1026(0, 0, 0); // continuation indent
        Mouse.x = 5;
        screen.method_1025(318, 7, 0F);
        if (!"Закрыть доступ к миру".equals(mc.tooltip)) throw new AssertionError("missing hover");
        screen.method_1026(0, 0, 1);
        screen.method_1026(0, 0, 0);
        class_1600.Line current = mc.selected;
        mc.selected = new class_1600.Line(0, current.text);
        screen.method_1026(0, 0, 0); // identical ordinary message
        mc.selected = current;
        E4steamClient.session = new E4steamClient();
        screen.method_1026(0, 0, 0); // previous host session
        if (RetroBootstrap.stops != 1 || screen.ordinary != 4) throw new AssertionError("wrong action");
        System.out.println("PASS: Legacy Fabric 1.6.4 wrapped stop action, hover, message ID and session guard");
    }
}
