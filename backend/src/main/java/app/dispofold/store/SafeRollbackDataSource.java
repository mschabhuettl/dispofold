package app.dispofold.store;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

/**
 * The connections Flyway migrates with (#81). When a migration fails, Flyway rolls back, only logs a rollback that
 * fails, and then sets auto-commit back to true, which commits what is still open: a half-applied migration. A
 * connection whose rollback failed is therefore closed (what is open goes with it) the moment anything would commit it
 * or give it back, and the call fails. The same trap the store closed in its own write paths ({@link Store#rollbackOrDiscard}).
 */
public final class SafeRollbackDataSource {

    private SafeRollbackDataSource() {
    }

    public static DataSource wrap(DataSource real) {
        return proxy(DataSource.class, (p, m, a) -> {
            Object r = call(real, m, a);
            if (r instanceof Connection c && m.getName().equals("getConnection")) {
                return guarded(c);
            }
            return r;
        });
    }

    private static Connection guarded(Connection c) {
        boolean[] rollbackFailed = { false };
        return proxy(Connection.class, (p, m, a) -> {
            String name = m.getName();
            boolean commits = name.equals("commit")
                    || name.equals("setAutoCommit") && a != null && a.length == 1 && Boolean.TRUE.equals(a[0]);
            if (commits && rollbackFailed[0]) {
                try {
                    c.unwrap(Connection.class).close();
                } catch (SQLException | RuntimeException e) {
                    // closed already, or not closing: the call fails all the same
                }
                throw new SQLException("a rollback failed: the connection is closed and the open changes are not committed");
            }
            try {
                return call(c, m, a);
            } catch (SQLException | RuntimeException | Error e) {
                if (name.equals("rollback")) {
                    rollbackFailed[0] = true;
                }
                throw e;
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler);
    }

    private static Object call(Object target, Method m, Object[] a) throws Throwable {
        try {
            return m.invoke(target, a);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
