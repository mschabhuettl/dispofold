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

    /** The status of an HTTP/2 request; {@code body} null sends none (the stream ends with the headers). */
    static int http2(HttpMethod method, String path, byte[] body) throws Exception {
        Vertx vertx = Vertx.vertx();
        try {
            return vertx.createHttpClient(new HttpClientOptions().setProtocolVersion(HttpVersion.HTTP_2)
                    .setHttp2ClearTextUpgrade(false)).request(method, RestAssured.port, "127.0.0.1", path)
                    .compose(req -> {
                        if (body == null) {
                            req.end();
                        } else {
                            req.putHeader("Content-Type", "application/octet-stream");
                            req.setChunked(true);
                            req.end(Buffer.buffer(body));
                        }
                        return req.response();
                    }).map(r -> {
                        assertThat(r.version()).isEqualTo(HttpVersion.HTTP_2);
                        return r.statusCode();
                    }).toCompletionStage().toCompletableFuture().get(60, TimeUnit.SECONDS);
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(20, TimeUnit.SECONDS);
        }
    }

    @Test
    void overHttp2ARequestWithoutBodyIsFine() throws Exception {
        // Quarkus pauses every request before the end of its stream is seen: a GET without body is not ended yet
        // when the limit looks at it, so the refusal without a length is kept to the methods that carry bodies
        assertThat(http2(HttpMethod.GET, "/api/me", null)).isEqualTo(200);
        assertThat(http2(HttpMethod.POST, ORDINARY, new byte[1000])).isEqualTo(411);
    }

    @Test
    void noEndpointReadsABodyOfAMethodWithoutBody() throws Exception {
        // so a body sent with GET, HEAD, DELETE or OPTIONS (HTTP/2, without a length) is never taken into memory
        java.util.List<String> found = new java.util.ArrayList<>();
        java.util.Set<String> resources = new java.util.TreeSet<>();
        // the program with its shipped extensions, and the example extension the tests build
        for (String folder : java.util.List.of("target/classes", "target/test-classes")) {
            java.nio.file.Path classes = java.nio.file.Path.of(folder);
            try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(classes)) {
                for (java.nio.file.Path f : files.filter(x -> x.toString().endsWith(".class"))
                        .filter(x -> folder.equals("target/classes")
                                || classes.relativize(x).startsWith(java.nio.file.Path.of("app/dispofold/plugins")))
                        .toList()) {
                    String name = classes.relativize(f).toString().replace(java.io.File.separatorChar, '.')
                            .replaceAll("\\.class$", "");
                    Class<?> type = Class.forName(name, false, getClass().getClassLoader());
                    if (!type.isAnnotationPresent(jakarta.ws.rs.Path.class)) {
                        continue;
                    }
                    resources.add(type.getSimpleName());
                    for (java.lang.reflect.Method m : type.getDeclaredMethods()) {
                        boolean noBody = m.isAnnotationPresent(jakarta.ws.rs.GET.class)
                                || m.isAnnotationPresent(jakarta.ws.rs.HEAD.class)
                                || m.isAnnotationPresent(jakarta.ws.rs.DELETE.class)
                                || m.isAnnotationPresent(jakarta.ws.rs.OPTIONS.class);
                        for (java.lang.reflect.Parameter p : m.getParameters()) {
                            if (noBody && !CONTEXT.contains(p.getType()) && java.util.Arrays.stream(
                                    p.getAnnotations()).noneMatch(a -> NOT_BODY.contains(a.annotationType()
                                            .getSimpleName()))) {
                                found.add(type.getSimpleName() + "." + m.getName());
                            }
                        }
                    }
                }
            }
        }
        assertThat(resources).contains("BackupResource", "BeispielResource");
        assertThat(found).isEmpty();
    }

    /**
     * Annotations of parameters that are no body (of JAX-RS and RESTEasy Reactive); any other parameter, also one
     * with only {@code @Valid}, {@code @FormParam} or {@code @RestForm}, is the body.
     */
    static final java.util.Set<String> NOT_BODY = java.util.Set.of("PathParam", "QueryParam", "HeaderParam",
            "CookieParam", "MatrixParam", "BeanParam", "Context", "RestPath", "RestQuery",
            "RestHeader", "RestCookie", "RestMatrix");

    /** Parameters that are no body. */
    static final java.util.Set<Class<?>> CONTEXT = java.util.Set.of(jakarta.ws.rs.core.SecurityContext.class,
            jakarta.ws.rs.core.UriInfo.class, jakarta.ws.rs.core.HttpHeaders.class, jakarta.ws.rs.core.Request.class,
            io.vertx.ext.web.RoutingContext.class, io.vertx.core.http.HttpServerRequest.class,
            io.vertx.core.http.HttpServerResponse.class);

    @Test
    void theUpdateUploadHasTheUsualLimitInTheServerBuild() throws Exception {
        // the update of the desktop program does not exist here: no exception from the 50 MB
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + RestAssured.port
                + BodyLimit.UPDATE_FILE)).header("Content-Type", "application/octet-stream").expectContinue(true)
                .POST(HttpRequest.BodyPublishers.ofByteArray(BIG)).build();
        assertThat(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
                .send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(413);
    }
}
