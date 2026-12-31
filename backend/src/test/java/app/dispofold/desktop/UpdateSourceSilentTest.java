package app.dispofold.desktop;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.desktop.UpdateService.Settings;
import app.dispofold.desktop.UpdateService.UpdateException;

/** An update source that stops answering ends the check and the download with a message, wherever it stops. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class UpdateSourceSilentTest {

    /** Redirect whose announced body never comes: the client reads it before it goes on. */
    static final String STUCK_REDIRECT = "HTTP/1.1 302 Found\r\nLocation: /next\r\nContent-Length: 10\r\n\r\n";

    @TempDir
    Path dir;

    private ServerSocket server;
    private UpdateService updates;

    /** What the server sends for a path; empty: nothing. The connection stays open. */
    private volatile String latest = "";

    @BeforeEach
    void start() throws IOException {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Thread.ofVirtual().start(() -> answer(s));
                } catch (IOException e) {
                    return; // the test is over
                }
            }
        });
        updates = new UpdateService();
        updates.mapper = new ObjectMapper();
        updates.dataDir = dir.resolve("daten");
        updates.versionsDir = Optional.empty();
        updates.applicationVersion = "1.2.0";
        updates.flatpakOverride = Optional.of(false);
        updates.packageMarkerOverride = Optional.of(dir.resolve("no-marker"));
        updates.sourceAnswer = Duration.ofSeconds(1);
        updates.downloadAnswer = Duration.ofSeconds(1);
    }

    @AfterEach
    void stop() throws IOException {
        server.close();
    }

    @Test
    void aSourceThatNeverAnswersEndsTheCheck() {
        assertThatThrownBy(() -> updates.find(url("/latest"))).isInstanceOf(UpdateException.class)
                .hasMessage("Die Update-Quelle ist nicht erreichbar.");
    }

    @Test
    void aRedirectThatStopsHalfwayEndsTheCheck() {
        latest = STUCK_REDIRECT;
        assertThatThrownBy(() -> updates.find(url("/latest"))).isInstanceOf(UpdateException.class)
                .hasMessage("Die Update-Quelle ist nicht erreichbar.");
    }

    @Test
    void aRedirectThatStopsHalfwayEndsTheDownload() throws IOException {
        String body = "{\"tag_name\":\"v1.3.0\",\"assets\":[{\"name\":\"dispofold-1.3.0-update.zip\","
                + "\"browser_download_url\":\"" + url("/file") + "\"}]}";
        latest = "HTTP/1.1 200 OK\r\nContent-Length: " + body.length() + "\r\n\r\n" + body;
        updates.dataDir.toFile().mkdirs();
        updates.save(new Settings(url("/latest"), false));
        assertThatThrownBy(() -> updates.install()).isInstanceOf(UpdateException.class)
                .hasMessage("Das Update konnte nicht geladen werden.");
    }

    private String url(String path) {
        return "http://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort() + path;
    }

    /** Answers every request of a connection. */
    private void answer(Socket s) {
        try {
            while (true) {
                StringBuilder head = new StringBuilder();
                while (head.indexOf("\r\n\r\n") < 0) {
                    int c = s.getInputStream().read();
                    if (c < 0) {
                        return;
                    }
                    head.append((char) c);
                }
                String text = head.indexOf("GET /file ") == 0 ? STUCK_REDIRECT : latest;
                s.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            // the client gave up
        }
    }
}
