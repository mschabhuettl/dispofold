package app.dispofold.security;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.oneOf;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.Cookie;

/** Real form login without test security shortcuts. */
@QuarkusTest
class LoginTest {

    static Cookie login(String user, String password) {
        Cookie cookie = given().redirects().follow(false)
                .formParam("j_username", user).formParam("j_password", password)
                .post("/j_security_check")
                .then().statusCode(302).header("Location", not(containsString("error")))
                .extract().detailedCookie("quarkus-credential");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    @Test
    void anonymousApiGets401AndPagesRedirect() {
        given().redirects().follow(false).get("/api/me").then().statusCode(401);
        given().redirects().follow(false).post("/api/logout").then().statusCode(401);
        given().redirects().follow(false).get("/").then().statusCode(302)
                .header("Location", containsString("/login.html"));
        given().redirects().follow(false).get("/q/health/live").then().statusCode(200);
        given().redirects().follow(false).get("/js/login-TESTTEST.js").then().statusCode(not(equalTo(302)));
        given().redirects().follow(false).get("/css/app.css").then().statusCode(not(equalTo(302)));
    }

    @Test
    void plainPasswordLogin() {
        Cookie cookie = login("planer", "planpw");
        given().cookie(cookie).get("/api/me").then().statusCode(200)
                .body("username", equalTo("planer")).body("role", equalTo("planner"));
    }

    @Test
    void bcryptLoginAndLogout() {
        Cookie cookie = login("leser", "geheim");
        given().cookie(cookie).get("/api/me").then().statusCode(200).body("role", equalTo("viewer"));
        given().cookie(cookie).redirects().follow(false).post("/api/logout").then().statusCode(204)
                .header("Set-Cookie", containsString("quarkus-credential="));
    }

    @Inject
    SessionEpochs epochs;

    @Inject
    javax.sql.DataSource dataSource;

    @Test
    void aCopyOfTheCookieIsRefusedAfterTheLogout() {
        Cookie mine = login("leser", "geheim");
        Cookie copy = mine;
        Cookie other = login("leser", "geheim");
        given().cookie(copy).get("/api/me").then().statusCode(200);
        given().cookie(mine).post("/api/logout").then().statusCode(204);
        // the copy of the cookie and the session of the same user in another browser are over, on every request
        given().redirects().follow(false).cookie(copy).get("/api/me").then().statusCode(oneOf(302, 401));
        given().redirects().follow(false).cookie(other).get("/api/me").then().statusCode(oneOf(302, 401));
        // also when the server asks the database again (after a restart) and for another user nothing changed
        epochs.forget();
        given().redirects().follow(false).cookie(copy).get("/api/me").then().statusCode(oneOf(302, 401));
        Cookie planner = login("planer", "planpw");
        given().cookie(planner).get("/api/me").then().statusCode(200);
        // a new login works
        Cookie again = login("leser", "geheim");
        given().cookie(again).get("/api/me").then().statusCode(200).body("role", equalTo("viewer"));
        given().cookie(again).get("/api/me").then().statusCode(200);
    }

    @Test
    void aLogoutThatCannotEndTheSessionsSaysSoWithACodeAndIsLogged() {
        SessionEpochs real = io.quarkus.arc.ClientProxy.unwrap(epochs);
        app.dispofold.store.Store was = real.store;
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(AuthResource.class.getName());
        java.util.List<java.util.logging.LogRecord> logged = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.logging.Handler handler = new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                logged.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            // the database does not take it, and a restore that runs too long
            for (RuntimeException e : new RuntimeException[] { new IllegalStateException("fails for the test"),
                    new app.dispofold.store.Store.RestoringException() }) {
                logged.clear();
                real.store = new app.dispofold.store.Store() {
                    @Override
                    public long raiseSessionEpoch(String username) {
                        throw e;
                    }
                };
                Cookie mine = login("leser", "geheim");
                Cookie other = login("leser", "geheim");
                // the cookie goes in this browser all the same
                given().cookie(mine).post("/api/logout").then().statusCode(500)
                        .body("code", equalTo("security.logoutFailed"))
                        .header("Set-Cookie", containsString("quarkus-credential=;"));
                assertThat(logged).hasSize(1).allSatisfy(r -> assertThat(r.getThrown()).isSameAs(e));
                given().cookie(other).get("/api/me").then().statusCode(200);
            }
        } finally {
            logger.removeHandler(handler);
            real.store = was;
        }
    }

