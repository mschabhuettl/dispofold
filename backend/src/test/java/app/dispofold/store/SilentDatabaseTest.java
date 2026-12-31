package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * The server build does not wait forever for a database that takes the connection and stays silent: the start then
 * fails, and Docker starts the backend again. The driver's own default has no limit for the login.
 */
class SilentDatabaseTest {

    static final String DRIVER_PROPERTY = "%prod.quarkus.datasource.jdbc.additional-jdbc-properties.";

    @Test
    @Timeout(value = 40, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void theLoginHasALimit() throws IOException {
        Properties driver = new Properties();
        config().forEach((key, value) -> {
            if (key.toString().startsWith(DRIVER_PROPERTY)) {
                driver.put(key.toString().substring(DRIVER_PROPERTY.length()), value);
            }
        });
        driver.put("user", "x");
        driver.put("password", "x");
        // the connection is accepted by the system, nobody answers
        try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            assertThatThrownBy(() -> DriverManager.getConnection("jdbc:postgresql://127.0.0.1:"
                    + silent.getLocalPort() + "/x", driver)).isInstanceOf(SQLException.class);
        }
    }

    /** A database that vanished (not one that hangs) is noticed by the operating system on an idle connection. */
    @Test
    void theConnectionsAreKeptAlive() throws IOException {
        assertThat(config().getProperty(DRIVER_PROPERTY + "tcpKeepAlive")).isEqualTo("true");
    }

    private static Properties config() throws IOException {
        Properties config = new Properties();
        try (InputStream in = SilentDatabaseTest.class.getResourceAsStream("/application.properties")) {
            config.load(in);
        }
        return config;
    }
}
