package link.e4steam.steam;

import com.codedisaster.steamworks.*;
import java.net.Socket;

/** No network or Steam native library. Exercises the packaged Java 8 agent using e4steam signatures. */
public final class SteamLobbyManager {
    private final SteamMatchmaking matchmaking = new SteamMatchmaking();
    private int accepted;

    private boolean requestJoin(SteamID lobby, SteamID friend, boolean directory) {
        accepted++;
        return true;
    }

    public static void main(String[] args) {
        SteamLobbyManager manager = new SteamLobbyManager();
        SteamMatchmaking api = manager.matchmaking;
        SteamID lobby = new SteamID();
        String display = "lanminecraft_display";
        api.entries.put(display, "1");
        if (!"0".equals(api.getLobbyData(lobby, display)) || manager.requestJoin(lobby, SteamID.OWNER, false))
            throw new AssertionError("Steam-only world accepted as direct");
        api.setLobbyData(lobby, "e4steam_protocol", "3");
        api.setLobbyData(lobby, display, "1");
        if (!"1".equals(api.entries.get(display)) || !"1".equals(api.entries.get("lanminecraft_route")) ||
            !"3".equals(api.getLobbyData(lobby, "e4steam_protocol")) || api.entries.size() != 3 ||
            !manager.requestJoin(lobby, SteamID.OWNER, false) || manager.requestJoin(lobby, lobby, false) ||
            manager.accepted != 1) throw new AssertionError("Mixed route selection failed");
        System.setProperty("lanminecraft.allowSteam", "false");
        api.setLobbyData(lobby, display, "1");
        if (!"2".equals(api.entries.get(display)) || !"1".equals(api.getLobbyData(lobby, display)) ||
            !manager.requestJoin(lobby, SteamID.OWNER, false)) throw new AssertionError("Direct-only marker");
        if (!"Radmin VPN".equals(link.e4steam.legacy164.LegacyDiscovery.displayAddress()) ||
            !"Radmin VPN".equals(net.minecraft.client.gui.ServerListEntryLanDetected.e4steam$showSteamTransport()) ||
            !"Radmin VPN".equals(net.minecraft.client.gui.screen.ServerSelectionList.LanDetectedEntry.e4steam$drawSteamWorld()))
            throw new AssertionError("Legacy row label");
        System.out.println("PASS: legacy route labels, owner checks and dual publication policy");
    }
}

interface SteamBridgeRuntime { boolean sendData(SteamConnectionBridge bridge, byte[] data); }
class SteamConnectionBridge {
    boolean closed;
    private SteamBridgeRuntime runtime;
    private long remoteSteamId;
    private Socket socket;
    private boolean hostSide;
    SteamConnectionBridge(SteamBridgeRuntime runtime, boolean host) {
        this.runtime = runtime;
        this.hostSide = host;
        this.remoteSteamId = host ? 12 : 11;
    }
    void start() { throw new AssertionError("Direct did not negotiate"); }
    void acceptSteamData(byte[] data) { throw new AssertionError("Ticket reached game"); }
    void close(boolean notifyPeer) { closed = true; }
    boolean isClosed() { return closed; }
}
