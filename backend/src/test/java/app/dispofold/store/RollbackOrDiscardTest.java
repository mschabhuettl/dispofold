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

    /**
     * An open connection that records its calls and fails those named in {@code failing} (with an error instead of an
     * exception those named with a {@code !} after it).
     */
    static Connection connection(List<String> calls, String... failing) {
        return connection(calls, false, failing);
    }

    static Connection connection(List<String> calls, boolean closed, String... failing) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] { Connection.class }, (p, m, a) -> {
                    calls.add(m.getName());
                    if (List.of(failing).contains(m.getName())) {
                        throw new SQLException(m.getName() + " fails");
                    }
                    if (List.of(failing).contains(m.getName() + "!")) {
                        throw new FailingConnections.InjectedError(m.getName() + " fails");
                    }
                    return switch (m.getName()) {
                        case "isClosed" -> closed;
                        // the driver's own connection is this one
                        case "unwrap" -> p;
                        default -> null;
                    };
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
    void aRollbackThatFailsClosesTheDriversConnectionAndTheCauseStays() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls, "rollback"), cause);
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage).containsExactly("rollback fails");
    }

    @Test
    void aRollbackThatThrowsAnErrorClosesTooAndTheCauseStays() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls, "rollback!"), cause);
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage).containsExactly("rollback fails");
    }

    @Test
    void aConnectionClosedAlreadyIsNoUnknownOutcome() {
        // PostgreSQL's unwrap fails on a closed connection; nothing of it can be committed any more
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls, true, "rollback", "unwrap"), cause);
        assertThat(calls).containsExactly("rollback", "isClosed");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage).containsExactly("rollback fails");
    }

    @Test
    void whenClosingFailsTooTheOutcomeIsUnknown() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        assertThatThrownBy(() -> Store.rollbackOrDiscard(connection(calls, "rollback", "close"), cause))
                .isInstanceOf(Store.OutcomeUnknownException.class).hasCause(cause);
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage)
                .containsExactly("rollback fails", "close fails");
    }

    @Test
    void withoutTheUnknownOutcomeOnlyTheAnswerFalse() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        assertThat(Store.rollbackOrClose(connection(calls, "rollback", "close"), cause)).isFalse();
        assertThat(Store.rollbackOrClose(connection(calls), cause)).isTrue();
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage)
                .containsExactly("rollback fails", "close fails");
    }
}
