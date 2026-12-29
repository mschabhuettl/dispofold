package app.dispofold.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;

/**
 * Run in its own JVM with a given heap by {@link LargeValueTest}. Arguments: JDBC URL, user, password, then either
 * {@code measure <chars> <character>}: a row of the stored data set, its two values ({@code doc} and
 * {@code baseline}) of that many characters each, loaded as a restore loads it and written as a backup writes it; or
 * {@code limit}: a value of exactly {@link BackupTables#MAX_VALUE} characters goes
 * through, one more is refused when loading and when writing.
 */
public final class ValueProbe {

    static final String SCHEMA = "dispofold_probe";

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable e) {
            // ends at once: after running out of memory H2 may not finish closing its file
            e.printStackTrace();
            System.out.flush();
            Runtime.getRuntime().halt(1);
        }
    }

    static void run(String[] args) throws Exception {
        // closed only after a success: on a failure main ends the JVM at once (the next run drops the schema)
        Connection c = DriverManager.getConnection(args[0], args[1], args[2]);
        try (Statement s = c.createStatement()) {
            s.execute("drop schema if exists " + SCHEMA + " cascade");
            s.execute("create schema " + SCHEMA);
            s.execute("create table " + SCHEMA + ".dataset (id int primary key, doc text not null, baseline text)");
        }
        c.setAutoCommit(false);
        if (args[3].equals("measure")) {
            int chars = Integer.parseInt(args[4]);
            loadAndWrite(c, chars, args[5]);
            copyRows(c);
            System.out.println("row of two values of " + chars + " characters '" + args[5]
                    + "': loaded and written (and copied within the database) with a heap of " + (Runtime.getRuntime().maxMemory() >> 20) + " MiB");
        } else {
            limit(c);
            System.out.println("limit as stated: " + BackupTables.MAX_VALUE + " characters go through, "
                    + (BackupTables.MAX_VALUE + 1) + " are refused when loading and when writing");
        }
        c.rollback();
        c.setAutoCommit(true);
        try (Statement s = c.createStatement()) {
            s.execute("drop schema " + SCHEMA + " cascade");
        }
        c.close();
    }

    /** The restore's last step: the rows go from the auxiliary schema into the real tables, inside the database. */
    static void copyRows(Connection c) throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute("create table " + SCHEMA + ".dataset_copy (id int primary key, doc text not null, baseline text)");
            s.executeUpdate("insert into " + SCHEMA + ".dataset_copy (id, doc, baseline) select id, doc, baseline from "
                    + SCHEMA + ".dataset");
        }
    }

    static void loadAndWrite(Connection c, int chars, String character) throws Exception {
        loadAndWrite(c, chars, character, 2);
    }

    static void loadAndWrite(Connection c, int chars, String character, int values) throws Exception {
        try (JsonParser p = BackupTables.parser(content(chars, character, values))) {
            BackupTables.load(c, SCHEMA, p);
        }
        try (JsonGenerator g = BackupTables.FACTORY.createGenerator(OutputStream.nullOutputStream())) {
            BackupTables.dump(c, SCHEMA, g);
        }
    }

    static void limit(Connection c) throws Exception {
        loadAndWrite(c, BackupTables.MAX_VALUE, "a", 1);
        clear(c);
        try (JsonParser p = BackupTables.parser(content(BackupTables.MAX_VALUE + 1, "a", 1))) {
            BackupTables.load(c, SCHEMA, p);
            throw new AssertionError("a value of one character more was loaded");
        } catch (com.fasterxml.jackson.core.exc.StreamConstraintsException expected) {
            // the parser stops at the limit
        }
        clear(c);
        try (PreparedStatement s = c.prepareStatement("insert into " + SCHEMA + ".dataset (id, doc) values (1, ?)")) {
            s.setString(1, "a".repeat(BackupTables.MAX_VALUE + 1));
            s.executeUpdate();
        }
        try (JsonGenerator g = BackupTables.FACTORY.createGenerator(OutputStream.nullOutputStream())) {
            BackupTables.dump(c, SCHEMA, g);
            throw new AssertionError("a value of one character more was written");
        } catch (BackupFile.Refused e) {
            if (!e.refusal.code().equals("backup.valueTooLarge")
                    || !e.refusal.params().get("length").equals(BackupTables.MAX_VALUE + 1)) {
                throw e;
            }
        }
    }

    static void clear(Connection c) throws Exception {
        c.rollback();
        try (Statement s = c.createStatement()) {
            s.execute("delete from " + SCHEMA + ".dataset");
        }
    }

    /**
     * The content of a backup with one row of {@code values} values ({@code doc}, then {@code baseline}) of
     * {@code chars} characters each, produced as it is read.
     */
    static InputStream content(int chars, String character, int values) {
        // every column of the table: with one value the baseline is null
        byte[] head = "{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\",\"baseline\"],\"rows\":[[1,\""
                .getBytes(StandardCharsets.UTF_8);
        byte[] unit = character.getBytes(StandardCharsets.UTF_8);
        byte[] between = "\",\"".getBytes(StandardCharsets.UTF_8);
        byte[] tail = (values == 2 ? "\"]]}]}" : "\",null]]}]}").getBytes(StandardCharsets.UTF_8);
        long one = (long) chars * unit.length;
        long middle = one * values + (long) between.length * (values - 1);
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
                if (p >= middle) {
                    return tail[(int) (p - middle)] & 0xFF;
                }
                long in = p % (one + between.length);
                return (in < one ? unit[(int) (in % unit.length)] : between[(int) (in - one)]) & 0xFF;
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
