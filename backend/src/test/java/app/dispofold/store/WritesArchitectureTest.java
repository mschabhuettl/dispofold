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

    static final Set<String> WITHOUT = Set.of("BackupResource.restore", "BackupResource.check");

    /** Reads ({@code GET}) that also write: they carry {@link Writes} on the method, which the interceptor honours. */
    static final Set<String> WRITING_READS = Set.of("PlanResource.export");

    static List<Class<?>> resources() throws IOException, ClassNotFoundException {
        Path root = Path.of("target/classes");
        List<Class<?>> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root.resolve("app/dispofold"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".class") && !f.toString().contains("$")).toList()) {
                String name = root.relativize(f).toString().replace('/', '.').replaceAll("\\.class$", "");
                Class<?> type = Class.forName(name, false, WritesArchitectureTest.class.getClassLoader());
                if (type.isAnnotationPresent(jakarta.ws.rs.Path.class)) {
                    found.add(type);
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
        List<String> missing = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        for (Class<?> type : resources) {
            for (Method m : type.getDeclaredMethods()) {
                if (!changes(m)) {
                    continue;
                }
                String name = type.getSimpleName() + "." + m.getName();
                boolean held = type.isAnnotationPresent(Writes.class) || m.isAnnotationPresent(Writes.class)
                        || type.isAnnotationPresent(ChangesData.class);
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
        assertThat(missing).as("requests that change data without @Writes").isEmpty();
        assertThat(wrong).as("the restore takes the lock exclusively and may not hold it shared").isEmpty();
    }
}
