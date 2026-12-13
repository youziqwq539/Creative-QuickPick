package dev.creativequickpick.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Keeps a previous known-good revision and never replaces an unreadable file. */
final class JsonFile<T> {
    private static final Logger LOG = LoggerFactory.getLogger(JsonFile.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Path path;
    private final Path backup;
    private final Class<T> type;
    private boolean readOnly;
    private String error = "";

    JsonFile(Path path, Class<T> type) {
        this.path = path;
        this.backup = path.resolveSibling(path.getFileName() + ".bak");
        this.type = type;
    }

    T load(Supplier<T> defaults, Consumer<T> validate) {
        try {
            if (Files.exists(path)) {
                try {
                    return read(path, validate);
                } catch (JsonParseException malformed) {
                    Path corrupt = Files.createTempFile(path.getParent(), path.getFileName() + ".corrupt-", ".json");
                    Files.move(path, corrupt, REPLACE_EXISTING);
                    LOG.warn("Saved damaged {} as {}", path, corrupt, malformed);
                }
            }
            if (Files.exists(backup)) {
                T restored = read(backup, validate);
                replace(path, Files.readString(backup));
                return restored;
            }
        } catch (IOException | RuntimeException failure) {
            readOnly = true;
            report(failure);
        }
        return defaults.get();
    }

    private T read(Path source, Consumer<T> validate) throws IOException {
        T value = GSON.fromJson(Files.readString(source), type);
        if (value == null) throw new JsonParseException("Empty document");
        validate.accept(value);
        return value;
    }

    void save(T value) {
        if (readOnly) return;
        try {
            Files.createDirectories(path.getParent());
            String json = GSON.toJson(value);
            if (Files.exists(path)) replace(backup, Files.readString(path));
            replace(path, json);
            error = "";
        } catch (IOException | RuntimeException failure) {
            report(failure);
        }
    }

    private static void replace(Path destination, String text) throws IOException {
        Path temp = Files.createTempFile(destination.getParent(), destination.getFileName() + "-", ".tmp");
        try {
            Files.writeString(temp, text);
            try {
                Files.move(temp, destination, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, destination, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void report(Exception failure) {
        error = path.getFileName() + ": " + failure.getMessage();
        LOG.error("Creative QuickPick could not access {}", path, failure);
    }

    String error() {
        return error;
    }
}
