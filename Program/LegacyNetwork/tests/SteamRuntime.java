package link.e4steam.steam;

import com.codedisaster.steamworks.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

public final class SteamRuntime implements SteamBridgeRuntime {
    final User user;
    byte[] sent;
    SteamRuntime(int ticket) { user = new User(ticket); }
    public boolean sendData(SteamConnectionBridge bridge, byte[] bytes) { sent = bytes; return true; }
    private CompletableFuture<Void> submitSteamTask(Callable<Void> call) throws Exception {
        return CompletableFuture.completedFuture(call.call());
    }

    public static final class User {
        final int ticket;
        int canceled, ended;
        public enum Begin { OK, Duplicate }
        User(int ticket) { this.ticket = ticket; }
        public SteamAuthTicket getAuthSessionTicket(ByteBuffer buffer, int[] size) {
            buffer.putInt(ticket);
            size[0] = 4;
            return new SteamAuthTicket(ticket);
        }
        public Begin beginAuthSession(ByteBuffer proof, SteamID peer) {
            return proof.remaining() == 4 && proof.getInt() == 3 - ticket ? Begin.OK : Begin.Duplicate;
        }
        public void cancelAuthTicket(SteamAuthTicket handle) { canceled++; }
        public void endAuthSession(SteamID id) { ended++; }
    }

    static void check(boolean value) {
        if (!value) throw new AssertionError("Auth ticket policy");
    }
    public static void main(String[] args) throws Exception {
        SteamUserCallbackAdapter events = new SteamUserCallbackAdapter();
        for (int pass = 0; pass < 3; pass++) {
            SteamRuntime a = new SteamRuntime(1), b = new SteamRuntime(2);
            SteamConnectionBridge host = new SteamConnectionBridge(a, true);
            SteamConnectionBridge guest = new SteamConnectionBridge(b, false);
            Class.forName("minecraft.portable.identity.PortableDirectBridgeHooks")
                .getMethod("guest", long.class, boolean.class).invoke(null, 11L, true);
            host.start();
            guest.start();
            check(a.sent == null && b.sent == null);
            events.issue(2, true);
            check(b.sent != null);
            if (pass == 0) {
                host.acceptSteamData("\0LANMinecraft/direct/1".getBytes(StandardCharsets.US_ASCII));
                check(host.closed);
            } else {
                host.acceptSteamData(b.sent);
                check(!host.closed && a.sent == null);
                events.validate(11, true); // wrong peer
                check(a.sent == null);
                events.validate(12, pass == 2);
                if (pass == 1) check(host.closed && a.user.ended == 1);
                else {
                    check(a.sent == null);
                    events.issue(1, true);
                    check(a.sent != null);
                    b.sent = null;
                    guest.acceptSteamData(a.sent);
                    check(!guest.closed && b.sent == null);
                    events.validate(11, true);
                    check(new String(b.sent, StandardCharsets.US_ASCII).equals("\0LANMinecraft/approved/2"));
                    events.validate(12, false);
                    check(host.closed && a.user.canceled == 1 && a.user.ended == 1);
                }
            }
            guest.close(true);
            check(b.user.canceled == 1 && b.user.ended == (pass == 2 ? 1 : 0));
        }
        check(events.called == 10);
        System.out.println("PASS: mutual Steam ticket order, rejection, downgrade, revocation and cleanup");
    }
}