    void sql(String statement) throws Exception {
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            s.executeUpdate(statement);
        }
    }

    @Test
    void aLoginTakesTheNumberOfLogoutsFromTheDatabaseNotFromWhatWasRead() throws Exception {
        sql("delete from session_epochs where username = 'planer'");
        epochs.forget();
        Cookie before = login("planer", "planpw");
        given().cookie(before).get("/api/me").then().statusCode(200);
        // another server of the same database ends the sessions; this one still holds the number it read
        sql("insert into session_epochs (username, epoch) values ('planer', 7)");
        Cookie after = login("planer", "planpw");
        epochs.forget();
        given().cookie(after).get("/api/me").then().statusCode(200);
        given().redirects().follow(false).cookie(before).get("/api/me").then().statusCode(oneOf(302, 401));
        sql("delete from session_epochs where username = 'planer'");
        epochs.forget();
    }

    @Test
    void twoFirstLogoutsOfAUserAtTheSameTimeBothEndTheSessions() throws Exception {
        sql("delete from session_epochs where username = 'leser'");
        epochs.forget();
        Cookie one = login("leser", "geheim");
        Cookie two = login("leser", "geheim");
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.List<java.util.concurrent.Future<Integer>> answers = new java.util.ArrayList<>();
            for (Cookie c : new Cookie[] { one, two }) {
                answers.add(pool.submit(() -> {
                    go.await();
                    return given().cookie(c).post("/api/logout").then().extract().statusCode();
                }));
            }
            go.countDown();
            // the one that comes second may find its session ended by the first already (refused as no session)
            java.util.List<Integer> codes = new ArrayList<>();
            for (java.util.concurrent.Future<Integer> a : answers) {
                codes.add(a.get());
            }
            assertThat(codes).contains(204).doesNotContain(500).allSatisfy(c -> assertThat(c).isIn(204, 302, 401));
        } finally {
            pool.shutdownNow();
        }
        given().redirects().follow(false).cookie(one).get("/api/me").then().statusCode(oneOf(302, 401));
        given().redirects().follow(false).cookie(two).get("/api/me").then().statusCode(oneOf(302, 401));
    }

    /** A login cookie as Quarkus writes it ("expiry:name", AES-GCM with the SHA-256 of the test session key). */
    static String sessionCookie(String name) throws Exception {
        byte[] key = MessageDigest.getInstance("SHA-256")
                .digest("test-only-session-key-0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] text = cipher.doFinal((System.currentTimeMillis() + 3_600_000 + ":" + name)
                .getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(1 + iv.length + text.length)
                .put((byte) iv.length).put(iv).put(text).array());
    }

    @Test
    void theCookieOfAnEndedSessionIsDeleted() throws Exception {
        // a cookie without the password digest (an older version's, or one from before a new hash)
        String ended = sessionCookie("planer");
        // every answer to it deletes it, so that the login page does not send its holder round in circles
        for (String path : new String[] { "/api/me", "/login.html" }) {
            // the answer may set more cookies than this one: look at every Set-Cookie
            assertThat(given().redirects().follow(false).cookie("quarkus-credential", ended).get(path).then()
                    .statusCode(oneOf(302, 401)).extract().headers().getValues("Set-Cookie")).as(path)
                    .anySatisfy(c -> assertThat(c).startsWith("quarkus-credential=;").contains("Max-Age=0"));
        }
        // without it the login page opens
        given().redirects().follow(false).get("/login.html").then().statusCode(200);
    }

    @Test
    void staticFilesAreRevalidatedAtEveryVisit() {
        // no day-long browser cache: after a package update the old interface must not outlive the new program
        given().redirects().follow(false).get("/login.html").then().statusCode(200)
                .header("Cache-Control", containsString("max-age=0"));
    }

    /** The start page as the login's Location: scheme, host and port, then only "/". */
    static final String START_PAGE = "https?://[^/]+/";

    @Test
    void aFreshLoginLandsOnTheStartPage() {
        given().redirects().follow(false)
                .formParam("j_username", "planer").formParam("j_password", "planpw")
                .post("/j_security_check")
                .then().statusCode(302).header("Location", matchesPattern(START_PAGE));
    }

    @Test
    void theApiWithoutCookieAnswersAFetchWith401AndNoPage() {
        // as the page's fetch asks: the answer is the error scheme the page reads, not the login page
        given().redirects().follow(false).header("Accept", "*/*").header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Dest", "empty").get("/api/plans/2027-01")
                .then().statusCode(401).contentType(containsString("application/json"))
                .body("code", equalTo("security.unauthenticated"));
    }

    @Test
    void wrongPasswordGoesToErrorPage() {
        given().redirects().follow(false)
                .formParam("j_username", "leser").formParam("j_password", "falsch")
                .post("/j_security_check")
                .then().statusCode(302).header("Location", containsString("/login.html?error=1"));
    }
}
