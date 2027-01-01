package app.dispofold.desktop;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** What the app writes to the launcher (its stdout in the desktop program) while it is open. */
public final class ProtocolCapture implements AutoCloseable {

    private final PrintStream before = DesktopMain.protocol;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    public ProtocolCapture() {
        DesktopMain.protocol = new PrintStream(out, true, StandardCharsets.UTF_8);
    }

    public String text() {
        return out.toString(StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        DesktopMain.protocol = before;
    }
}
