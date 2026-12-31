package com.codedisaster.steamworks;
public class SteamNativeHandle {
    public static long getNativeHandle(SteamNativeHandle value) { return value == SteamID.OWNER ? 11 : 12; }
}
