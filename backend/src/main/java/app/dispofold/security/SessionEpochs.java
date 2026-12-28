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

    /** Ends every session of the user made so far; the number is raised in one statement and read back. */
    public long end(String username) {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                int changed = raise(c, username);
                if (changed == 0) {
                    try (PreparedStatement s = c.prepareStatement("insert into session_epochs (username, epoch) values (?, 1)")) {
                        s.setString(1, username);
                        s.executeUpdate();
                    } catch (SQLException duplicate) {
                        // another logout of the user inserted the row first: raise its number
                        c.rollback();
                        if (raise(c, username) == 0) {
                            throw duplicate;
                        }
                    }
                }
                long epoch;
                try (PreparedStatement s = c.prepareStatement("select epoch from session_epochs where username = ?")) {
                    s.setString(1, username);
                    try (ResultSet rs = s.executeQuery()) {
                        rs.next();
                        epoch = rs.getLong(1);
                    }
                }
                c.commit();
                cache.merge(username, new Read(epoch, System.currentTimeMillis()),
                        (old, read) -> read.epoch() >= old.epoch() ? read : old);
                return epoch;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("the sessions of " + username + " could not be ended", e);
        }
    }

    private static int raise(Connection c, String username) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("update session_epochs set epoch = epoch + 1 where username = ?")) {
            s.setString(1, username);
            return s.executeUpdate();
        }
    }
}
