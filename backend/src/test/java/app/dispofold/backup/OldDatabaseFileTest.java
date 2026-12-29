package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A database file written by an older H2 (2.4.240, as the desktop program of 0.71.0 and before wrote it: encrypted,
 * the schema of the migrations up to V12, synthetic content, with rows in every table that is compared) is opened by
 * the H2 the build uses now. The rows are the same, the migration run that the program makes at every start goes
 * through (it has nothing to do while V12 is the newest migration, and then migrates the file forward), a write
 * survives closing and opening again. It is the test behind the promise that
 * a data folder of an older version opens with a newer one; raising H2 must keep it green.
 *
 * <p>
 * The fixture was made once with H2 2.4.240 and must not be made again with a newer H2, or the test would prove
 * nothing. The digest is over all rows of the tables named below, read in a fixed order.
 */
class OldDatabaseFileTest {

    static final String PASSWORD = "filepw userpw";
    static final String[][] TABLES = { { "dataset", "id" }, { "period", "ym" }, { "plan", "ym" },
            { "history", "person_id, ym" }, { "rules", "id" } };

    static String url(Path dir) {
        return "jdbc:h2:file:" + dir.resolve("old") + ";CIPHER=AES";
    }

    static String digest(Connection c) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder counts = new StringBuilder();
        for (String[] t : TABLES) {
            long n = 0;
            try (Statement s = c.createStatement();
                    ResultSet rs = s.executeQuery("select * from " + t[0] + " order by " + t[1])) {
                int cols = rs.getMetaData().getColumnCount();
                while (rs.next()) {
                    n++;
                    for (int i = 1; i <= cols; i++) {
                        String v = rs.getString(i);
                        md.update((v == null ? "\u0000null" : v).getBytes(StandardCharsets.UTF_8));
                        md.update((byte) 0x1f);
                    }
                }
            }
            counts.append(t[0]).append('=').append(n).append(' ');
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) {
            hex.append(String.format("%02x", b));
        }
        return counts + hex.toString();
    }

    static byte[] resource(String name) throws Exception {
        try (InputStream in = OldDatabaseFileTest.class.getResourceAsStream("/h2/" + name)) {
            assertThat(in).as(name).isNotNull();
            return in.readAllBytes();
        }
    }

    @Test
    void aFileOfH2_2_4_240IsOpenedMigratedWrittenAndOpenedAgain(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("old.mv.db"), resource("h2-2.4.240-schema12.mv.db"));
        String expected = new String(resource("h2-2.4.240-schema12.digest.txt"), StandardCharsets.UTF_8).trim();

        try (Connection c = DriverManager.getConnection(url(dir), "sa", PASSWORD)) {
            assertThat(digest(c)).as("rows as the old H2 wrote them").isEqualTo(expected);
        }

        Flyway.configure().dataSource(url(dir), "sa", PASSWORD).locations("classpath:db/migration").load().migrate();

        String written;
        try (Connection c = DriverManager.getConnection(url(dir), "sa", PASSWORD)) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement("update dataset set doc = ?, revision = revision + 1")) {
                p.setString(1, "{\"after\":\"update\"}".repeat(5000));
                assertThat(p.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement p = c.prepareStatement("insert into history(person_id, ym, doc) values (?, ?, ?)")) {
                p.setString(1, "P-new");
                p.setString(2, "2030-01");
                p.setString(3, "{\"new\":true}");
                p.executeUpdate();
            }
            try (Statement s = c.createStatement()) {
                s.execute("delete from history where ym = '2025-02'");
            }
            c.commit();
            written = digest(c);
            assertThat(written).isNotEqualTo(expected);
        }

        try (Connection c = DriverManager.getConnection(url(dir), "sa", PASSWORD)) {
            assertThat(digest(c)).as("after closing and opening again").isEqualTo(written);
        }
    }
}
