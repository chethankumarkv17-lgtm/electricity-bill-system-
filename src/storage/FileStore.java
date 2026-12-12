package storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Safely reads and writes text/CSV files in the data directory with path-traversal protection and atomic writes.
 */
public class FileStore {
    private final Path dataDir;

    public FileStore(String dataFolder) {
        this.dataDir = Path.of(dataFolder).toAbsolutePath().normalize();
    }

    private Path resolveSafe(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("File name cannot be blank");
        }
        Path resolved = dataDir.resolve(fileName).normalize();
        if (!resolved.startsWith(dataDir) || resolved.equals(dataDir)) {
            throw new SecurityException("Invalid file path outside data directory: " + fileName);
        }
        return resolved;
    }

    public synchronized void ensureDataDir() throws IOException {
        if (!Files.exists(dataDir)) {
            Files.createDirectories(dataDir);
        }
    }

    public synchronized boolean exists(String fileName) {
        return Files.exists(resolveSafe(fileName));
    }

    public synchronized List<String> readLines(String fileName) throws IOException {
        Path file = resolveSafe(fileName);
        if (!Files.exists(file)) {
            return new ArrayList<>();
        }
        return Files.readAllLines(file, StandardCharsets.UTF_8);
    }

    public synchronized void writeLines(String fileName, List<String> lines) throws IOException {
        ensureDataDir();
        Path target = resolveSafe(fileName);
        Path temp = resolveSafe(fileName + ".tmp");
        Files.write(temp, lines, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicEx) {
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                } catch (IOException retryEx) {
                    try {
                        Thread.sleep(25);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            Files.copy(temp, target, StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(temp);
        }
    }

    public synchronized void appendLine(String fileName, String line) throws IOException {
        ensureDataDir();
        Path file = resolveSafe(fileName);
        Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
