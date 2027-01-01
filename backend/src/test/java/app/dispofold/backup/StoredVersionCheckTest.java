package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.enterprise.inject.spi.ObserverMethod;
import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.api.FakeFacadeProfile;
import app.dispofold.desktop.ProtocolCapture;
import app.dispofold.desktop.update.Json;
import app.dispofold.export.LoadedCorrections;
import app.dispofold.model.Dataset;
import app.dispofold.plugin.Plugins;
import app.dispofold.solver.ConstraintCatalog;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** The program does not start on data a newer one has stored; the check only reads. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
class StoredVersionCheckTest {

    static final int NEWER = Dataset.MAX_VERSION + 1;

    /** The tables with a version of their content. */
    static final List<String> TABLES = List.of("dataset", "rules", "plan", "plugin_state", "loaded_corrections");

    @Inject
    StoredVersionCheck check;

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @Inject
    BeanManager beans;

    @Inject
    Plugins plugins;

    /** No row may stay: with a newer version in it no later start of the tests' application succeeds. */
    @BeforeEach
    @AfterEach
    void clean() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String table : TABLES) {
                s.executeUpdate("delete from " + table);
            }
        }
    }

    /** A stored dataset of the version; {@code appliedCorrections} have a version of their own, which does not count. */
    String dataset(int version) throws Exception {
        ObjectNode d = (ObjectNode) mapper.readTree(Files.readString(
                Path.of("..", "tests", "fixtures", "contract", "accept", "minimal.synthetic.json")));
        d.put("version", version).putObject("appliedCorrections").put("version", 99);
        return mapper.writeValueAsString(d);
    }

    void stored(String doc, String baseline) throws Exception {
        clean();
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(
                "insert into dataset (id, doc, revision, imported_revision, baseline) values (1, ?, 7, 6, ?)")) {
            ps.setString(1, doc);
            ps.setString(2, baseline);
            ps.executeUpdate();
        }
    }

    List<String> row() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select doc, baseline, revision, imported_revision, updated from dataset")) {
            assertThat(rs.next()).isTrue();
            return List.of(rs.getString(1), String.valueOf(rs.getString(2)), rs.getString(3), rs.getString(4),
                    rs.getString(5));
        }
    }

    @Test
    void newerMasterDataStopTheStartAndStayAsTheyAre() throws Exception {
        stored(dataset(NEWER), dataset(2));
        List<String> before = row();
        assertThatThrownBy(() -> check.onStart(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("startup.dataNewer").hasMessageContaining("master data have version " + NEWER)
                .hasMessageContaining("versions 2 to " + Dataset.MAX_VERSION).hasMessageContaining("docs/betrieb.md")
                .hasMessageNotContaining("last import has");
        assertThat(row()).isEqualTo(before);
    }

    @Test
    void aNewerLastImportStopsTheStartToo() throws Exception {
        stored(dataset(Dataset.MAX_VERSION), dataset(NEWER));
        List<String> before = row();
        assertThatThrownBy(() -> check.onStart(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("startup.dataNewer").hasMessageContaining("last import has version " + NEWER)
                .hasMessageNotContaining("master data have");
        assertThat(row()).isEqualTo(before);
    }

    @Test
    void theVersionsThisProgramKnowsAndAnEmptyDatabaseStart() throws Exception {
        assertThatCode(() -> check.onStart(null)).as("empty").doesNotThrowAnyException();
        for (int version = Dataset.VERSION; version <= Dataset.MAX_VERSION; version++) {
            stored(dataset(version), dataset(version));
            assertThatCode(() -> check.onStart(null)).as("version " + version).doesNotThrowAnyException();
            // upgraded from a version without a baseline
            stored(dataset(version), null);
            assertThatCode(() -> check.onStart(null)).as("version " + version).doesNotThrowAnyException();
        }
        assertThat(Dataset.readable(Dataset.MAX_VERSION)).isTrue();
        assertThat(Dataset.readable(NEWER)).isFalse();
    }

    void sql(String statement) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate(statement);
        }
    }

    /** The one line the launcher got, empty without one. */
    static Map<String, Object> line(ProtocolCapture launcher) {
        return launcher.text().isEmpty() ? Map.of() : Json.parseObject(launcher.text());
    }

    /** Starts with the highest known version in place, then refuses the next one and names both. */
    void refusedAbove(String insert, int known, String english, String german) throws Exception {
        clean();
        sql(insert.formatted(known));
        assertThatCode(() -> check.onStart(null)).as(english + " " + known).doesNotThrowAnyException();
        clean();
        sql(insert.formatted(known + 1));
        try (ProtocolCapture launcher = new ProtocolCapture()) {
            assertThatThrownBy(() -> check.onStart(null)).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("startup.dataNewer")
                    .hasMessageContaining(english + " version " + (known + 1)).hasMessageContaining(known == 1 ? "knows the version 1)" : "versions 1 to " + known);
            assertThat(line(launcher)).isEqualTo(Map.of("type", "newerData", "found",
                    german + " im Format " + (known + 1) + " (bekannt bis " + known + ")"));
        }
    }

    @Test
    void theLauncherOfTheDesktopProgramLearnsWhatIsNewer() throws Exception {
        stored(dataset(NEWER), dataset(NEWER));
        try (ProtocolCapture launcher = new ProtocolCapture()) {
            assertThatThrownBy(() -> check.onStart(null)).isInstanceOf(IllegalStateException.class);
            assertThat(line(launcher)).isEqualTo(Map.of("type", "newerData", "found",
                    "Stammdaten im Format 5 (bekannt bis 4), letzter Import im Format 5 (bekannt bis 4)"));
        }
    }

    /** A save stamps the version of this program's weights on the rules and drops fields it does not know. */
    @Test
    void newerRulesStopTheStart() throws Exception {
        refusedAbove("insert into rules (id, doc, weights_version) values (1, '{}', %d)",
                ConstraintCatalog.WEIGHTS_VERSION, "the weights of the stored rules have", "Regeln");
    }

    /** Every change of a plan saves it as version 1. */
    @Test
    void aNewerPlanOfAnyMonthStopsTheStart() throws Exception {
        refusedAbove("insert into plan (ym, doc) values ('2027-01', '{\"format\":\"dispofold/plan\",\"version\":1}'),"
                + " ('2027-02', '{\"format\":\"dispofold/plan\",\"version\":%d,\"assignments\":[]}')",
                1, "a stored plan has", "Dienstplan");
        // also behind a long list: a newer version may order the fields differently
        clean();
        sql("insert into plan (ym, doc) values ('2027-03', '{\"assignments\":[" + "{},".repeat(2000)
                + "{}],\"version\":2}')");
        assertThatThrownBy(() -> check.onStart(null)).hasMessageContaining("a stored plan has version 2");
    }

    /** A corrections file that waits for the next import: every page that reads it would fail. */
    @Test
    void aNewerLoadedCorrectionsFileStopsTheStart() throws Exception {
        refusedAbove("insert into loaded_corrections (id, doc, loaded) values (1,"
                + " '{\"format\":\"dispofold/corrections\",\"version\":%d,\"people\":{}}', current_timestamp)",
                LoadedCorrections.MAX_VERSION, "the loaded corrections file has", "geladene Korrekturdatei");
    }

    @Test
    void newerSettingsOfAPluginOfThisProgramStopTheStartThoseOfAnotherDoNot() throws Exception {
        refusedAbove("insert into plugin_state (id, enabled, settings_version, settings)"
                + " values ('beispiel', false, %d, '{}')", plugins.settingsVersion("beispiel").getAsInt(),
                "the settings of the plugin beispiel have", "Einstellungen der Erweiterung beispiel");
        clean();
        // never read or saved here, so nothing is lost
        sql("insert into plugin_state (id, enabled, settings_version, settings) values ('unbekannt', true, 99, '{}')");
        assertThatCode(() -> check.onStart(null)).doesNotThrowAnyException();
    }

    /** The other start observers write (interrupted plans, the schema of a broken off restore, temporary files). */
    @Test
    void theCheckRunsBeforeEveryOtherStartObserverOfTheProgram() {
        List<Class<?>> order = beans.resolveObserverMethods(new StartupEvent()).stream()
                .map(ObserverMethod::getBeanClass).filter(c -> c.getName().startsWith("app.dispofold."))
                .<Class<?>>map(c -> c).toList();
        assertThat(order).hasSizeGreaterThan(3).startsWith(StoredVersionCheck.class);
    }
}
