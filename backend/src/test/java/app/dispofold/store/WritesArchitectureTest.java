package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;

import app.dispofold.plugin.api.ChangesData;

/**
 * Every request that may change data holds the store's shared lock from its first read to its last write
 * ({@link Writes}, on a plugin's resource {@link ChangesData}), so that a restore never lands between them; only the
 * restore itself, which takes the lock exclusively, and the check of a backup, which changes nothing, go without it.
 */
class WritesArchitectureTest {

    /** Changing requests that write no data: they need not wait for a restore. */
    static final Set<String> WITHOUT = Set.of("BackupResource.restore", "BackupResource.check", "AuthResource.logout",
            "ChallengeResource.answer");

    /**
     * Reads ({@code GET}) that also write: they carry {@link Writes} on the method, which the interceptor honours. A
     * known limit: a new read that writes is found only through this list, not by the test.
     */
    static final Set<String> WRITING_READS = Set.of("PlanResource.export");

    /** The program's resources and those of every plugin, also the example plugin the tests build. */
    static List<Class<?>> resources() throws IOException, ClassNotFoundException {
        List<Class<?>> found = new ArrayList<>();
        for (String[] where : new String[][] { { "target/classes", "app/dispofold" },
                { "target/test-classes", "app/dispofold/plugins" } }) {
            Path root = Path.of(where[0]);
            try (Stream<Path> files = Files.walk(root.resolve(where[1]))) {
                for (Path f : files.filter(f -> f.toString().endsWith(".class") && !f.toString().contains("$"))
                        .toList()) {
                    String name = root.relativize(f).toString().replace('/', '.').replaceAll("\\.class$", "");
                    Class<?> type = Class.forName(name, false, WritesArchitectureTest.class.getClassLoader());
                    if (type.isAnnotationPresent(jakarta.ws.rs.Path.class)) {
                        found.add(type);
                    }
                }
            }
        }
        return found;
    }

    static boolean changes(Method m) {
        return m.isAnnotationPresent(POST.class) || m.isAnnotationPresent(PUT.class)
                || m.isAnnotationPresent(DELETE.class) || m.isAnnotationPresent(PATCH.class);
    }

    @Test
    void everyChangingRequestHoldsTheLock() throws Exception {
        List<Class<?>> resources = resources();
        assertThat(resources).hasSizeGreaterThan(10);
        assertThat(resources.stream().map(Class::getSimpleName)).contains("BeispielResource");
        List<String> missing = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        List<String> plugins = new ArrayList<>();
        for (Class<?> type : resources) {
            for (Method m : type.getDeclaredMethods()) {
                if (!changes(m)) {
                    continue;
                }
                String name = type.getSimpleName() + "." + m.getName();
                boolean plugin = type.getPackageName().startsWith("app.dispofold.plugins.");
                // a plugin's resource can only carry ChangesData (the plugin API), the program's Writes
                boolean held = plugin ? type.isAnnotationPresent(ChangesData.class)
                        : type.isAnnotationPresent(Writes.class) || m.isAnnotationPresent(Writes.class);
                if (plugin) {
                    plugins.add(name);
                }
                if (WITHOUT.contains(name) ? held : !held) {
                    (held ? wrong : missing).add(name);
                }
            }
        }
        for (String name : WRITING_READS) {
            Class<?> type = resources.stream().filter(t -> t.getSimpleName().equals(name.split("\\.")[0]))
                    .findFirst().orElseThrow();
            Method m = Stream.of(type.getDeclaredMethods()).filter(x -> x.getName().equals(name.split("\\.")[1]))
                    .findFirst().orElseThrow();
            assertThat(m.isAnnotationPresent(GET.class) && m.isAnnotationPresent(Writes.class)).as(name).isTrue();
        }
        // the methods of every plugin that may change data were checked: the example plugin's and the others'
        assertThat(plugins).anyMatch(n -> n.startsWith("BeispielResource."))
                .anyMatch(n -> !n.startsWith("BeispielResource."));
        assertThat(missing).as("requests that change data without @Writes (a plugin's: @ChangesData)").isEmpty();
        assertThat(wrong).as("the restore takes the lock exclusively and may not hold it shared").isEmpty();
    }
}
