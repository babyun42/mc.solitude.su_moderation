package su.solitude.moderation;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import su.solitude.moderation.Violation.Action;
import su.solitude.moderation.Violation.Penalty;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Local feedback on matching examples, independent of the per-player warning ladder. */
final class ModerationMemory {
    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private static final Pattern NOISE = Pattern.compile("§[0-9a-fk-orx]|[^\\p{L}\\p{N}]+");
    private static final Gson GSON = new Gson();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("solitude-feedback.json");
    private Data data = new Data();

    private static final class Data {
        LinkedHashMap<String, Example> examples = new LinkedHashMap<>();
        LinkedHashMap<String, Long> missed = new LinkedHashMap<>();
        LinkedHashMap<String, Progress> warnings = new LinkedHashMap<>();
    }

    // previous/at also read the two fixed warnings saved by beta.12.
    private record Progress(long previous, long at, List<Long> times, String plan) {}
    private record Example(int score, long at, Penalty warning, Penalty finalPenalty,
                           LinkedHashMap<String, Penalty> edits, boolean repeated, Action observed) {}

    void load() {
        try {
            // Seed once, so the normal retention periods and a manual reset survive restarts.
            if (Files.notExists(file)) {
                var seed = GSON.fromJson(ModerationConfig.bundled("feedback"), Data.class);
                long now = System.currentTimeMillis();
                seed.examples.forEach((key, e) -> data.examples.put(key,
                        new Example(e.score, now, null, null, e.edits, e.repeated, e.observed)));
                save();
                return;
            }
            var stored = GSON.fromJson(Files.readString(file), Data.class);
            if (stored != null && stored.examples != null && stored.warnings != null) {
                if (stored.missed == null) stored.missed = new LinkedHashMap<>();
                data = stored;
            }
            prune();
        } catch (IOException | JsonParseException e) {
            SolitudeModeration.LOGGER.warn("Could not load moderation feedback", e);
        }
    }

    void resetLearning() {
        data.examples.clear();
        data.missed.clear();
        save();
    }

