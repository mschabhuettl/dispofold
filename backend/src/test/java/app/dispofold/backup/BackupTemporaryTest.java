package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The clearing of the folder of temporary backup files at start, also where it is set to a folder of others. */
class BackupTemporaryTest {

    @TempDir
    Path folder;

    @Test
    void onlyTheProgramsOwnFilesInThatFolderGo() throws Exception {
        Path own = Files.writeString(folder.resolve("pruefen-1234567.dfsicherung"), "x");
        Path ownToo = Files.writeString(folder.resolve("sichern-89.dfsicherung"), "x");
        // named almost like them, in a subfolder, a folder of that name, a link to another file
        Path similar = Files.writeString(folder.resolve("sichern-notiz.dfsicherung"), "x");
        Path other = Files.writeString(folder.resolve("Dispofold-Sicherung-2027-01-02-0800.dfsicherung"), "x");
        Path text = Files.writeString(folder.resolve("notiz.txt"), "x");
        Path sub = Files.createDirectories(folder.resolve("unterordner"));
        Path inSub = Files.writeString(sub.resolve("pruefen-1.dfsicherung"), "x");
        Path namedDir = Files.createDirectories(folder.resolve("sichern-2.dfsicherung"));
        Path target = Files.writeString(sub.resolve("ziel.txt"), "x");
        Path link = Files.createSymbolicLink(folder.resolve("pruefen-3.dfsicherung"), target);

        BackupService.cleanTemporary(folder);

        assertThat(own).doesNotExist();
        assertThat(ownToo).doesNotExist();
        assertThat(similar).exists();
        assertThat(other).exists();
        assertThat(text).exists();
        assertThat(inSub).exists();
        assertThat(namedDir).exists();
        assertThat(target).exists();
        assertThat(Files.isSymbolicLink(link)).isTrue();
    }

    @Test
    void theFileOfAnotherRunningProgramStaysAndTheFileOfAnEndedOneGoes() throws Exception {
        // the parent process of the test JVM lives on and is not this program
        long other = ProcessHandle.current().parent().orElseThrow().pid();
        long ended = 4_000_000L;
        while (ProcessHandle.of(ended).isPresent()) {
            ended++;
        }
        Path ofOther = Files.writeString(folder.resolve("sichern-p" + other + "-123.dfsicherung"), "x");
        Path ofEnded = Files.writeString(folder.resolve("sichern-p" + ended + "-123.dfsicherung"), "x");
        Path ofOwn = Files.writeString(folder.resolve("pruefen-p" + ProcessHandle.current().pid() + "-9.dfsicherung"), "x");

        BackupService.cleanTemporary(folder);

        assertThat(ofOther).exists();
        assertThat(ofEnded).doesNotExist();
        assertThat(ofOwn).doesNotExist();
    }

    @Test
    void aFolderThatIsALinkIsNotFollowed() throws Exception {
        Path elsewhere = Files.createDirectories(folder.resolve("anderswo"));
        Path file = Files.writeString(elsewhere.resolve("pruefen-1.dfsicherung"), "x");
        Path link = Files.createSymbolicLink(folder.resolve("ordner"), elsewhere);
        BackupService.cleanTemporary(link);
        assertThat(file).exists();
    }

    @Test
    void aMissingFolderIsNothingToClear() {
        BackupService.cleanTemporary(folder.resolve("gibt-es-nicht"));
    }

    /** The page shows the time of the reader's clock, the server may run in another zone: the name says which it is. */
    @Test
    void theNameOfABackupHoldsItsTimeInUtcWhateverTheZoneOfTheProgram() {
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Vienna"));
            assertThat(BackupService.fileName(java.time.Instant.parse("2027-01-01T23:21:09Z")))
                    .isEqualTo("Dispofold-Sicherung-2027-01-01-2321Z.dfsicherung");
        } finally {
            java.util.TimeZone.setDefault(zone);
        }
    }
}
