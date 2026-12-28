package app.dispofold.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.wildfly.security.password.Password;
import org.wildfly.security.password.PasswordFactory;
import org.wildfly.security.password.WildFlyElytronPasswordProvider;
import org.wildfly.security.password.interfaces.BCryptPassword;
import org.wildfly.security.password.util.ModularCrypt;

/**
 * Local user list from the {@code APP_USERS} variable: {@code user:bcrypt-hash:role,...}. Only bcrypt hashes
 * ({@code $2a$}, {@code $2b$}, {@code $2y$}) are accepted; a plain text password stops the start. Roles are
 * {@code planner} and {@code viewer}. An unknown user name is checked against a hash of the highest configured
 * cost, so that it takes as long as a wrong password.
 * <p>
 * A later directory login (LDAP or OIDC) replaces this class and {@link AppUserIdentityProvider}: either a
 * different {@code IdentityProvider} for the same form login, or {@code quarkus-oidc} instead of form auth. The
 * REST layer only relies on the roles {@code planner} and {@code viewer}.
 */
@ApplicationScoped
public class AppUsers {

    public static final Set<String> ROLES = Set.of("planner", "viewer");

    private static final Logger LOG = Logger.getLogger(AppUsers.class);
    private static final WildFlyElytronPasswordProvider PROVIDER = WildFlyElytronPasswordProvider.getInstance();
    private static final Pattern BCRYPT = Pattern.compile("\\$2[aby]\\$(0[4-9]|[12][0-9]|30)\\$[./A-Za-z0-9]{53}");

    record User(String password, String role) {
    }

    private final Map<String, User> users = new HashMap<>();
    /** The configured hash with the highest cost, verified for unknown users; null without users. */
    private String dummyHash;

    // Optional: an empty value counts as missing in MicroProfile Config (desktop build, no APP_USERS).
    @Inject
    public AppUsers(@ConfigProperty(name = "app.users") Optional<String> spec) {
        this(spec.orElse(""));
    }

    public AppUsers(String spec) {
        this(spec, AppUsers::matches);
    }

    /** The check of one stored hash against a guess; the tests count the calls instead of timing them. */
    @FunctionalInterface
    interface HashCheck {
        boolean matches(String stored, char[] guess);
    }

    private final HashCheck hashCheck;

    AppUsers(String spec, HashCheck hashCheck) {
        this.hashCheck = hashCheck;
        for (String entry : spec.split(",")) {
            entry = entry.trim();
            if (entry.isEmpty()) {
                continue;
            }
            int first = entry.indexOf(':');
            int last = entry.lastIndexOf(':');
            String role = last > first ? entry.substring(last + 1).trim() : "";
            if (first <= 0 || !ROLES.contains(role)) {
                throw new IllegalArgumentException("APP_USERS: entry " + (users.size() + 1) + " is not user:password:role");
            }
            String hash = entry.substring(first + 1, last);
            if (!BCRYPT.matcher(hash).matches()) {
                throw new IllegalArgumentException("APP_USERS: entry " + (users.size() + 1)
                        + " has no bcrypt hash (plain text passwords are not accepted)");
            }
            users.put(entry.substring(0, first), new User(hash, role));
            if (dummyHash == null || cost(hash) > cost(dummyHash)) {
                dummyHash = hash;
            }
        }
        if (users.isEmpty()) {
            LOG.warn("APP_USERS is empty, nobody can log in");
        }
    }

    /** Returns the role if user and password match. */
    public Optional<String> check(String username, char[] password) {
        User user = users.get(username);
        if (user == null) {
            if (dummyHash != null) {
                hashCheck.matches(dummyHash, password);
            }
            return Optional.empty();
        }
        if (!hashCheck.matches(user.password(), password)) {
            // a wrong password costs as much work as the check of an unknown name (the highest cost configured): a
            // user with a cheaper hash also checks at each cost from his own up to the one below the highest (the
            // work of a check doubles with every step, so the sum is exactly that of the highest), whatever the
            // gap; the results do not count, the cost digits of the hash are only changed
            for (int c = cost(user.password()); c < cost(dummyHash); c++) {
                hashCheck.matches(withCost(user.password(), c), password);
            }
            return Optional.empty();
        }
        return Optional.of(user.role());
    }

    public Optional<String> role(String username) {
        return Optional.ofNullable(users.get(username)).map(User::role);
    }

    /**
     * The name a login keeps in its session cookie: the user name and a digest of the user's password hash and of the
     * number of logouts so far ({@code epoch}, see {@link SessionEpochs}), so that a new hash in APP_USERS or a logout
     * ends the sessions made before. Without any logout the digest is that of the hash alone.
     */
    String sessionName(String username, long epoch) {
        return username + "," + tag(users.get(username).password() + (epoch == 0 ? "" : "#" + epoch));
    }

    /**
     * The role for a session name of {@link #sessionName}, if its user, password hash and number of logouts are
     * still those of the session.
     */
    Optional<String> sessionRole(String sessionName, java.util.function.ToLongFunction<String> epochOf) {
        int comma = sessionName.lastIndexOf(',');
        String name = comma < 0 ? null : sessionName.substring(0, comma);
        User user = name == null ? null : users.get(name);
        if (user == null) {
            return Optional.empty();
        }
        long epoch = epochOf.applyAsLong(name);
        String expected = tag(user.password() + (epoch == 0 ? "" : "#" + epoch));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                sessionName.substring(comma + 1).getBytes(StandardCharsets.US_ASCII))) {
            return Optional.empty();
        }
        return Optional.of(user.role());
    }

    /** The user name in a session name (a name without a digest, such as the desktop's, as it is). */
    static String userName(String sessionName) {
        int comma = sessionName.lastIndexOf(',');
        return comma < 0 ? sessionName : sessionName.substring(0, comma);
    }

    private static String tag(String hash) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(hash.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(java.util.Arrays.copyOf(digest, 16));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The users whose bcrypt hash has a cost below {@code min}, with that cost, by name. */
    java.util.SortedMap<String, Integer> costsBelow(int min) {
        java.util.SortedMap<String, Integer> below = new java.util.TreeMap<>();
        users.forEach((name, user) -> {
            if (cost(user.password()) < min) {
                below.put(name, cost(user.password()));
            }
        });
        return below;
    }

    /** The users whose bcrypt hash has a cost above {@code max}, with that cost, by name. */
    java.util.SortedMap<String, Integer> costsAbove(int max) {
        java.util.SortedMap<String, Integer> above = new java.util.TreeMap<>();
        users.forEach((name, user) -> {
            if (cost(user.password()) > max) {
                above.put(name, cost(user.password()));
            }
        });
        return above;
    }

    private static String withCost(String hash, int cost) {
        return hash.substring(0, 4) + String.format("%02d", cost) + hash.substring(6);
    }

    private static int cost(String hash) {
        return Integer.parseInt(hash.substring(4, 6));
    }

    /** Number of configured users. */
    public int size() {
        return users.size();
    }

    static boolean matches(String stored, char[] guess) {
        try {
            // The variants only differ in how old implementations treated non-ASCII input; verify as $2a$.
            Password hash = ModularCrypt.decode("$2a$" + stored.substring(4));
            PasswordFactory factory = PasswordFactory.getInstance(BCryptPassword.ALGORITHM_BCRYPT, PROVIDER);
            return factory.verify(factory.translate(hash), guess);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
