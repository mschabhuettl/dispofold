package app.dispofold.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.http.Cookie;

/** Server build: a logged-in browser writes only from the app's own pages, also where no body is sent. */
@QuarkusTest
class SameOriginWritesTest {

    static String own() {
        return "http://localhost:" + RestAssured.port;
    }

    @Test
    void writesFromAnotherPageAreRefused() {
        Cookie cookie = LoginTest.login("planer", "planpw");
        // a page on a neighbouring host is the same site: SameSite=Strict still sends the cookie
        given().cookie(cookie).header("Origin", "https://andere.example.org").header("Sec-Fetch-Site", "same-site")
                .post("/api/plans/2027-01/finalize").then().statusCode(403)
                .body("code", equalTo("security.foreignOrigin"));
        given().cookie(cookie).header("Origin", "https://andere.example.org").post("/api/plans/2027-01/finalize")
                .then().statusCode(403).body("code", equalTo("security.foreignOrigin"));
        given().cookie(cookie).header("Sec-Fetch-Site", "cross-site").post("/api/logout").then().statusCode(403);
        given().cookie(cookie).header("Origin", "null").post("/api/logout").then().statusCode(403);
        given().cookie(cookie).header("Origin", "http://localhost:1").post("/api/logout").then().statusCode(403);
        // reading stays as it is
        given().cookie(cookie).header("Origin", "https://andere.example.org").header("Sec-Fetch-Site", "same-site")
                .get("/api/me").then().statusCode(200);
    }

    @Test
    void theOwnPagesAndClientsWithoutABrowserMayWrite() {
        // a logout ends the sessions of the user: each one is made with a login of its own
        Cookie cookie;
        cookie = LoginTest.login("planer", "planpw");
        given().cookie(cookie).header("Origin", own()).header("Sec-Fetch-Site", "same-origin").post("/api/logout")
                .then().statusCode(204);
        cookie = LoginTest.login("planer", "planpw");
        given().cookie(cookie).header("Origin", own()).post("/api/logout").then().statusCode(204);
        // a page with Referrer-Policy no-referrer sends Origin: null on its own writes; Sec-Fetch-Site still tells
        cookie = LoginTest.login("planer", "planpw");
        given().cookie(cookie).header("Origin", "null").header("Sec-Fetch-Site", "same-origin").post("/api/logout")
                .then().statusCode(204);
        // neither header: not a browser (a script with the cookie)
        cookie = LoginTest.login("planer", "planpw");
        given().cookie(cookie).post("/api/logout").then().statusCode(204);
        // the login form is not affected
        given().redirects().follow(false).header("Origin", "null").formParam("j_username", "planer")
                .formParam("j_password", "planpw").post("/j_security_check").then().statusCode(302)
                .header("Location", not(containsString("error")));
    }
}
