package org.opencds.cqf.fhir.cr.dev.server;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;
import static java.nio.file.StandardWatchEventKinds.OVERFLOW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a content-root server in step with the folder: when a file under it is added, changed or
 * removed (by hand, by an editor, by an agent), the {@link Listener} gets the files that changed, so the
 * server can drop what it cached from them (see {@link ContentRootChanges}). New subfolders are
 * watched as they appear.
 */
public final class ContentRootWatcher implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(ContentRootWatcher.class);

    /** What the server does when files change. */
    public interface Listener {
        /** These files were added, changed or removed. */
        void changed(Set<Path> files);

        /** Changes were missed (too many at once, a new folder): which files changed is unknown. */
        void lostTrack();
    }

    private final Listener listener;
    private final WatchService watcher;
    private final Map<WatchKey, Path> keys = new HashMap<>();
    private final Thread thread;

    public ContentRootWatcher(Path root, Listener listener) {
        this.listener = listener;
        try {
            this.watcher = root.getFileSystem().newWatchService();
            registerTree(root);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.thread = new Thread(this::run, "content-root-watcher");
        this.thread.setDaemon(true);
        this.thread.start();
        logger.info("Watching {} for changes", root);
    }

    private void registerTree(Path root) throws IOException {
        try (var dirs = Files.walk(root)) {
            for (var dir : (Iterable<Path>) dirs.filter(Files::isDirectory)::iterator) {
                keys.put(dir.register(watcher, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE), dir);
            }
        }
    }

    private void run() {
        while (!Thread.currentThread().isInterrupted()) {
            WatchKey key;
            try {
                key = watcher.take();
            } catch (InterruptedException | ClosedWatchServiceException e) {
                Thread.currentThread().interrupt();
                return;
            }
            handle(keys.get(key), key.pollEvents());
            if (!key.reset()) {
                keys.remove(key);
            }
        }
    }

    /**
     * One batch of events from a watched folder ({@code dir}, null if no longer tracked): tells the listener which
     * files changed, or that it lost track (events dropped, a new folder, an unknown key).
     */
    void handle(Path dir, List<WatchEvent<?>> events) {
        var changed = new LinkedHashSet<Path>();
        var lostTrack = dir == null;
        for (var event : events) {
            lostTrack |= take(dir, event, changed);
        }
        try {
            if (lostTrack) {
                listener.lostTrack();
            } else if (!changed.isEmpty()) {
                listener.changed(changed);
            }
        } catch (RuntimeException e) {
            logger.warn("Could not take in changes to {}", changed, e);
        }
    }

    /** Adds the file an event is about to {@code changed}; true when it means track was lost. */
    private boolean take(Path dir, WatchEvent<?> event, Set<Path> changed) {
        if (event.kind() == OVERFLOW || !(event.context() instanceof Path name)) {
            return true; // events were dropped: which files changed is unknown
        }
        if (dir == null) {
            return false;
        }
        var path = dir.resolve(name);
        if (!Files.isDirectory(path)) {
            changed.add(path);
            return false;
        }
        if (event.kind() != ENTRY_CREATE) {
            return false;
        }
        try {
            registerTree(path);
        } catch (IOException e) {
            logger.warn("Could not watch {}", path, e);
        }
        return true; // files may have landed in it before it was watched
    }

    @Override
    public void close() throws IOException {
        watcher.close();
        thread.interrupt();
    }
}
