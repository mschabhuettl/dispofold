package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class RollbackOrDiscardTest {

    /** A connection that records its calls and fails those named in {@code failing}. */
    static Connection connection(List<String> calls, String... failing) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] { Connection.class }, (p, m, a) -> {
                    calls.add(m.getName());
                    if (List.of(failing).contains(m.getName())) {
                        throw new SQLException(m.getName() + " fails");
                    }
                    return null;
                });
    }

    @Test
    void aRollbackThatWorksIsAllThatHappens() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls), cause);
        assertThat(calls).containsExactly("rollback");
        assertThat(cause.getSuppressed()).isEmpty();
    }

    @Test
    void aRollbackThatFailsDropsTheConnectionAndTheCauseStays() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls, "rollback"), cause);
        assertThat(calls).containsExactly("rollback", "abort");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage).containsExactly("rollback fails");
    }

    @Test
    void whenDroppingFailsTooTheOutcomeIsUnknown() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        assertThatThrownBy(() -> Store.rollbackOrDiscard(connection(calls, "rollback", "abort"), cause))
                .isInstanceOf(Store.OutcomeUnknownException.class).hasCause(cause);
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage)
                .containsExactly("rollback fails", "abort fails");
    }
}
