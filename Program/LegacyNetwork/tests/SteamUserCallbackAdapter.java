package com.codedisaster.steamworks;

enum SteamResult { OK, Fail }
class SteamAuth { enum AuthSessionResponse { OK, Canceled } }
interface SteamUserCallback {
    void onAuthSessionTicket(SteamAuthTicket ticket, SteamResult result);
    void onValidateAuthTicket(SteamID peer, SteamAuth.AuthSessionResponse result, SteamID owner);
}

/** Exact steamworks4j dispatch descriptors. Verify the original callback still runs. */
public final class SteamUserCallbackAdapter {
    public int called;
    private final SteamUserCallback user = new SteamUserCallback() {
        public void onAuthSessionTicket(SteamAuthTicket ticket, SteamResult result) { called++; }
        public void onValidateAuthTicket(SteamID peer, SteamAuth.AuthSessionResponse result, SteamID owner) { called++; }
    };
    public void issue(long id, boolean ok) {
        user.onAuthSessionTicket(new SteamAuthTicket(id), ok ? SteamResult.OK : SteamResult.Fail);
    }
    public void validate(long id, boolean ok) {
        SteamID peer = SteamID.createFromNativeHandle(id);
        user.onValidateAuthTicket(peer, ok ? SteamAuth.AuthSessionResponse.OK : SteamAuth.AuthSessionResponse.Canceled, peer);
    }
}
