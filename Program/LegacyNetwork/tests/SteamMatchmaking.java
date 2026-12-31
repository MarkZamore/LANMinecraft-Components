package com.codedisaster.steamworks;

import java.util.HashMap;
import java.util.Map;

public final class SteamMatchmaking {
    public final Map<String, String> entries = new HashMap<>();
    public String getLobbyData(SteamID lobby, String key) { return entries.get(key); }
    public SteamID getLobbyOwner(SteamID lobby) { return SteamID.OWNER; }
    public boolean setLobbyData(SteamID lobby, String key, String value) {
        entries.put(key, value);
        return true;
    }
}