    // Do not store chat, transcripts or recordings. Generic audio characteristics are speaker-specific.
    static String example(String ruleId, UUID speaker, String evidence) {
        String text = Normalizer.normalize(evidence, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё', 'е');
        String source = speaker == null ? "chat" : Violation.RELATIVES.name().equals(ruleId) ? "speech" : speaker.toString();
        String key = ruleId + ":" + source + ":" + NOISE.matcher(text).replaceAll("");
        return digest(key);
    }

    private static String digest(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean learnedInsult(String text) {
        if (data.examples.isEmpty()) return false;
        Example match = data.examples.get(example(Violation.RELATIVES.name(), null, text));
        return match != null && match.score > 0 && System.currentTimeMillis() - match.at < 30 * DAY;
    }

    private static String planId(PenaltyPlan plan) {
        // Keep 0.3.16 progress when the moderator only changes an AFK timer.
        return digest(plan.steps().stream().map(p -> "Penalty[action=" + p.action() + ", duration=" + p.duration()
                + ", reason=" + p.reason() + "]").toList().toString());
    }

    private List<Long> recent(String id, PenaltyPlan plan) {
        Progress p = data.warnings.get(id);
        if (p == null) return List.of();
        if (p.plan != null && !p.plan.equals(planId(plan))) return List.of();
        List<Long> times = p.times == null ? List.of(p.previous, p.at) : p.times;
        long cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(plan.hours());
        return times.stream().filter(at -> at != null && at > cutoff).limit(PenaltyPlan.LIMIT).toList();
    }

    int step(UUID target, PenaltyRule rule) {
        return Math.min(rule.plan().steps().size() - 1, recent(target + ":" + rule.id(), rule.plan()).size());
    }

    Penalty suggest(String key, Penalty configured) {
        Example ex = key == null ? null : data.examples.get(key);
        if (ex != null && System.currentTimeMillis() - ex.at >= 30 * DAY) ex = null;
        if (ex != null && ex.score < 0 && System.currentTimeMillis() - ex.at < DAY) return null;
        if (ex != null && ex.score > 0) {
            Penalty edited = ex.edits != null ? ex.edits.get(configured.command(""))
                    : configured.action() == Action.WARN ? ex.warning : ex.finalPenalty;
            if (edited == null && ex.edits != null && configured.reason().contains(" — ")) {
                // Earlier default commands did not include the rule number.
                String oldReason = configured.reason().replaceFirst("^3\\.\\d+ — ", "");
                if (configured.equals(Violation.MUSIC.preset)) oldReason = "Воспроизведение музыки в голосовом чате";
                edited = ex.edits.get(new Penalty(configured.action(), configured.duration(), oldReason).command(""));
            }
            if (edited != null && edited.valid() && edited.action() == configured.action()) return edited;
        }
        return configured;
    }

    void decide(UUID target, PenaltyRule rule, int index, String key, Penalty sent, boolean edited) {
        long now = System.currentTimeMillis();
        PenaltyPlan plan = rule.plan();
        Penalty configured = plan.steps().get(index);
        if (sent != null) {
            String id = target + ":" + rule.id();
            var times = new ArrayList<>(recent(id, plan));
            if (sent.action() == configured.action()) {
                times.add(now);
                // A server warning can advance the selected step without a local timestamp.
                if (!plan.repeatLast() && index == plan.steps().size() - 1) times.clear();
                else if (times.size() >= plan.steps().size()) {
                    if (plan.repeatLast()) times.removeFirst();
                    else times.clear();
                }
            } else if (sent.action() != Action.WARN) {
                // A manual sanction instead of the suggested step ends this run.
                times.clear();
            }
            data.warnings.remove(id);
            if (!times.isEmpty()) data.warnings.put(id, new Progress(0, now, times, planId(plan)));
        }
        if (key != null) {
            data.missed.remove(key);
            Example old = data.examples.remove(key);
            int score = old == null ? 0 : old.score;
            var edits = old == null || old.edits == null ? new LinkedHashMap<String, Penalty>() : old.edits;
            if (sent == null) {
                score = Math.max(-2, score - 2);
                edits.clear();
            } else {
                score = Math.min(3, Math.max(0, score) + 1);
                if (edited && sent.action() == configured.action()) {
                    edits.put(configured.command(""), sent);
                    if (edits.size() > PenaltyPlan.LIMIT) edits.pollFirstEntry();
                }
            }
            data.examples.put(key, new Example(score, now, null, null, edits,
                    sent != null && old != null && old.repeated, sent != null && old != null ? old.observed : null));
        }
        save();
    }

    // Missing a prompt is weaker evidence than clicking Reject. Count at most once per connection.
    void reviewMissed(java.util.Set<String> keys) {
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (String key : keys) {
            Example old = data.examples.get(key);
            if (old != null && now - old.at < 30 * DAY && (old.repeated || old.observed != null || old.score > 0)) continue;
            Long previous = data.missed.remove(key);
            if (previous == null || now - previous >= 30 * DAY) data.missed.put(key, now);
            else {
                data.examples.remove(key);
                data.examples.put(key, new Example(-1, now, null, null, null, false, null));
            }
            changed = true;
        }
        if (changed) save();
    }

    // Follow-ups add evidence, not extra votes or steps in the moderator's penalty plan.
    void observe(String key, boolean repeated, Action action) {
        if (key == null || !repeated && action == null) return;
        Example old = data.examples.get(key);
        if (old == null) old = new Example(0, 0, null, null, null, false, null);
        if (old.score < 0) return;
        if (action == null) action = old.observed;
        repeated |= old.repeated;
        if (action == old.observed && repeated == old.repeated) return;
        int score = action == null ? old.score : Math.max(1, old.score);
        data.examples.remove(key);
        data.examples.put(key, new Example(score, System.currentTimeMillis(), old.warning, old.finalPenalty, old.edits, repeated, action));
        save();
    }

    String context(String key) {
        Example ex = key == null ? null : data.examples.get(key);
        if (ex == null || ex.score < 0 || System.currentTimeMillis() - ex.at >= 30 * DAY) return "";
        if (ex.observed != null) return "Похожий случай: " + ex.observed.label + (ex.repeated ? " · были повторы" : "");
        return ex.repeated ? "В похожем случае были повторные срабатывания" : "";
    }

    private void prune() {
        long now = System.currentTimeMillis();
        data.warnings.values().removeIf(w -> w == null || now - w.at >= 30 * DAY);
        data.examples.values().removeIf(e -> e == null || now - e.at >= 30 * DAY);
        data.missed.values().removeIf(at -> at == null || now - at >= 30 * DAY);
        while (data.missed.size() > 2000) data.missed.pollFirstEntry();
        while (data.warnings.size() > 2000) data.warnings.pollFirstEntry();
        while (data.examples.size() > 2000) data.examples.pollFirstEntry();
    }

    private void save() {
        prune();
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(data));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            SolitudeModeration.LOGGER.warn("Could not save moderation feedback", e);
        }
    }
}
