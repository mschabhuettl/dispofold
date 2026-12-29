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
        return connection(calls, closed, null, failing);
    }

    /** The same, its rollback throwing {@code rollback} if not null. */
    static Connection connection(List<String> calls, boolean closed, Throwable rollback, String... failing) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] { Connection.class }, (p, m, a) -> {
                    calls.add(m.getName());
                    if (rollback != null && m.getName().equals("rollback")) {
                        throw rollback;
                    }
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
        Store.rollbackOrDiscard(connection(calls), cause, false);
        assertThat(calls).containsExactly("rollback");
        assertThat(cause.getSuppressed()).isEmpty();
    }

    @Test
    void aRollbackThatFailsClosesTheDriversConnectionAndTheCauseStays() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls, "rollback"), cause, false);
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage).containsExactly("rollback fails");
    }

    @Test
    void aRollbackThatThrowsAnErrorClosesFirstThenTheErrorComesWithTheCause() {
        // an error while cleaning up is passed on as such (not only hung on an ordinary failure), after closing
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        assertThatThrownBy(() -> Store.rollbackOrDiscard(connection(calls, "rollback!"), cause, false))
                .isInstanceOf(FailingConnections.InjectedError.class).hasMessage("rollback fails")
                .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(cause));
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
    }

    @Test
    void aRollbackThatThrowsTheCauseItselfStillCloses() {
        // the JVM throws one OutOfMemoryError again and again: a throwable cannot hang on itself
        List<String> calls = new ArrayList<>();
        Error cause = new FailingConnections.InjectedError("the same");
        // the caller throws the cause
        Store.rollbackOrDiscard(connection(calls, false, cause), cause, false);
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        assertThat(cause.getSuppressed()).isEmpty();
    }

    @Test
    void aCommitWhoseConnectionClosedIsAnUnknownOutcome() {
        // PostgreSQL closes the connection when the answer of the commit is lost: it may have been committed
        List<String> calls = new ArrayList<>();
        Exception cause = new SQLException("commit fails");
        assertThatThrownBy(() -> Store.rollbackOrDiscard(connection(calls, true, "rollback"), cause, true))
                .isInstanceOf(Store.OutcomeUnknownException.class).hasCause(cause);
        assertThat(calls).containsExactly("rollback", "isClosed");
    }

    @Test
    void aCommitThatFailedAndRolledBackIsNoUnknownOutcome() {
        List<String> calls = new ArrayList<>();
        Exception cause = new SQLException("commit fails");
        Store.rollbackOrDiscard(connection(calls), cause, true);
        assertThat(calls).containsExactly("rollback");
    }

    @Test
    void aCloseThatThrowsAnErrorIsPassedOnInsteadOfTheUnknownOutcome() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        assertThatThrownBy(() -> Store.rollbackOrDiscard(connection(calls, "rollback", "close!"), cause, false))
                .isInstanceOf(FailingConnections.InjectedError.class).hasMessage("close fails")
                .satisfies(e -> assertThat(e.getSuppressed()).extracting(Throwable::getMessage)
                        .containsExactly("cause", "rollback fails"));
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
    }

    @Test
    void anErrorAsTheCauseIsNoUnknownOutcome() {
        // the caller throws the error; the unknown outcome is for ordinary failures only
        List<String> calls = new ArrayList<>();
        Error cause = new FailingConnections.InjectedError("cause");
        Store.rollbackOrDiscard(connection(calls, "rollback", "close"), cause, false);
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage)
                .containsExactly("rollback fails", "close fails");
    }

    @Test
    void aConnectionClosedAlreadyIsNoUnknownOutcome() {
        // PostgreSQL's unwrap fails on a closed connection; nothing of it can be committed any more
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        Store.rollbackOrDiscard(connection(calls, true, "rollback", "unwrap"), cause, false);
        assertThat(calls).containsExactly("rollback", "isClosed");
        assertThat(cause.getSuppressed()).extracting(Throwable::getMessage).containsExactly("rollback fails");
    }

    @Test
    void whenClosingFailsTooTheOutcomeIsUnknown() {
        List<String> calls = new ArrayList<>();
        Exception cause = new IllegalStateException("cause");
        assertThatThrownBy(() -> Store.rollbackOrDiscard(connection(calls, "rollback", "close"), cause, false))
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

    /** What the store logs while {@code r} runs: each message with the message of its throwable. */
    static String logged(Runnable r) {
        return logged(Store.class, r);
    }

    /** The same for what {@code by} logs. */
    static String logged(Class<?> by, Runnable r) {
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(by.getName());
        List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.logging.Handler handler = new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                lines.add(record.getMessage() + (record.getThrown() == null ? "" : " | " + record.getThrown().getMessage()));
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
            r.run();
        } finally {
            logger.removeHandler(handler);
        }
        return String.join("\n", lines);
    }

    @Test
    void withAnErrorAsTheCauseEveryFailureIsLoggedAndTheUnknownOutcomeToo() {
        // nothing hangs on the error: each failure is logged on its own
        Error cause = new FailingConnections.InjectedError("the cause", false);
        String log = logged(() -> Store.rollbackOrDiscard(connection(new ArrayList<>(), "rollback", "close"), cause,
                false));
        assertThat(log).contains("the cause").contains("rollback fails").contains("close fails")
                .contains("whether it was committed is unknown");
    }

    @Test
    void anErrorFromTheRollbackIsThrownAndTheCauseIsLoggedToo() {
        Exception cause = new IllegalStateException("the cause");
        Error rollback = new FailingConnections.InjectedError("rollback fails", false);
        String log = logged(() -> assertThatThrownBy(
                () -> Store.rollbackOrDiscard(connection(new ArrayList<>(), false, rollback), cause, false))
                .isSameAs(rollback));
        assertThat(log).contains("the cause").contains("rollback fails");
    }
}
