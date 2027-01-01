package link.e4steam.retro;

/** Mirrors the plain host callback shipped by Legacy Fabric lf164.1. */
public interface RetroPlatform {
    void showMessage(String text);
    default void showSharingReady(String endpoint) {
        showMessage("e4steam: " + endpoint);
        showMessage("/e4steam invite - invite Steam friends");
        showMessage("/e4steam stop - stop sharing");
    }
}
