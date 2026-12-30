package app.dispofold.plugins.sp5;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.callback.QuarkusTestBeforeEachCallback;
import io.quarkus.test.junit.callback.QuarkusTestMethodContext;
import io.restassured.RestAssured;
import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;

/**
 * A save of the settings carries the revision of the copy it changes. Tests that only need other settings stored do not
 * read it themselves: this adds the current one to a save whose body has none. A test about the check sends its own
 * (an empty one counts as missing).
 */
public class SettingsRevisionFilter implements Filter, QuarkusTestBeforeEachCallback {

    private static final String PATH = "/api/plugins/sp5/einstellungen";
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
        if ("PUT".equals(request.getMethod()) && request.getURI().endsWith(PATH) && request.getBody() != null) {
            JsonNode body = null;
            try {
                body = MAPPER.readTree(request.<Object> getBody().toString());
            } catch (Exception e) {
                // not JSON: the test is about that
            }
            if (body instanceof ObjectNode o && !o.has("revision")) {
                try {
                    o.put("revision", revision(request));
                    request.body(MAPPER.writeValueAsString(o));
                } catch (Exception e) {
                    throw new IllegalStateException("No revision of the settings: its request got no answer", e);
                }
            }
        }
        return ctx.next(request, response);
    }

    private static String revision(FilterableRequestSpecification request) throws Exception {
        HttpRequest.Builder get = HttpRequest.newBuilder(URI.create(request.getURI())).timeout(java.time.Duration.ofSeconds(60));
        if (request.getHeaders().hasHeaderWithName("Authorization")) {
            get.header("Authorization", request.getHeaders().getValue("Authorization"));
        }
        // HTTP/1.1: the JDK client's switch to HTTP/2 on an open connection can lose an answer (see PlanVersionFilter)
        HttpResponse<String> r = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build().send(get.build(), HttpResponse.BodyHandlers.ofString());
        return MAPPER.readTree(r.body()).path("revision").asText("");
    }
}
