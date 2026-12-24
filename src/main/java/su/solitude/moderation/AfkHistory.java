package su.solitude.moderation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

final class AfkHistory {
    private static final int LIMIT = 100;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("solitude-afk-history.json");
    private final List<Entry> entries = new ArrayList<>();
    private boolean dirty;
    private long retryAt;
    private int retentionDays = 7;
    private long nextCleanup;

    void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            Entry[] stored = gson.fromJson(Files.readString(file), Entry[].class);
            if (stored != null) {
                entries.clear();
                Arrays.stream(stored).filter(Objects::nonNull).filter(entry -> SolitudeModeration.validUsername(entry.name()))
                        .limit(LIMIT).forEach(entries::add);
                nextCleanup = 0;
                save();
            }
        } catch (IOException | JsonParseException e) {
            SolitudeModeration.LOGGER.warn("Could not load AFK history", e);
        }
    }

    void setRetentionDays(int days) {
        retentionDays = days;
        nextCleanup = 0;
        save();
    }

    void clear() {
        entries.clear();
        dirty = true;
        retryAt = 0;
        save();
    }

    void add(String name, long seconds, String server) {
        entries.addFirst(new Entry(name, seconds, System.currentTimeMillis(), server));
        if (entries.size() > LIMIT) entries.removeLast();
        dirty = true;
    }

    void save() {
        long now = System.nanoTime();
        if (retentionDays > 0 && (nextCleanup == 0 || now - nextCleanup >= 0)) {
            long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(retentionDays);
            if (entries.removeIf(entry -> entry.endedAt <= cutoff)) dirty = true;
            nextCleanup = now + TimeUnit.MINUTES.toNanos(1);
        }
        if (!dirty || retryAt != 0 && now - retryAt < 0) return;
        try {
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), "solitude-afk-", ".tmp");
            try {
                Files.writeString(temporary, gson.toJson(entries));
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
                dirty = false;
                retryAt = 0;
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException e) {
            retryAt = now + TimeUnit.SECONDS.toNanos(30);
            SolitudeModeration.LOGGER.warn("Could not save AFK history", e);
        }
    }

    List<Entry> entries() {
        return List.copyOf(entries);
    }

    record Entry(String name, long seconds, long endedAt, String server) {}
}
