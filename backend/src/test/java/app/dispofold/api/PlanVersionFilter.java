package app.dispofold.api;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;

import io.quarkus.test.junit.callback.QuarkusTestBeforeEachCallback;
import io.quarkus.test.junit.callback.QuarkusTestMethodContext;
import io.restassured.RestAssured;
import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;

/**
 * Tests that only need a plan planned or a month closed do not ask for the version of the plan themselves: this adds the
 * current one (If-Match) to a solve or a close without that header. A test that is about the check sets the header.
 */
public class PlanVersionFilter implements Filter, QuarkusTestBeforeEachCallback {

    private static final Pattern PATH = Pattern.compile("^(.*)/api/plans/([^/]+)/(solve|finalize)$");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Duration TIMEOUT = Duration.ofSeconds(60);
    private static boolean installed;

    @Override
    public synchronized void beforeEach(QuarkusTestMethodContext context) {
        if (!installed) {
            RestAssured.filters(this);
            installed = true;
        }
    }

    @Override
    public Response filter(FilterableRequestSpecification request, FilterableResponseSpecification response,
            FilterContext ctx) {
        Matcher m = PATH.matcher(request.getURI());
        if ("POST".equals(request.getMethod()) && m.matches() && !request.getHeaders().hasHeaderWithName("If-Match")) {
            request.header("If-Match", versionOf(m.group(1), m.group(2),
                    request.getHeaders().getValue("Authorization"), TIMEOUT));
        }
        return ctx.next(request, response);
    }

    /**
     * The version of the plan, "none" without one. HTTP/1.1, as the tests and the browsers speak it: the JDK's
     * client asks to switch an open connection to HTTP/2 by default, and an answer that arrives during the switch can get
     * lost in it (seen with 17 KB, a planned month): it then waits until the server closes the idle connection after 30
     * minutes. The time limit covers the wait for the start of the answer: without one the test fails here.
     */
    static String versionOf(String base, String month, String authorization, Duration timeout) {
        HttpRequest.Builder get = HttpRequest.newBuilder(URI.create(base + "/api/plans/" + month)).timeout(timeout);
        if (authorization != null) {
            get.header("Authorization", authorization);
        }
        try {
            HttpResponse<String> r = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
                    .send(get.build(), HttpResponse.BodyHandlers.ofString());
            // a refusal has no version: the solve or the close itself gets the same one
            JsonNode updated = r.statusCode() == 200 ? MAPPER.readTree(r.body()).path("plan").path("updated")
                    : MissingNode.getInstance();
            return updated.isTextual() ? updated.asText() : "none";
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("No version of the plan " + month + ": its request got no answer", e);
        }
    }
}
