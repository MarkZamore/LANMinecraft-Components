package link.e4steam.steam;

import link.e4steam.Mirror;

public final class SteamSession {
    public int localPort() { return 12345; }
    public void showReadyMessage(String address) {
        Mirror message = address.isEmpty()
                ? Mirror.translatable("text.e4steam_minecraft.privateLobbyReady")
                : Mirror.translatable("text.e4steam_minecraft.domainAssigned", address);
        Mirror close = Mirror.withStyle(Mirror.translatable("text.e4steam_minecraft.clickToStop"),
                s -> s.action("/e4steam stop", Mirror.translatable("text.e4steam_minecraft.stopSharingHelp")));
        Mirror invite = Mirror.withStyle(Mirror.translatable("text.e4steam_minecraft.inviteFriends"),
                s -> s.action("/e4steam invite", Mirror.literal("invite")));
        Mirror ready = Mirror.append(Mirror.append(Mirror.append(message, Mirror.literal(" [")), invite),
                Mirror.append(Mirror.literal("] ["), Mirror.append(close, Mirror.literal("]"))));
        Mirror.addMessageIf(ready, true);
    }
    public void showFailureMessage() {
        Mirror.addMessageIf(Mirror.translatable("text.e4steam_minecraft.error"), true);
    }
}
