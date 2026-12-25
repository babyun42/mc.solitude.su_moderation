package su.solitude.moderation;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;

/** A download is shared across connections, but each language can become usable independently. */
enum VoiceModels {
    RU("vosk-model-small-ru-0.22", 46_236_750, "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"),
    EN("vosk-model-small-en-us-0.15", 41_205_931, "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498");

    private static final String BASE = "https://raw.githubusercontent.com/kercre123/vosk-models/main/";
    private static final List<String> REQUIRED = List.of("am/final.mdl", "conf/model.conf", "conf/mfcc.conf", "graph/disambig_tid.int",
            "graph/Gr.fst", "graph/HCLr.fst", "graph/phones/word_boundary.int", "ivector/final.ie",
            "ivector/final.dubm", "ivector/final.mat", "ivector/global_cmvn.stats", "ivector/splice.conf", "ivector/online_cmvn.conf");
    final String folder;
    private final int size;
    private final String sha256;
    private volatile int received;
    private volatile boolean busy;
    private volatile long retryAt;
    private volatile Path ready;

    VoiceModels(String folder, int size, String sha256) {
        this.folder = folder;
        this.size = size;
        this.sha256 = sha256;
    }

    Path directory() { return ready; }
    static boolean downloading() { return RU.busy || EN.busy; }
    static boolean failed() { return RU.retryAt != 0 || EN.retryAt != 0; }
    static int progress() {
        int bytes = (RU.ready == null ? RU.received : RU.size) + (EN.ready == null ? EN.received : EN.size);
        return RU.ready != null && EN.ready != null ? 100 : Math.min(99, (int) (100L * bytes / (RU.size + EN.size)));
    }

    synchronized void request(Path root) {
        if (ready != null || busy || retryAt != 0 && System.nanoTime() - retryAt < 0) return;
        received = 0;
        retryAt = 0;
        busy = true;
        Thread.ofPlatform().daemon().name("Solitude model: " + folder).start(() -> {
            try {
                ready = install(root.toAbsolutePath().normalize());
            } catch (IOException | RuntimeException e) {
                received = 0;
                retryAt = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
                SolitudeModeration.LOGGER.warn("Could not install {}. Speech detection will retry later.", folder, e);
            } finally {
                busy = false;
            }
        });
    }

    private boolean complete(Path dir) throws IOException {
        for (String file : REQUIRED) {
            Path path = dir.resolve(file);
            if (!Files.isRegularFile(path) || Files.size(path) == 0) return false;
        }
        return true;
    }

    private Path install(Path root) throws IOException {
        Path target = root.resolve(folder);
        if (Files.isRegularFile(target.resolve(".extracted")) && complete(target)) return target;
        Files.createDirectories(root);
        Path staging = Files.createTempDirectory(root, "." + folder + "-");
        try {
            Path archive = staging.resolve("model.zip");
            download(archive);
            Path dir = staging.resolve(folder);
            try (var zip = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    Path path = staging.resolve(entry.getName()).normalize();
                    if (!path.startsWith(dir)) throw new IOException("Invalid language model archive");
                    if (entry.isDirectory()) continue;
                    Files.createDirectories(path.getParent());
                    Files.copy(zip, path);
                }
            }
            if (!complete(dir)) throw new IOException("Missing model files: " + folder);
            Files.writeString(dir.resolve(".extracted"), folder);
            if (Files.exists(target)) {
                if (Files.isRegularFile(target.resolve(".extracted")) && complete(target)) return target;
                // Preserve incomplete/manual installs; never unpack over an existing directory.
                Files.move(target, root.resolve(folder + ".incomplete-" + System.currentTimeMillis()));
            }
            Files.move(dir, target, StandardCopyOption.ATOMIC_MOVE);
            return target;
        } finally {
            try (var paths = Files.walk(staging)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private void download(Path archive) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        var connection = (HttpURLConnection) URI.create(BASE + folder + ".zip").toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
            try (var in = new DigestInputStream(connection.getInputStream(), digest);
                 var out = Files.newOutputStream(archive)) {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (received + n > size) throw new IOException("Model archive too large");
                    out.write(buffer, 0, n);
                    received += n;
                }
            }
        } finally {
            connection.disconnect();
        }
        if (received != size || !HexFormat.of().formatHex(digest.digest()).equals(sha256))
            throw new IOException("Model checksum mismatch: " + folder);
    }
}
