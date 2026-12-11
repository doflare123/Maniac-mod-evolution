package org.example.maniacrevolution.stats;

import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;
import org.example.maniacrevolution.Maniacrev;
import javax.net.ssl.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.HexFormat;
import java.io.IOException;
import static org.example.maniacrevolution.stats.StatsOutbox.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Commit reports locally at match boundaries. HTTPS and retries run on the worker. */
final class StatsTransport {
    static final int QUEUED = -3;
    private static Path outbox;
    private static final AtomicInteger PENDING = new AtomicInteger();
    private static ScheduledThreadPoolExecutor worker;
    private static HttpClient client;
    private static long nextRetry;
    private static int failures;

    static synchronized void start() {
        stop();
        if (!StatsConfig.isValid()) return;
        outbox = FMLPaths.GAMEDIR.get().resolve("maniacrev/stats-outbox");
        try {
            client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                    .sslContext(tlsContext()).followRedirects(HttpClient.Redirect.NEVER).build();
            startWorker(outbox, new ScheduledThreadPoolExecutor(1, r -> {
                Thread t = new Thread(r, "ManiacrevStats-HTTPS"); t.setDaemon(true); return t;
            }));
        } catch (Exception e) {
            Maniacrev.LOGGER.error("[Stats] Cannot initialize HTTPS ({})", e.getClass().getSimpleName());
        }
    }

    static void startWorker(Path directory, ScheduledThreadPoolExecutor executor) {
        outbox = directory;
        worker = executor;
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        worker.execute(() -> {
            try { pruneRejected(directory); }
            catch (IOException e) { Maniacrev.LOGGER.warn("[Stats] Cannot prune rejected reports", e); }
        });
        worker.scheduleWithFixedDelay(StatsTransport::retry, 5, 30, TimeUnit.SECONDS);
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdown();
        worker = null;
    }

    static synchronized boolean saveFinal(String matchId, byte[] json) {
        try {
            persist(outbox, matchId, json);
            return true;
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[Stats] Cannot move match {} into the delivery queue: {}", matchId, e.toString());
            return false;
        }
    }


    static synchronized CompletableFuture<Integer> uploadSaved(String matchId) {
        if (worker == null || worker.isShutdown()) return CompletableFuture.completedFuture(QUEUED);
        if (PENDING.incrementAndGet() > 8) {
            PENDING.decrementAndGet(); return CompletableFuture.completedFuture(QUEUED);
        }
        CompletableFuture<Integer> result = new CompletableFuture<>();
        var executor = worker;
        Path file = outbox.resolve(matchId + ".json");
        executor.execute(() -> {
            try {
                result.complete(executor.isShutdown() || Files.notExists(file) ? QUEUED : upload(file));
            } catch (Exception e) {
                Maniacrev.LOGGER.warn("[Stats] Failed to upload saved match {}", matchId, e);
                result.complete(StatsManager.RESULT_ERROR);
            } finally { PENDING.decrementAndGet(); }
        });
        return result;
    }

    private static int upload(Path file) {
        if (System.currentTimeMillis() < nextRetry) return QUEUED;
        try {
            if (Files.size(file) > 512 * 1024) {
                reject(file);
                Maniacrev.LOGGER.warn("[Stats] Report exceeds the upload limit: {}", file.getFileName());
                return StatsManager.RESULT_ERROR;
            }
            HttpRequest request = HttpRequest.newBuilder(StatsConfig.endpoint()).timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json").header("Authorization", "Bearer " + StatsConfig.token())
                    .POST(HttpRequest.BodyPublishers.ofFile(file)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            String body;
            try (var in = response.body()) {
                byte[] bytes = in.readNBytes(4097);
                if (bytes.length > 4096) throw new IllegalStateException("Response too large");
                body = new String(bytes, StandardCharsets.UTF_8);
            }
            if (response.statusCode() == 200 || response.statusCode() == 201) {
                int id = JsonParser.parseString(body).getAsJsonObject().get("gameId").getAsInt();
                if (id <= 0) throw new IllegalStateException("Invalid acknowledgement");
                Files.delete(file);
                failures = 0; nextRetry = 0;
                return id;
            }
            if (response.statusCode() == 400 || response.statusCode() == 409 || response.statusCode() == 413 || response.statusCode() == 422) {
                reject(file);
                Maniacrev.LOGGER.warn("[Stats] Packet rejected, HTTP {}", response.statusCode());
                return StatsManager.RESULT_ERROR;
            }
            throw new IllegalStateException("HTTP " + response.statusCode());
        } catch (Exception e) {
            failures = Math.min(7, failures + 1);
            nextRetry = System.currentTimeMillis() + Math.min(900_000L, 30_000L << (failures - 1));
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            Maniacrev.LOGGER.warn("[Stats] Match saved locally; retry later ({})", e.getClass().getSimpleName());
            return QUEUED;
        }
    }

    private static void retry() {
        if (System.currentTimeMillis() < nextRetry || !Files.isDirectory(outbox)) return;
        try (var files = Files.list(outbox)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().limit(5).toList()) {
                if (Files.size(file) > 512 * 1024) {
                    reject(file);
                    continue;
                }
                if (upload(file) == QUEUED) break;
            }
        } catch (Exception e) { Maniacrev.LOGGER.warn("[Stats] Outbox retry failed ({})", e.getClass().getSimpleName()); }
    }


    private static SSLContext tlsContext() throws Exception {
        String pin;
        try (var in = StatsTransport.class.getResourceAsStream("/stats-receiver.sha256")) {
            if (in == null) throw new IllegalStateException("Missing receiver certificate pin");
            pin = new String(in.readAllBytes(), StandardCharsets.US_ASCII).trim();
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        X509TrustManager defaults = (X509TrustManager) factory.getTrustManagers()[0];
        X509TrustManager trust = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return defaults.getAcceptedIssuers(); }
            public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                defaults.checkClientTrusted(chain, auth);
            }
            public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                try { defaults.checkServerTrusted(chain, auth); return; } catch (CertificateException ignored) {}
                try {
                    if (chain.length == 0) throw new CertificateException("Empty certificate chain");
                    chain[0].checkValidity();
                    String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()));
                    if (!fingerprint.equalsIgnoreCase(pin)) throw new CertificateException("Receiver certificate mismatch");
                } catch (CertificateException e) { throw e; }
                catch (Exception e) { throw new CertificateException(e); }
            }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{trust}, null);
        return context;
    }
    private StatsTransport() {}
}
