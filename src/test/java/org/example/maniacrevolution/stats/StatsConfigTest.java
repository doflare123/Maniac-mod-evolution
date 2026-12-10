package org.example.maniacrevolution.stats;

import java.nio.file.Files;

/** Runs against the release JAR in an empty working directory, without Forge startup. */
public final class StatsConfigTest {
    public static void main(String[] args) throws Exception {
        if (StatsConfigTest.class.getResource("/maniacrev-stats.properties") != null)
            throw new AssertionError("Private sender settings on classpath");
        var dir = Files.createTempDirectory("stats-config-test");
        var file = dir.resolve("maniacrev-stats.properties");
        try {
            StatsConfig.load(file);
            assertDisabled();
            Files.writeString(file, "endpoint=https://example.invalid/v1/matches\ntoken=test-only\n");
            StatsConfig.load(file);
            if (!StatsConfig.isValid() || !"test-only".equals(StatsConfig.token())
                    || !"example.invalid".equals(StatsConfig.endpoint().getHost()))
                throw new AssertionError("External settings not applied");
            StatsConfig.load(null);
            assertDisabled();
            Files.writeString(file, "enabled=false\ntoken=test-only\n");
            StatsConfig.load(file);
            assertDisabled();
        } finally {
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }

    private static void assertDisabled() {
        if (StatsConfig.isValid() || !StatsConfig.token().isEmpty())
            throw new AssertionError("Unexpected active sender or retained token");
    }
}
