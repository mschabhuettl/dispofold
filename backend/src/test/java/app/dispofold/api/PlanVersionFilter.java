package app.dispofold.api;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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
            request.header("If-Match", versionOf(m.group(1), m.group(2), request));
        }
        return ctx.next(request, response);
    }

    private static String versionOf(String base, String month, FilterableRequestSpecification request) {
        try {
            HttpRequest.Builder get = HttpRequest.newBuilder(URI.create(base + "/api/plans/" + month));
            if (request.getHeaders().hasHeaderWithName("Authorization")) {
                get.header("Authorization", request.getHeaders().getValue("Authorization"));
            }
            HttpResponse<String> r = HttpClient.newHttpClient().send(get.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode updated = MAPPER.readTree(r.body()).path("plan").path("updated");
            return updated.isTextual() ? updated.asText() : "none";
        } catch (Exception e) {
            return "none";
        }
    }
}
