package com.codedisaster.steamworks;
public final class SteamID extends SteamNativeHandle {
    public static final SteamID OWNER = new SteamID();
    public static SteamID createFromNativeHandle(long id) { return id == 11 ? OWNER : new SteamID(); }
}
