package app.dispofold.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;

/**
 * Run in its own JVM with a small heap by {@link LargeValueTest}: one value of {@code chars} characters that take
 * two bytes in a Java string and three in UTF-8 (the most memory per character), loaded as a restore loads it and
 * written as a backup writes it. Arguments: JDBC URL, user, password, chars.
 */
public final class ValueProbe {

    static final String SCHEMA = "dispofold_probe";

    public static void main(String[] args) throws Exception {
        int chars = Integer.parseInt(args[3]);
        try (Connection c = DriverManager.getConnection(args[0], args[1], args[2])) {
            try (Statement s = c.createStatement()) {
                s.execute("drop schema if exists " + SCHEMA + " cascade");
                s.execute("create schema " + SCHEMA);
                s.execute("create table " + SCHEMA + ".dataset (id int primary key, doc text not null)");
            }
            try {
                c.setAutoCommit(false);
                try (JsonParser p = BackupTables.FACTORY.createParser(content(chars))) {
                    BackupTables.load(c, SCHEMA, p);
                }
                c.commit();
                try (JsonGenerator g = BackupTables.FACTORY.createGenerator(OutputStream.nullOutputStream())) {
                    BackupTables.dump(c, SCHEMA, g);
                }
                c.rollback();
            } finally {
                c.setAutoCommit(true);
                try (Statement s = c.createStatement()) {
                    s.execute("drop schema " + SCHEMA + " cascade");
                }
            }
        }
        System.out.println("value of " + chars + " characters: loaded and written with a heap of "
                + (Runtime.getRuntime().maxMemory() >> 20) + " MiB");
    }

    /** The content of a backup with the one value, produced as it is read. */
    static InputStream content(int chars) {
        byte[] head = "{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\"],\"rows\":[[1,\""
                .getBytes(StandardCharsets.UTF_8);
        byte[] unit = "€".getBytes(StandardCharsets.UTF_8);
        byte[] tail = "\"]]}]}".getBytes(StandardCharsets.UTF_8);
        long middle = (long) chars * unit.length;
        long total = head.length + middle + tail.length;
        return new InputStream() {
            long pos;

            @Override
            public int read() {
                if (pos >= total) {
                    return -1;
                }
                long p = pos++;
                if (p < head.length) {
                    return head[(int) p] & 0xFF;
                }
                p -= head.length;
                return (p < middle ? unit[(int) (p % unit.length)] : tail[(int) (p - middle)]) & 0xFF;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                int n = 0;
                for (int x; n < len && (x = read()) >= 0; n++) {
                    b[off + n] = (byte) x;
                }
                return n == 0 && len > 0 ? -1 : n;
            }
        };
    }
}
