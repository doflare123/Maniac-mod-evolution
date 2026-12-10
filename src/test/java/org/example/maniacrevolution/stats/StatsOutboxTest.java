package org.example.maniacrevolution.stats;

import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.concurrent.*;

public final class StatsOutboxTest {
    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory("stats-outbox-test");
        var release = new CountDownLatch(1);
        var executor = new ScheduledThreadPoolExecutor(1);
        try {
            executor.submit(() -> { release.await(); return null; });
            StatsTransport.startWorker(dir, executor);
            var report = StatsTransport.send(Map.of("matchId", "submitted", "winner", 1));
            StatsTransport.saveFinal(Map.of("matchId", "final", "winner", -1));
            var stop = CompletableFuture.runAsync(StatsTransport::stop);
            stop.get(5, TimeUnit.SECONDS);
            if (!Files.readString(dir.resolve("submitted.json")).contains("\"winner\":1")
                    || !Files.readString(dir.resolve("final.json")).contains("\"winner\":-1"))
                throw new AssertionError("Shutdown lost a report");
            release.countDown();
            if (report.get(5, TimeUnit.SECONDS) != StatsTransport.QUEUED)
                throw new AssertionError("Expected persisted report");

            for (int i = 0; i < 35; i++) {
                var file = Files.createFile(dir.resolve(i + ".json.rejected"));
                Files.setLastModifiedTime(file, FileTime.fromMillis(1000L * i));
            }
            StatsOutbox.pruneRejected(dir);
            if (Files.exists(dir.resolve("2.json.rejected")) || !Files.exists(dir.resolve("3.json.rejected")))
                throw new AssertionError("Wrong retention order or count");
            var large = dir.resolve("large.json");
            try (var file = new java.io.RandomAccessFile(large.toFile(), "rw")) {
                file.setLength(16L * 1024 * 1024 + 1);
            }
            StatsOutbox.reject(large);
            if (Files.exists(dir.resolve("large.json.rejected")) || !Files.exists(dir.resolve("final.json")))
                throw new AssertionError("Wrong retention budget or pending report removed");
        } finally {
            release.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
            try (var files = Files.list(dir)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(dir);
        }
    }
}
