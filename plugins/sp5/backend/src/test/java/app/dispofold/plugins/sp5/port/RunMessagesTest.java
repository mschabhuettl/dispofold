package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The messages of several runs on the synthetic folders are those of run-messages.synthetic.tsv, one line each: the
 * fold of the result it belongs to (check: Zu prüfen, info: Auskunft zum Lauf), a tab, the message. The page sorts the
 * messages by their wording; frontend/test/import-plugin-pages.test.js sorts those of the file and expects the fold of
 * each line, so a changed wording cannot move a message to another fold unnoticed.
 *
 * <p>After an intended change, write the file anew (in backend/) with
 * {@code ./mvnw test -Dtest=RunMessagesTest -Dmessages.write=true}. Known messages keep their fold, a new one gets
 * "?": put check or info there by hand, the frontend test fails until then.
 */
class RunMessagesTest {

    static final Path FILE = Path.of("..", "plugins", "sp5", "backend", "src", "test", "resources",
            "run-messages.synthetic.tsv");

    static final String CORRECTIONS = """
            {"format": "dispofold/corrections", "version": 2,
             "people": {"E1": {"weeklyHours": 30, "firstName": "X"}, "E2": {"exclude": true}, "E9": {"weeklyHours": 20}},
             "demand": {"AN": [{"days": ["MON"], "date": null, "from": "07:00", "to": "19:00", "min": 1, "max": 1}],
                        "ZZ": []}}""";

    @Test
    void theMessagesOfTheRunsAreThoseOfTheFile(@TempDir Path dir) throws Exception {
        Path small = Files.createDirectory(dir.resolve("small"));
        Sp5TimeSpanTest.folder(small);
        Path year = Files.createDirectory(dir.resolve("year"));
        Sp5NewAreaTest.folder(year);
        Path areas = Files.createDirectory(dir.resolve("areas"));
        AreaSourceTest.folder(areas);
        Path groups = Files.createDirectory(dir.resolve("groups"));
        ProposalFolder.write(groups, "2027-01");

        @SuppressWarnings("unchecked")
        Map<String, Object> areasMapping = (Map<String, Object>) PyJson.load(AreaSourceTest.MAPPING);
        TreeSet<String> messages = new TreeSet<>();
        for (Sp5Export.Result r : List.of(
                Sp5Export.run(Sp5TimeSpanTest.request(small, true)),
                Sp5Export.run(Sp5TimeSpanTest.request(small, false)),
                Sp5Export.run(Sp5ExportTest.request(small,
                        Corrections.load(CORRECTIONS.getBytes(StandardCharsets.UTF_8), "k.json"))),
                run(small, "2026-12", null, 1, null, "history", Sp5ExportTest.mapping()),
                run(year, "2027-01", null, 12, 10, "history", Sp5NewAreaTest.mapping()),
                Sp5Export.run(Sp5NewAreaTest.request(year, "2027-03", 12, null, Sp5Export.DEMAND_MAX_P90, 3, true)),
                AreaSourceTest.run(areas, "groups", 3),
                AreaSourceTest.run(areas, "history", null),
                AreaSourceTest.run(areas, "reserve", null),
                run(areas, "2026-12", null, 1, null, "history", areasMapping),
                run(areas, "2026-12", "2027-01", 1, null, "history", areasMapping),
                run(groups, "2027-02", null, 1, 3, "sp5", Sp5ExportTest.mapping()))) {
            messages.addAll(r.warnings());
        }

        List<String[]> lines = Files.readString(FILE).lines().map(l -> l.split("\t", 2)).toList();
        if (Boolean.getBoolean("messages.write")) {
            Map<String, String> folds = new HashMap<>();
            lines.forEach(l -> folds.put(l[1], l[0]));
            StringBuilder text = new StringBuilder();
            messages.forEach(m -> text.append(folds.getOrDefault(m, "?")).append('\t').append(m).append('\n'));
            Files.writeString(FILE, text);
            return;
        }
        assertThat(messages).containsExactlyElementsOf(lines.stream().map(l -> l[1]).toList());
    }

    /** A run with areas and shifts from the duties of the history (from this number on; null: without). */
    private static Sp5Export.Result run(Path folder, String month, String to, int historyMonths,
            Integer fromHistory, String demand, Map<String, Object> mapping) throws Exception {
        return Sp5Export.run(new Sp5Export.Request(folder, month, to, historyMonths, fromHistory, fromHistory,
                demand, 1, 3, 3, mapping, null, true));
    }
}
