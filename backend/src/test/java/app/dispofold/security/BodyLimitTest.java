package app.dispofold.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.RestAssured;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;

/**
 * The server build accepts bodies up to 1 GiB only for the upload of a full backup; an ordinary endpoint that takes
 * its whole body into memory refuses more than 50 MB before reading it, however the size is given. As a planner, so
 * that only the size can be the reason.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class BodyLimitTest {

    static final String ORDINARY = "/api/data/corrections/check";
    static final byte[] BIG = new byte[(int) BodyLimit.SMALL + 1];

    /** With "Expect: 100-continue" the client sends the body only if the server asks for it (no broken pipe). */
    static int post(HttpRequest.BodyPublisher body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + RestAssured.port + ORDINARY))
                .header("Content-Type", "application/octet-stream").expectContinue(true).POST(body).build();
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
                .send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void withALargerContentLengthIs413() throws Exception {
        assertThat(post(HttpRequest.BodyPublishers.ofByteArray(BIG))).isEqualTo(413);
        // up to the limit the endpoint gets the body and refuses it as no corrections file (not UTF-8)
        byte[] limit = new byte[(int) BodyLimit.SMALL];
        java.util.Arrays.fill(limit, (byte) 0xFF);
        assertThat(post(HttpRequest.BodyPublishers.ofByteArray(limit))).isEqualTo(400);
    }

    @Test
    void chunkedIs411() throws Exception {
        // an input stream has no known length: HTTP/1.1 chunked
        assertThat(post(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(BIG))))
                .isEqualTo(411);
    }

    @Test
    void withoutContentLengthOverHttp2Is411() throws Exception {
        // HTTP/1.1 has a body only with Content-Length or chunked; HTTP/2 may send one without either
        Vertx vertx = Vertx.vertx();
        try {
            int status = vertx.createHttpClient(new HttpClientOptions().setProtocolVersion(HttpVersion.HTTP_2)
                    .setHttp2ClearTextUpgrade(false))
                    .request(HttpMethod.POST, RestAssured.port, "127.0.0.1", ORDINARY).compose(req -> {
                        req.putHeader("Content-Type", "application/octet-stream");
                        req.setChunked(true);
                        req.end(Buffer.buffer(BIG));
                        return req.response();
                    }).map(r -> {
                        assertThat(r.version()).isEqualTo(HttpVersion.HTTP_2);
                        return r.statusCode();
                    }).toCompletionStage().toCompletableFuture().get(60, TimeUnit.SECONDS);
            assertThat(status).isEqualTo(411);
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(20, TimeUnit.SECONDS);
        }
    }
}
