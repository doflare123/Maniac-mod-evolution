package org.example.maniacrevolution.stats;

import com.mojang.logging.LogUtils;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Sender credentials belong to the server installation.
 */
public final class StatsConfig {

    public static final String DEFAULT_ENDPOINT = "https://5.83.140.208:25912/v1/matches";
    private static URI endpoint;
    private static String token = "";
    private static boolean enabled;

    static void load(Path file) {
        endpoint = null;
        token = "";
        enabled = false;
        if (file == null || Files.notExists(file)) return;
        Properties p = new Properties();
        try {
            try (var in = Files.newInputStream(file)) {
                p.load(in);
            }
            endpoint = URI.create(p.getProperty("endpoint", DEFAULT_ENDPOINT));
            token = p.getProperty("token", "").trim();
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
            if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null
                    || endpoint.getUserInfo() != null || endpoint.getQuery() != null || endpoint.getFragment() != null) {
                throw new IllegalArgumentException("Stats endpoint must be HTTPS without credentials/query");
            }
            if (token.isEmpty()) enabled = false;
            if (!enabled) token = "";
        } catch (Exception e) {
            enabled = false;
            token = "";
            LogUtils.getLogger().warn("[Stats] Invalid sender configuration in {} ({})", file, e.getClass().getSimpleName());
        }
    }
    public static boolean isValid() { return enabled; }
    public static URI endpoint() { return endpoint; }
    public static String token() { return token; }

    private StatsConfig() {}
}
