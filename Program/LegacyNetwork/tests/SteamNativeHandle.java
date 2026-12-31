package com.codedisaster.steamworks;
public class SteamNativeHandle {
    public static long getNativeHandle(SteamNativeHandle value) {
        if (value instanceof SteamAuthTicket) return ((SteamAuthTicket) value).id;
        return value == SteamID.OWNER ? 11 : 12;
    }
}
