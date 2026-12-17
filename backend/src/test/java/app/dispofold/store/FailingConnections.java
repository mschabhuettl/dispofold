package app.dispofold.store;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;

/** Tests only: connections that fail where a test wants them to, and a look at the database past the pool. */
public final class FailingConnections {

    private FailingConnections() {
    }

    /** What the connections of {@link #failing} do wrong. */
    public enum Fault {
        /** The rollback takes back, then fails. */
        ROLLBACK_AFTER,
        /** The rollback fails before it takes anything back. */
        ROLLBACK_BEFORE,
        /** Closing the driver's own connection fails, and nothing is closed. */
        DISCARD,
        /** Every INSERT of a statement fails, as when the connection breaks while copying. */
        INSERT,
        /** Writing a plan fails. */
        PLAN_WRITE,
        /** Writing a plan throws an {@link InjectedError}. */
        PLAN_ERROR,
        /** The rollback throws an {@link InjectedError} before it takes anything back. */
        ROLLBACK_ERROR,
        /** The commit fails before it commits anything. */
        COMMIT,
        /** Every batch fails, as when the connection breaks while loading a backup. */
        BATCH,
        /** Writing the state of a plugin fails. */
        PLUGIN_STATE_WRITE,
        /** A drop of a schema fails, all but the first one. */
        DROP_AFTER_FIRST
    }

    /** An error (not an exception) of the tests, as an OutOfMemoryError would come. */
    public static final class InjectedError extends Error {
        public InjectedError(String message) {
            super(message);
        }
    }

    /**
     * {@code real}, but its connections do the {@code faults}; the database sessions of those whose rollback fails
     * before taking back go into {@code broken}.
     */
    public static DataSource failing(DataSource real, List<Long> broken, Fault... faults) {
        Set<Fault> f = Set.of(faults);
        AtomicInteger dropped = new AtomicInteger();
        return proxy(DataSource.class, (p, m, a) -> {
            Object r = call(real, m, a);
            if (!m.getName().equals("getConnection")) {
                return r;
            }
            Connection c = (Connection) r;
            return proxy(Connection.class, (cp, cm, ca) -> {
                boolean plain = ca == null || ca.length == 0;
                String first = ca != null && ca.length > 0 ? String.valueOf(ca[0]) : "";
                if (cm.getName().equals("createStatement")) {
                    Statement s = (Statement) call(c, cm, ca);
                    return proxy(Statement.class, (sp, sm, sa) -> {
                        String sql = sa != null && sa.length > 0 ? String.valueOf(sa[0]) : "";
                        if (f.contains(Fault.DROP_AFTER_FIRST) && sql.startsWith("drop schema")
                                && dropped.incrementAndGet() > 1) {
                            throw new SQLException("drop fails for the test");
                        }
                        if (f.contains(Fault.INSERT) && sql.startsWith("insert into")) {
                            throw new SQLException("the connection fails for the test");
                        }
                        return call(s, sm, sa);
                    });
                }
                boolean plan = first.startsWith("update plan ") || first.startsWith("insert into plan ");
                boolean pluginState = first.startsWith("update plugin_state ")
                        || first.startsWith("insert into plugin_state ");
                boolean writeFails = plan && (f.contains(Fault.PLAN_WRITE) || f.contains(Fault.PLAN_ERROR))
                        || pluginState && f.contains(Fault.PLUGIN_STATE_WRITE);
                if (cm.getName().equals("prepareStatement") && (writeFails || f.contains(Fault.BATCH))) {
                    PreparedStatement ps = (PreparedStatement) call(c, cm, ca);
                    return proxy(PreparedStatement.class, (sp, sm, sa) -> {
                        if (f.contains(Fault.BATCH) && sm.getName().equals("executeBatch")) {
                            throw new SQLException("the batch fails for the test");
                        }
                        if (writeFails && sm.getName().startsWith("execute")) {
                            if (f.contains(Fault.PLAN_ERROR)) {
                                throw new InjectedError("writing the plan fails for the test");
                            }
                            throw new SQLException("writing fails for the test");
                        }
                        return call(ps, sm, sa);
                    });
                }
                if (cm.getName().equals("commit") && f.contains(Fault.COMMIT)) {
                    throw new SQLException("commit fails for the test");
                }
                if (cm.getName().equals("rollback") && plain && f.contains(Fault.ROLLBACK_ERROR)) {
                    broken.add(session(c));
                    throw new InjectedError("rollback fails for the test");
                }
                if (cm.getName().equals("rollback") && plain && f.contains(Fault.ROLLBACK_BEFORE)) {
                    broken.add(session(c));
                    throw new SQLException("rollback fails for the test");
                }
                if (cm.getName().equals("unwrap") && f.contains(Fault.DISCARD)) {
                    Connection own = (Connection) call(c, cm, ca);
                    return proxy(Connection.class, (op, om, oa) -> {
                        if (om.getName().equals("close")) {
                            throw new SQLException("close fails for the test");
                        }
                        return call(own, om, oa);
                    });
                }
                Object cr = call(c, cm, ca);
                if (cm.getName().equals("rollback") && plain && f.contains(Fault.ROLLBACK_AFTER)) {
                    throw new SQLException("rollback fails for the test");
                }
                return cr;
            });
        });
    }

    public static boolean h2(Connection c) throws SQLException {
        return "H2".equals(c.getMetaData().getDatabaseProductName());
    }

    /** The database session of {@code c}. */
    public static long session(Connection c) throws SQLException {
        try (Statement s = c.createStatement();
                ResultSet rs = s.executeQuery(h2(c) ? "select session_id()" : "select pg_backend_pid()")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** Whether the database still has the session {@code id}. */
    public static boolean alive(long id) throws SQLException {
        try (Connection c = fresh()) {
            return count(c, h2(c) ? "select count(*) from information_schema.sessions where session_id = " + id
                    : "select count(*) from pg_stat_activity where pid = " + id) > 0;
        }
    }

    /** The sessions of the database, the one asking not counted. */
    public static long sessions() throws SQLException {
        try (Connection c = fresh()) {
            return count(c, h2(c) ? "select count(*) from information_schema.sessions" : "select count(*) from"
                    + " pg_stat_activity where datname = current_database()") - 1;
        }
    }

    /** A connection of its own to the database, not from the pool of the program. */
    public static Connection fresh() throws SQLException {
        Config config = ConfigProvider.getConfig();
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class),
                config.getOptionalValue("quarkus.datasource.username", String.class).orElse(null),
                config.getOptionalValue("quarkus.datasource.password", String.class).orElse(null));
    }

    /** {@code sql} (a count) over {@link #fresh}. */
    public static long freshCount(String sql) throws SQLException {
        try (Connection c = fresh()) {
            return count(c, sql);
        }
    }

    private static long count(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(FailingConnections.class.getClassLoader(), new Class<?>[] { type },
                handler));
    }

    static Object call(Object target, Method m, Object[] a) throws Throwable {
        try {
            return m.invoke(target, a);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
