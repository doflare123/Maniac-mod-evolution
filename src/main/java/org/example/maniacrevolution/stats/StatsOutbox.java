package org.example.maniacrevolution.stats;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;

final class StatsOutbox {
    private static final Gson GSON = new Gson();

    static byte[] encode(Map<String, Object> packet) {
        return GSON.toJson(packet).getBytes(StandardCharsets.UTF_8);
    }

    static synchronized Path persist(Path outbox, String matchId, byte[] json) throws IOException {
        Files.createDirectories(outbox);
        Path file = outbox.resolve(matchId + ".json");
        if (Files.exists(file)) return file;
        if (!hasCapacity(outbox)) throw new IOException("Outbox full");
        Path temp = outbox.resolve(matchId + ".tmp");
        Files.write(temp, json);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        return file;
    }

    static void reject(Path file) throws IOException {
        Files.move(file, file.resolveSibling(file.getFileName() + ".rejected"), StandardCopyOption.REPLACE_EXISTING);
        pruneRejected(file.getParent());
    }

    static boolean hasCapacity(Path directory) throws IOException {
        if (Files.notExists(directory)) return true;
        try (var files = Files.list(directory)) {
            return files.filter(p -> p.toString().endsWith(".json")).limit(200).count() < 200;
        }
    }

    static void pruneRejected(Path directory) throws IOException {
        if (Files.notExists(directory)) return;
        record Report(Path path, BasicFileAttributes attributes) {}
        var reports = new ArrayList<Report>();
        try (var files = Files.newDirectoryStream(directory, "*.json.rejected")) {
            for (Path file : files) {
                var attr = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attr.isRegularFile()) reports.add(new Report(file, attr));
            }
        }
        reports.sort(Comparator.comparing((Report r) -> r.attributes().lastModifiedTime()).reversed()
                .thenComparing(Report::path));
        long remaining = 16L * 1024 * 1024;
        int kept = 0;
        for (Report report : reports) {
            long size = report.attributes().size();
            if (kept >= 32 || size > remaining) Files.deleteIfExists(report.path());
            else { kept++; remaining -= size; }
        }
    }

    private StatsOutbox() {}
}
