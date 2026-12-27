package app.dispofold.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.interceptor.Interceptor;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.runtime.StartupEvent;

/**
 * Server build only: refuses to start with a missing, short or placeholder session key, a missing or placeholder
 * database password, or an invalid APP_USERS value. A bcrypt hash below cost {@value #MIN_BCRYPT_COST} is a warning on
 * every start, naming the user and the cost (the start is not refused for it before 1.0). The log names a code
 * ({@code startup.<code>}), never a secret.
 */
@IfBuildProfile("prod")
@ApplicationScoped
public class StartupChecks {

    static final int MIN_SESSION_KEY_LENGTH = 32;
    /** The bcrypt cost of the hash command in the docs ({@code htpasswd -C 10}); htpasswd's own default is 5. */
    static final int MIN_BCRYPT_COST = 10;
    /** Above this cost a hash makes every wrong sign-in (also of an unknown name) work for seconds: a warning. */
    static final int MAX_COMFORT_BCRYPT_COST = 16;
    /** Parts of example values; a secret that contains one of them is a placeholder. */
    static final List<String> PLACEHOLDERS = List.of("bitte-aendern", "bitte_aendern", "bitteaendern", "change-me",
            "change_me", "changeme", "placeholder", "platzhalter", "example", "beispiel");
    /** Values that are placeholders as a whole (old defaults). */
    static final List<String> WEAK = List.of("dienstplanung", "dispofold", "postgres", "password", "passwort",
            "secret", "geheim");

    private static final Logger LOG = Logger.getLogger(StartupChecks.class);

    @ConfigProperty(name = "quarkus.http.auth.session.encryption-key")
    Optional<String> sessionKey;

    @ConfigProperty(name = "quarkus.datasource.password")
    Optional<String> dbPassword;

    @Inject
    AppUsers users;

    /** Before every other start observer (they may already use the database). */
    void onStart(@Observes @Priority(Interceptor.Priority.PLATFORM_BEFORE) StartupEvent event) {
        // Creating AppUsers here makes a plain text password in APP_USERS stop the start, not the first login.
        if (users.size() == 0) {
            LOG.warn("startup.noUsers: APP_USERS is empty, nobody can log in");
        }
        List<String> codes = problems(sessionKey.orElse(""), dbPassword.orElse(""));
        for (String warning : weakHashes(users)) {
            LOG.warn(warning);
        }
        for (String warning : slowHashes(users)) {
            LOG.warn(warning);
        }
        if (!codes.isEmpty()) {
            for (String code : codes) {
                LOG.errorf("startup.%s: %s", code, text(code));
            }
            throw new IllegalStateException("Start refused: " + String.join(", ", codes.stream()
                    .map(c -> "startup." + c).toList()));
        }
    }

    /** Codes of all problems; empty when the start may go on. */
    static List<String> problems(String sessionKey, String dbPassword) {
        List<String> codes = new ArrayList<>();
        if (sessionKey.isBlank()) {
            codes.add("sessionKeyMissing");
        } else if (placeholder(sessionKey)) {
            codes.add("sessionKeyPlaceholder");
        } else if (sessionKey.length() < MIN_SESSION_KEY_LENGTH) {
            codes.add("sessionKeyShort");
        }
        if (dbPassword.isBlank()) {
            codes.add("dbPasswordMissing");
        } else if (placeholder(dbPassword)) {
            codes.add("dbPasswordPlaceholder");
        }
        return codes;
    }

    /** One warning per user whose hash costs less than {@value #MIN_BCRYPT_COST}: who, what cost, how to renew. */
    static List<String> weakHashes(AppUsers users) {
        return users.costsBelow(MIN_BCRYPT_COST).entrySet().stream()
                .map(e -> "startup.usersWeakHash: the bcrypt hash of user '" + e.getKey() + "' in APP_USERS has cost "
                        + e.getValue() + ", below " + MIN_BCRYPT_COST + "; make a new one with: docker run --rm -it"
                        + " httpd:2.4-alpine htpasswd -nBC " + MIN_BCRYPT_COST + " " + e.getKey()
                        + " (from 1.0 such a hash stops the start)")
                .toList();
    }

    /** One warning per user whose hash costs more than {@value #MAX_COMFORT_BCRYPT_COST}: every wrong sign-in does that work. */
    static List<String> slowHashes(AppUsers users) {
        return users.costsAbove(MAX_COMFORT_BCRYPT_COST).entrySet().stream()
                .map(e -> "startup.usersSlowHash: the bcrypt hash of user '" + e.getKey() + "' in APP_USERS has cost "
                        + e.getValue() + ", above " + MAX_COMFORT_BCRYPT_COST + ": every wrong sign-in, also for an"
                        + " unknown name, does the work of that cost and holds a worker for that long; make a new"
                        + " one with: docker run --rm -it httpd:2.4-alpine htpasswd -nBC " + MAX_COMFORT_BCRYPT_COST
                        + " " + e.getKey())
                .toList();
    }

    static boolean placeholder(String secret) {
        String s = secret.trim().toLowerCase(Locale.ROOT);
        return PLACEHOLDERS.stream().anyMatch(s::contains) || WEAK.contains(s);
    }

    private static String text(String code) {
        return switch (code) {
            case "sessionKeyMissing" -> "SESSION_ENCRYPTION_KEY is not set";
            case "sessionKeyPlaceholder" -> "SESSION_ENCRYPTION_KEY is a placeholder";
            case "sessionKeyShort" -> "SESSION_ENCRYPTION_KEY has fewer than " + MIN_SESSION_KEY_LENGTH + " characters";
            case "dbPasswordMissing" -> "DB_PASSWORD is not set";
            case "dbPasswordPlaceholder" -> "DB_PASSWORD is a placeholder";
            default -> code;
        };
    }
}
