package app.dispofold.security;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.ConcurrentHashMap;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * The number of logouts per user (table {@code session_epochs}). A session cookie holds the number it was made with
 * ({@link AppUsers#sessionName}); a logout raises it, and every cookie made before is refused. The numbers are read
 * from the database at most every few seconds per user, so that a second server on the same database follows.
 */
@ApplicationScoped
public class SessionEpochs {

    /** How long a read number is used before the database is asked again. */
    static final long TTL_MILLIS = 5_000;

    private record Read(long epoch, long at) {
    }

    @Inject
    DataSource dataSource;

    @Inject
    app.dispofold.store.Store store;

    private final ConcurrentHashMap<String, Read> cache = new ConcurrentHashMap<>();

    /** Forgets what was read (the tests: the next question goes to the database, as after a restart). */
    void forget() {
        cache.clear();
    }

    /** The number now, from the database: for a login, which must not take over one that is out of date. */
    public long current(String username) {
        cache.remove(username);
        return epoch(username);
    }

    public long epoch(String username) {
        long now = System.currentTimeMillis();
        Read known = cache.get(username);
        if (known != null && now - known.at() < TTL_MILLIS) {
            return known.epoch();
        }
        try (Connection c = dataSource.getConnection();
                PreparedStatement s = c.prepareStatement("select epoch from session_epochs where username = ?")) {
            s.setString(1, username);
            try (ResultSet rs = s.executeQuery()) {
                long epoch = rs.next() ? rs.getLong(1) : 0;
                // a logout that committed meanwhile has cached a higher number: that one stays
                cache.merge(username, new Read(epoch, now), (old, read) -> read.epoch() >= old.epoch() ? read : old);
                return epoch;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("the sessions of " + username + " could not be read", e);
        }
    }

    /** Ends every session of the user made so far; the number of logouts is raised and cached. */
    public long end(String username) {
        long epoch = store.raiseSessionEpoch(username);
        cache.merge(username, new Read(epoch, System.currentTimeMillis()),
                (old, read) -> read.epoch() >= old.epoch() ? read : old);
        return epoch;
    }
}
