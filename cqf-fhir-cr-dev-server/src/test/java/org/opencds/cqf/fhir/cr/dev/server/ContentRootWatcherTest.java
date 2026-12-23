package org.opencds.cqf.fhir.cr.dev.server;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;
import static java.nio.file.StandardWatchEventKinds.OVERFLOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContentRootWatcherTest {

    @TempDir
    Path root;

    /**
     * For the tests that hand events to {@code handle} themselves: a folder the watcher's own thread does not watch,
     * so it cannot report the same change too (on Linux it sees a new folder at once and loses track a second time).
     */
    @TempDir
    Path elsewhere;

    private final List<Set<Path>> changed = new CopyOnWriteArrayList<>();
    private final List<String> lost = new CopyOnWriteArrayList<>();
    private ContentRootWatcher watcher;

    private final ContentRootWatcher.Listener listener = new ContentRootWatcher.Listener() {
        @Override
        public void changed(Set<Path> files) {
            changed.add(files);
        }

        @Override
        public void lostTrack() {
            lost.add("lost");
        }
    };

    @BeforeEach
    void setUp() {
        watcher = new ContentRootWatcher(root, listener);
    }

    @AfterEach
    void tearDown() throws Exception {
        watcher.close();
    }

    @Test
    void a_folder_that_does_not_exist_cannot_be_watched() {
        var missing = root.resolve("missing");
        assertThrows(UncheckedIOException.class, () -> new ContentRootWatcher(missing, listener));
    }

    @Test
    void reports_a_file_written_under_the_root() throws Exception {
        var file = Files.writeString(root.resolve("Patient-p1.json"), "{}");
        eventually(() -> changed.stream().anyMatch(s -> s.contains(file)));
    }

    @Test
    void changed_files_are_reported_together_and_folders_are_not_files() throws Exception {
        var a = Files.writeString(elsewhere.resolve("a.json"), "{}");
        var b = Files.writeString(elsewhere.resolve("b.cql"), "library B");
        var folder = Files.createDirectory(elsewhere.resolve("library"));
        watcher.handle(
                elsewhere,
                List.of(
                        event(ENTRY_MODIFY, a.getFileName()),
                        event(ENTRY_MODIFY, b.getFileName()),
                        event(ENTRY_MODIFY, folder.getFileName())));
        assertTrue(changed.contains(Set.of(a, b)), changed::toString);
        assertTrue(lost.isEmpty());
    }

    @Test
    void a_new_folder_dropped_events_or_an_unknown_folder_lose_track() throws Exception {
        var folder = Files.createDirectory(elsewhere.resolve("plandefinition"));
        watcher.handle(elsewhere, List.of(event(ENTRY_CREATE, folder.getFileName())));
        watcher.handle(elsewhere, List.of(event(OVERFLOW, null)));
        watcher.handle(null, List.of(event(ENTRY_MODIFY, Path.of("x.json"))));
        assertEquals(3, lost.size());
    }

    @Test
    void nothing_changed_tells_nothing_and_a_failing_listener_is_only_logged() throws Exception {
        watcher.handle(root, List.of());
        assertTrue(changed.isEmpty() && lost.isEmpty());

        var failing = new ContentRootWatcher(root, new ContentRootWatcher.Listener() {
            @Override
            public void changed(Set<Path> files) {
                throw new IllegalStateException("boom");
            }

            @Override
            public void lostTrack() {
                throw new IllegalStateException("boom");
            }
        });
        try {
            failing.handle(root, List.of(event(ENTRY_MODIFY, Path.of("a.json"))));
            failing.handle(root, List.of(event(OVERFLOW, null)));
        } finally {
            failing.close();
        }
    }

    private static WatchEvent<Path> event(WatchEvent.Kind<?> kind, Path context) {
        return new WatchEvent<>() {
            @SuppressWarnings("unchecked")
            @Override
            public Kind<Path> kind() {
                return (Kind<Path>) kind;
            }

            @Override
            public int count() {
                return 1;
            }

            @Override
            public Path context() {
                return context;
            }
        };
    }

    private static void eventually(BooleanSupplier condition) {
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(condition::getAsBoolean);
    }
}
