package org.opencds.cqf.fhir.cr.dev.server;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashMap;
import java.util.Map;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a content-root server in step with the folder: when a file under it is added, changed or
 * removed (by hand, by an editor, by an agent), the repository's parsed-resource cache is cleared,
 * so the next request reads what is on disk. New subfolders are watched as they appear.
 */
public final class ContentRootWatcher implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(ContentRootWatcher.class);

    private final IgRepository repository;
    private final WatchService watcher;
    private final Map<WatchKey, Path> keys = new HashMap<>();
    private final Thread thread;

    public ContentRootWatcher(IgRepository repository, Path root) {
        this.repository = repository;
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
        while (true) {
            WatchKey key;
            try {
                key = watcher.take();
            } catch (InterruptedException | ClosedWatchServiceException e) {
                Thread.currentThread().interrupt();
                return;
            }
            var dir = keys.get(key);
            for (var event : key.pollEvents()) {
                if (dir != null && event.kind() == ENTRY_CREATE && event.context() instanceof Path name) {
                    var created = dir.resolve(name);
                    if (Files.isDirectory(created)) {
                        try {
                            registerTree(created);
                        } catch (IOException e) {
                            logger.warn("Could not watch {}", created, e);
                        }
                    }
                }
            }
            // Anything changed: drop every parsed resource. Folders are small; correctness first.
            repository.clearCache();
            if (!key.reset()) {
                keys.remove(key);
            }
        }
    }

    @Override
    public void close() throws IOException {
        watcher.close();
        thread.interrupt();
    }
}
