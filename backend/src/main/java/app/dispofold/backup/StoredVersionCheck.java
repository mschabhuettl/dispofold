package app.dispofold.backup;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.interceptor.Interceptor;

import org.jboss.logging.Logger;

import app.dispofold.desktop.DesktopMain;
import app.dispofold.export.LoadedCorrections;
import app.dispofold.model.Dataset;
import app.dispofold.plugin.Plugins;
import app.dispofold.solver.ConstraintCatalog;
import io.quarkus.runtime.StartupEvent;

/**
 * Refuses to start on data a newer version has stored (docs/betrieb.md, "Zurück auf die vorige Version"): a stored
 * document with a version above the one this program knows. It would drop what it does not know at the next save and
 * stamp its own version on the rest. It only reads; a restore refuses the same content ({@link RestoreSchema}).
 * <p>
 * Every version in the database counts: the master data and the last import, the weights of the rules, the plans, the
 * settings of the plugins this program has, and the loaded corrections file. Two do not: the settings of a plugin this
 * program does not have, which it never reads or saves, and the version inside {@code appliedCorrections} of a
 * dataset, which an import takes as it comes and nothing saves anew. The months, the history and the counters of the
 * ids have no version, the version of the database (Flyway) covers them; a backup is refused when it is read
 * (backup.newer).
 */
@ApplicationScoped
public class StoredVersionCheck {

    private static final Logger LOG = Logger.getLogger(StoredVersionCheck.class);
    /** The one version of a stored plan (app.dispofold.model.Plan): every save writes it. */
    private static final int PLAN_VERSION = 1;

    @Inject
    DataSource dataSource;

    @Inject
    Plugins plugins;

    /**
     * A stored document of a higher version than this program knows.
     *
     * @param stored what it is, with its verb, for the log
     * @param german what it is, for the message of the desktop program
     * @param lowest the lowest version this program knows
     */
    record Newer(String stored, String german, int found, int lowest, int known) {

        String text() {
            return stored + " version " + found + " (this program knows the "
                    + (lowest == known ? "version " : "versions " + lowest + " to ") + known + ")";
        }

        String germanText() {
            return german + " im Format " + found + " (bekannt bis " + known + ")";
        }
    }

    /** After the check of the settings (StartupChecks), before every other start observer: those write. */
    void onStart(@Observes @Priority(Interceptor.Priority.PLATFORM_BEFORE + 1) StartupEvent event) {
        List<Newer> newer;
        try (Connection c = dataSource.getConnection()) {
            newer = newer(c, c.getSchema(), plugins);
        } catch (SQLException e) {
            throw new IllegalStateException("reading the stored versions failed", e);
        }
        if (!newer.isEmpty()) {
            String text = "startup.dataNewer: " + newer.stream().map(Newer::text).collect(Collectors.joining(", "))
                    + ". A newer version of Dispofold has saved them; nothing was changed. Start that version or a"
                    + " newer one, or restore a backup made with this version (docs/betrieb.md, section Update)";
            LOG.error(text);
            DesktopMain.newerData(newer.stream().map(Newer::germanText).collect(Collectors.joining(", ")));
            throw new IllegalStateException("Start refused: " + text);
        }
    }

    /** What the tables of the schema hold in a version this program does not know. */
    static List<Newer> newer(Connection c, String schema, Plugins plugins) throws SQLException {
        List<Newer> newer = new ArrayList<>();
        // one at a time, both may be large
        add(newer, "the stored master data have", "Stammdaten", highest(c, "select doc from " + schema + ".dataset"),
                Dataset.VERSION, Dataset.MAX_VERSION);
        add(newer, "the stored last import has", "letzter Import",
                highest(c, "select baseline from " + schema + ".dataset"), Dataset.VERSION, Dataset.MAX_VERSION);
        add(newer, "a stored plan has", "Dienstplan", highestPlan(c, schema), PLAN_VERSION, PLAN_VERSION);
        add(newer, "the loaded corrections file has", "geladene Korrekturdatei",
                highest(c, "select doc from " + schema + ".loaded_corrections"), 1, LoadedCorrections.MAX_VERSION);
        try (Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("select weights_version from " + schema + ".rules")) {
                while (rs.next()) {
                    add(newer, "the weights of the stored rules have", "Regeln", rs.getInt(1), 1,
                            ConstraintCatalog.WEIGHTS_VERSION);
                }
            }
            try (ResultSet rs = s.executeQuery("select id, settings_version from " + schema
                    + ".plugin_state order by id")) {
                while (rs.next()) {
                    OptionalInt known = plugins.settingsVersion(rs.getString(1));
                    if (known.isPresent()) {
                        add(newer, "the settings of the plugin " + rs.getString(1) + " have",
                                "Einstellungen der Erweiterung " + rs.getString(1), rs.getInt(2), 1, known.getAsInt());
                    }
                }
            }
        }
        return newer;
    }

    private static void add(List<Newer> newer, String stored, String german, int found, int lowest, int known) {
        if (found > known) {
            newer.add(new Newer(stored, german, found, lowest, known));
        }
    }

    /** The highest version in the documents of the query, 0 without one. */
    private static int highest(Connection c, String query) throws SQLException {
        int highest = 0;
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(query)) {
            while (rs.next()) {
                highest = Math.max(highest, version(rs.getString(1)));
            }
        }
        return highest;
    }

    /** The highest version of the plans, read month by month: all of them at once may be large. */
    private static int highestPlan(Connection c, String schema) throws SQLException {
        List<String> months = new ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("select ym from " + schema + ".plan")) {
            while (rs.next()) {
                months.add(rs.getString(1));
            }
        }
        int highest = 0;
        try (PreparedStatement ps = c.prepareStatement("select doc from " + schema + ".plan where ym = ?")) {
            for (String month : months) {
                ps.setString(1, month);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        highest = Math.max(highest, version(rs.getString(1)));
                    }
                }
            }
        }
        return highest;
    }

    private static int version(String doc) {
        try {
            return BackupService.datasetVersion(doc);
        } catch (IOException e) {
            // damaged, not newer: the start goes on as before, the requests report it
            return 0;
        }
    }
}
