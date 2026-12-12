package service;

import storage.FileStore;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

/**
 * Records important system events to activity.log.
 */
public class ActivityLog {
    private static final String LOG_FILE = "activity.log";
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final FileStore fileStore;

    public ActivityLog(FileStore fileStore) {
        this.fileStore = fileStore;
    }

    public void log(String userId, String action) {
        String timestamp = LocalDateTime.now().format(FORMATTER);
        String safeUser = userId == null ? "anonymous" : userId.replace(",", " ");
        String safeAction = action == null ? "" : action.replace(",", " ");
        String entry = timestamp + "," + safeUser + "," + safeAction;
        try {
            fileStore.appendLine(LOG_FILE, entry);
        } catch (IOException e) {
            System.err.println("Failed to write activity log: " + e.getMessage());
        }
    }

    public List<String> getRecentLogs(int limit) {
        try {
            List<String> lines = fileStore.readLines(LOG_FILE);
            if (lines.isEmpty()) {
                return Collections.emptyList();
            }
            int start = Math.max(0, lines.size() - limit);
            return lines.subList(start, lines.size());
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }
}
