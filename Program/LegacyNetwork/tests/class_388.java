package net.minecraft;
public class class_388 {
    public int field_1230 = 320;
    public static void method_988(int left, int top, int right, int bottom, int color) {
        if (left < 0 || top < 0 || right > 320 || bottom <= top) throw new AssertionError("tooltip bounds");
    }
}
