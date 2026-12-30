package app.dispofold.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * The version the filter adds is the one of the plan or none: when its own request gets no answer, the test fails with
 * that, not with the 409 plan.changed that a wrong version would bring.
 */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PlanVersionFilterTest {

    static final Duration SHORT = Duration.ofMillis(500);

    @Test
    void aServerThatNeverAnswersEndsTheWait() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            // the connection is accepted by the system, nobody answers
            assertThatThrownBy(() -> PlanVersionFilter.versionOf(base(server), "2063-05", null, SHORT))
                    .hasMessageContaining("2063-05").hasCauseInstanceOf(HttpTimeoutException.class);
        }
    }

    @Test
    void aConnectionClosedWithoutAnswerIsNoVersion() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            // every connection: the client tries a closed one again
            CompletableFuture.runAsync(() -> {
                while (!server.isClosed()) {
                    answer(server, "").join();
                }
            });
            assertThatThrownBy(() -> PlanVersionFilter.versionOf(base(server), "2063-05", null, Duration.ofSeconds(10)))
                    .hasMessageContaining("2063-05").hasCauseInstanceOf(IOException.class);
        }
    }

    @Test
    void thePlanGivesItsVersionAndAnAnswerWithoutPlanGivesNone() throws Exception {
        assertThat(versionIn("200 OK", "{\"plan\":{\"updated\":\"2063-05-01T10:00:00Z\"}}"))
                .isEqualTo("2063-05-01T10:00:00Z");
        assertThat(versionIn("200 OK", "{\"plan\":{\"updated\":null}}")).isEqualTo("none");
        // the call itself then gets the same refusal
        assertThat(versionIn("403 Forbidden", "")).isEqualTo("none");
    }

    static String versionIn(String status, String body) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> request = answer(server, "HTTP/1.1 " + status + "\r\nContent-Length: "
                    + body.length() + "\r\nConnection: close\r\n\r\n" + body);
            String version = PlanVersionFilter.versionOf(base(server), "2063-05", null, Duration.ofSeconds(10));
            // no switch to HTTP/2 on the open connection: the other tests speak HTTP/1.1 as well
            assertThat(request.get(10, TimeUnit.SECONDS)).startsWith("GET /api/plans/2063-05 HTTP/1.1")
                    .doesNotContainIgnoringCase("upgrade");
            return version;
        }
    }

    /** Reads the head of one request, sends the text and closes. */
    static CompletableFuture<String> answer(ServerSocket server, String text) {
        return CompletableFuture.supplyAsync(() -> {
            try (Socket s = server.accept()) {
                StringBuilder head = new StringBuilder();
                for (int c; head.indexOf("\r\n\r\n") < 0 && (c = s.getInputStream().read()) >= 0;) {
                    head.append((char) c);
                }
                s.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
                return head.toString();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    static String base(ServerSocket server) {
        return "http://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort();
    }
}
