package com.codedisaster.steamworks;
public final class SteamAuthTicket extends SteamNativeHandle {
    final long id;
    public SteamAuthTicket(long id) { this.id = id; }
    public boolean isValid() { return id != 0; }
}
