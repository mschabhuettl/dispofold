package app.dispofold.backup;

import java.io.IOException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.interceptor.Interceptor;

import org.jboss.logging.Logger;

import app.dispofold.model.Dataset;
import io.quarkus.runtime.StartupEvent;

/**
 * Refuses to start on data a newer version has stored (docs/betrieb.md, "Zurück auf die vorige Version"): master data
 * or a last import with a dataset version above {@link Dataset#MAX_VERSION}. This program would drop what it does not
 * know at the next save. It only reads.
 */
@ApplicationScoped
public class StoredVersionCheck {

    private static final Logger LOG = Logger.getLogger(StoredVersionCheck.class);

    @Inject
    DataSource dataSource;

    /** After the check of the settings (StartupChecks), before every other start observer: those write. */
    void onStart(@Observes @Priority(Interceptor.Priority.PLATFORM_BEFORE + 1) StartupEvent event) {
        List<String> newer = new ArrayList<>();
        int master = version("doc");
        if (master > Dataset.MAX_VERSION) {
            newer.add("the stored master data have version " + master);
        }
        int imported = version("baseline");
        if (imported > Dataset.MAX_VERSION) {
            newer.add("the stored last import has version " + imported);
        }
        if (!newer.isEmpty()) {
            String text = "startup.dataNewer: " + String.join(", ", newer) + ", this program knows the versions "
                    + Dataset.VERSION + " to " + Dataset.MAX_VERSION + ". A newer version of Dispofold has saved them;"
                    + " nothing was changed. Start that version or a newer one, or restore a backup made with this"
                    + " version (docs/betrieb.md, section Update)";
            LOG.error(text);
            throw new IllegalStateException("Start refused: " + text);
        }
    }

    /** The version in the dataset of the column, 0 without one; one at a time, both may be large. */
    private int version(String column) {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select " + column + " from dataset where id = 1")) {
            return rs.next() ? BackupService.datasetVersion(rs.getString(1)) : 0;
        } catch (IOException e) {
            // damaged, not newer: the start goes on as before, the requests report it
            return 0;
        } catch (SQLException e) {
            throw new IllegalStateException("reading the stored versions failed", e);
        }
    }
}
