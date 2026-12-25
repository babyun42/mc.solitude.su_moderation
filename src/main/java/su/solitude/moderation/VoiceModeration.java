package su.solitude.moderation;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.util.ARGB;
import su.solitude.moderation.ModerationConfig.VolumeMode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class VoiceModeration {
    private static final long ALERT_TTL = TimeUnit.SECONDS.toNanos(45);
    private static final long SIGNAL_REARM = TimeUnit.SECONDS.toNanos(2);
    private static final long SIGNAL_GAP = TimeUnit.MILLISECONDS.toNanos(400);
    private static final long PAUSE = TimeUnit.MILLISECONDS.toNanos(650);
    private static final long LOUD_GAP = TimeUnit.MILLISECONDS.toNanos(250);
    private static final long QUIET_TOLERANCE = TimeUnit.MILLISECONDS.toNanos(50);
    private static final int MAX_SPEAKERS = 8;

    private final SpeechWorker russian = new SpeechWorker(VoiceModels.RU, true);
    private final SpeechWorker english = new SpeechWorker(VoiceModels.EN, false);
    private final java.nio.file.Path models = FabricLoader.getInstance().getGameDir().resolve(".solitude-moderation");
    private final boolean voiceModPresent = FabricLoader.getInstance().isModLoaded("voicechat")
            || FabricLoader.getInstance().isModLoaded("plasmovoice");
    private volatile Session active;
    private volatile Map<UUID, String> knownNames = Map.of();
    private volatile boolean playbackMuted;
    private ClientPacketListener connection;
    private List<NicknameHit> nicknameHits = List.of();
    private final HudRows<HudEntry> hudRows = new HudRows<>(HudEntry::player);
    private long nextNamesRefresh;
    private long lastSignal;

    void prepareModels(ModerationConfig config) {
        if (!voiceModPresent || !config.enabled || !config.voiceEnabled) return;
        VoiceModels.RU.request(models);
        VoiceModels.EN.request(models);
    }

    void tick(Minecraft client, ModerationConfig config, ChatRules rules, ModerationProposals proposals) {
        boolean onServer = voiceModPresent && client.level != null && SolitudeServer.isCurrent(client);
        playbackMuted = onServer && config.voicePlaybackMuted;
        ClientPacketListener current = onServer && (config.voiceEnabled || config.voiceVolumeMode != VolumeMode.OFF) ? client.getConnection() : null;
        double rms = config.voiceLoudPercent * 32768.0 / 100;
        double loudPower = rms * rms;
        long loudNanos = TimeUnit.MILLISECONDS.toNanos(config.voiceLoudMillis);
        long volumeHoldNanos = TimeUnit.MILLISECONDS.toNanos(config.voiceVolumeHoldMillis);
        Session session = active;
        if (connection != current || session != null
                && (session.rules != rules || session.recognitionEnabled != config.voiceEnabled
                || session.minimum != config.voiceLoudPercent || session.loudNanos != loudNanos
                || session.musicEnabled != config.voiceMusicEnabled
                || session.volumeHoldNanos != volumeHoldNanos)) {
            connection = current;
            nicknameHits = List.of();
            hudRows.clear();
            knownNames = Map.of();
            nextNamesRefresh = 0;
            lastSignal = 0;
            active = current == null ? null : new Session(rules, config.voiceEnabled, config.voiceLoudPercent, loudPower, loudNanos,
                    config.voiceMusicEnabled, volumeHoldNanos,
                    new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new AtomicReference<>(), new ArrayBlockingQueue<>(64));
            if (active != null && config.voiceEnabled) startWorker();
        }
        long now = System.nanoTime();
        SimpleVoiceReception.setRequested(current != null);
        if (active != null && active.recognitionEnabled) {
            for (Incident incident; (incident = active.incidents.poll()) != null;) {
                if (proposals.offer(client, config, incident.player, incident.name, incident.kind, incident.evidence) == null)
                    proposals.detect(client, config, incident.player, incident.name);
            }
        }
        Signal signal = active == null ? null : active.signal.getAndSet(null);
        if (signal != null && !config.isStaff(signal.name) && config.voiceSoundEnabled && config.voiceSoundPercent > 0
                && (lastSignal == 0 || now - lastSignal >= SIGNAL_GAP)) {
            lastSignal = now;
            HighlightSound.voice(client, config, signal.detector);
        }
        if (active != null && now - nextNamesRefresh >= 0) {
            Map<UUID, String> names = new HashMap<>();
            current.getOnlinePlayers().forEach(info -> names.put(info.getProfile().id(), info.getProfile().name()));
            client.level.players().forEach(player -> names.put(player.getUUID(), player.getGameProfile().name()));
            knownNames = Map.copyOf(names);
            nextNamesRefresh = now + TimeUnit.MILLISECONDS.toNanos(500);
            active.alerts.values().removeIf(alert -> !alert.recent(now));
            active.levels.values().removeIf(level -> now - level.lastFrame > ALERT_TTL);
        }
    }

    synchronized boolean accept(UUID player, String name, int sampleRate, int channels, short[] samples) {
        boolean muted = playbackMuted;
        Session session = active;
        if (session == null || player == null || samples == null || channels < 1 || channels > 2
                || sampleRate < 8000 || sampleRate > 96000 || samples.length < channels
                || samples.length % channels != 0 || samples.length > sampleRate * channels / 4) {
            return muted;
        }
        String profileName = knownNames.getOrDefault(player, name);
        if (!SolitudeModeration.validUsername(profileName) || SolitudeModeration.isStaff(profileName)) return muted;
        long now = System.nanoTime();
        session.levels.compute(player, (id, previous) -> measureLevel(session, id, profileName, now, previous, samples, sampleRate, channels));
        if (session.recognitionEnabled && (russian.audio.remainingCapacity() != 0 || english.audio.remainingCapacity() != 0)) {
            // Share immutable PCM, but never let a slow language model stall the other one.
            var frame = new Frame(session, player, profileName, sampleRate, channels, samples.clone(), now);
            russian.audio.offer(frame);
            english.audio.offer(frame);
        }
        return muted;
    }

    private static Level measureLevel(Session session, UUID player, String name, long now, Level previous,
                                      short[] samples, int sampleRate, int channels) {
        boolean continuous = previous != null && now - previous.lastFrame <= LOUD_GAP;
        long loud = continuous ? previous.loudNanos : 0;
        long quiet = continuous ? previous.quietNanos : 0;
        double power = continuous ? previous.power : 0;
        int level = continuous ? previous.level : 0;
        int rawVolume = VoiceIndicator.percent(framePower(samples, sampleRate, channels));
        int volume = continuous ? smoothVolume(previous.volumePercent, rawVolume) : rawVolume;
        var wave = continuous ? previous.wave : VoiceIndicator.Wave.EMPTY;
        int detected = 0;
        int frames = samples.length / channels;
        int window = sampleRate / 100; // 10 ms: avoid averaging short peaks over the whole packet.
        for (int start = 0; start < frames; start += window) {
            int count = Math.min(window, frames - start);
            double energy = channelEnergy(samples, start * channels, count, channels);
            if (channels == 2) energy = Math.max(energy, channelEnergy(samples, start * channels + 1, count, channels));
            long duration = Math.round(count * 1_000_000_000.0 / sampleRate);
            wave = wave.append(VoiceIndicator.percent(energy), duration);
            // Once above the threshold, allow modest level changes and brief dips without counting silence as loud.
            double threshold = loud == 0 ? session.loudPower : session.loudPower * 0.85 * 0.85;
            if (energy >= threshold) {
                loud = Math.min(session.loudNanos, loud + duration);
                // Weight the whole detection interval so a single loud sample can't set the severity.
                power += (energy - power) * Math.min(1.0, (double) duration / loud);
                quiet = 0;
                if (loud >= session.loudNanos) {
                    level = Math.max(level, VoiceIndicator.classify(session.minimum, power));
                    detected = Math.max(detected, level);
                }
            } else {
                quiet = Math.min(QUIET_TOLERANCE, quiet + duration);
                if (quiet >= QUIET_TOLERANCE) {
                    loud = 0;
                    level = 0;
                    power = 0;
                }
            }
        }
        if (detected > 0 && session.recognitionEnabled) report(session, player, name, now, Reason.LOUD, detected, null);
        return new Level(name, now, loud, quiet, power, level, volume, wave);
    }

    private static double framePower(short[] samples, int sampleRate, int channels) {
        int frames = samples.length / channels;
        double power = channelEnergy(samples, 0, frames, channels);
        if (channels == 2) power = Math.max(power, channelEnergy(samples, 1, frames, channels));
        return power;
    }

    private static int smoothVolume(int previous, int current) {
        double factor = current >= previous ? 0.65 : 0.4;
        return Math.clamp((int) Math.round(previous + (current - previous) * factor), 0, 100);
    }

    private static double channelEnergy(short[] samples, int start, int count, int channels) {
        long squares = 0;
        for (int i = start, end = start + count * channels; i < end; i += channels) {
            squares += (long) samples[i] * samples[i];
        }
        return (double) squares / count;
    }

    private synchronized void startWorker() {
        VoiceModels.RU.request(models);
        VoiceModels.EN.request(models);
        russian.start();
        english.start();
    }

    synchronized void excludeStaff(ModerationConfig config) {
        if (active == null) return;
        active.levels.values().removeIf(level -> config.isStaff(level.name));
        active.alerts.values().removeIf(alert -> config.isStaff(alert.name));
        active.incidents.removeIf(incident -> config.isStaff(incident.name));
        nicknameHits = List.of();
    }

    synchronized void stop() {
        SimpleVoiceReception.setRequested(false);
        connection = null;
        nicknameHits = List.of();
        hudRows.clear();
        knownNames = Map.of();
        active = null;
        playbackMuted = false;
        russian.stop();
        english.stop();
    }

    boolean loading() {
        Session session = active;
        return VoiceModels.downloading() || session != null && session.recognitionEnabled && (russian.loading() || english.loading());
    }

    private final class SpeechWorker {
        final ArrayBlockingQueue<Frame> audio = new ArrayBlockingQueue<>(MAX_SPEAKERS * 50);
        final VoiceModels model;
        final boolean checkMusic;
        volatile Thread thread;
        volatile Thread prepared;

        boolean loading() {
            Thread current = thread;
            return model.directory() != null && current != null && current.isAlive() && current != prepared;
        }

        SpeechWorker(VoiceModels model, boolean checkMusic) {
            this.model = model;
            this.checkMusic = checkMusic;
        }

        void start() {
            if (thread != null && thread.isAlive()) return;
            thread = Thread.ofPlatform().daemon().name("Solitude voice: " + model).unstarted(() -> analyze(this));
            thread.start();
        }

        void stop() {
            if (thread != null) thread.interrupt();
            thread = null;
            prepared = null;
            audio.clear();
        }
    }

    private void analyze(SpeechWorker worker) {
        Map<UUID, Speaker> speakers = new HashMap<>();
        Session session = null;
        var speech = new VoiceRecognition(worker.model);
        try {
            while (Thread.currentThread() == worker.thread && !Thread.currentThread().isInterrupted()) {
                Frame frame = worker.audio.poll(100, TimeUnit.MILLISECONDS);
                if (Thread.currentThread() != worker.thread) break;
                long now = System.nanoTime();
                if (session != active) {
                    speakers.values().forEach(Speaker::close);
                    speakers.clear();
                    session = active;
                }
                if (session == null || !session.recognitionEnabled) continue;
                if (worker.prepared != Thread.currentThread() && worker.model.directory() != null) {
                    speech.prepare();
                    if (Thread.currentThread() != worker.thread) break;
                    speakers.values().forEach(Speaker::close);
                    speakers.clear();
                    worker.prepared = Thread.currentThread();
                }
                if (frame != null && (frame.session != session || now - frame.at > TimeUnit.SECONDS.toNanos(5))) continue;
                Session current = session;
                long speechTime = frame == null ? now : frame.at;
                speakers.values().removeIf(speaker -> {
                    if (speechTime - speaker.lastFrame < PAUSE) return false;
                    speaker.finish(current, now);
                    speaker.close();
                    return true;
                });
                if (frame == null || SolitudeModeration.isStaff(frame.name)) continue;
                Speaker speaker = speakers.get(frame.player);
                if (speaker == null) {
                    if (speakers.size() >= MAX_SPEAKERS) continue;
                    speaker = new Speaker(frame, speech.openStream(), worker.checkMusic);
                    speakers.put(frame.player, speaker);
                }
                speaker.accept(frame);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            speakers.values().forEach(Speaker::close);
            speech.close();
        }
    }

    HudPanel.Bounds render(Minecraft client, GuiGraphicsExtractor graphics, ModerationConfig config, boolean preview,
                           double mouseX, double mouseY) {
        if (!preview) nicknameHits = List.of();
        boolean icons = config.voiceIcons;
        boolean showVolume = config.voiceVolumeMode != VolumeMode.OFF;
        Session session = active;
        long now = System.nanoTime();
        List<VoiceEntry> entries = new ArrayList<>();
        if (session != null && (preview || connection == client.getConnection()) && SolitudeServer.isCurrent(client)) {
            Map<UUID, VoiceEntry> byPlayer = new HashMap<>();
            if (showVolume) {
                session.levels.forEach((player, level) -> {
                    if (volumeRecent(now, level, session)) byPlayer.put(player, new VoiceEntry(player, level.name, null, level));
                });
            }
            session.alerts.forEach((player, alert) -> {
                if (!alert.recent(now)) return;
                VoiceEntry old = byPlayer.get(player);
                byPlayer.put(player, new VoiceEntry(player, alert.name, alert, old == null ? null : old.level));
            });
            var ordered = new ArrayList<>(byPlayer.values());
            if (showVolume) {
                ordered.sort(Comparator.comparing(VoiceEntry::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(VoiceEntry::name));
            } else {
                ordered.sort(Comparator.comparingLong(VoiceEntry::lastActivity).reversed()
                        .thenComparing(VoiceEntry::name, String.CASE_INSENSITIVE_ORDER));
            }
            entries = List.copyOf(ordered);
        }
        int rowHeight = HudPanel.ROW_HEIGHT;
        int shown = Math.min(entries.size(), Math.min(7, Math.max(0, (graphics.guiHeight() - 55) / rowHeight)));
        String title = "Войс: " + entries.size();
        List<HudEntry> visible = new ArrayList<>(shown);
        for (int i = 0; i < shown; i++) {
            VoiceEntry entry = entries.get(i);
            Alert alert = entry.alert;
            Level level = entry.level;
            var indicator = new VoiceIndicator(alert != null && isRecent(now, alert.loudAt) ? alert.level : 0,
                    alert != null && isRecent(now, alert.relativeAt), alert != null && isRecent(now, alert.mentionAt),
                    alert != null && isRecent(now, alert.musicAt), level == null ? -1 : level.volumePercent,
                    session.minimum, config.voiceVolumeMode, level == null ? VoiceIndicator.Wave.EMPTY : level.wave);
            visible.add(new HudEntry(entry.player, entry.name, indicator));
        }
        var rows = hudRows.update(graphics, visible, preview, now);
        if (rows.isEmpty() && entries.isEmpty() && !preview) return null;
        String footer = shown < entries.size() ? "Ещё: " + (entries.size() - shown) : "";
        if (rows.isEmpty() && entries.isEmpty() && !GlassUi.compactPreview(graphics)) footer = "Нет срабатываний";
        int width = Math.max(HudPanel.measure(graphics,client.font,title), HudPanel.measure(graphics,client.font,footer));
        for (var row : rows) {
            var entry = row.item;
            width = Math.max(width, HudPanel.FACE_SPACE + HudPanel.measure(graphics,client.font,entry.name) + entry.indicator.width(graphics,client.font,icons));
        }
        int height = hudRows.height() + (footer.isEmpty() ? 1 : 2) * rowHeight;
        float opacity = hudRows.opacity(preview);
        int defaultTop = preview && (client.gui.screen() instanceof ModerationScreen || client.gui.screen() instanceof ModFunctionsScreen) ? 6 : 26;
        HudPanel.Bounds bounds = HudPanel.drawBackground(graphics, width, height, config.voiceHud, defaultTop, opacity);
        int x = bounds.left() + 5;
        int top = bounds.top() + 4;
        HudPanel.text(graphics, client.font, title, x, top, ARGB.multiplyAlpha(0xFF75D9FF,opacity));
        boolean clickable = !preview && client.gui.screen() instanceof ChatScreen;
        List<NicknameHit> hits = new ArrayList<>(shown);
        int next = top + rowHeight;
        for (var row : rows) {
            int y = next;
            next += row.height();
            float alpha = row.alpha();
            if (alpha <= 0) continue;
            HudEntry entry = row.item;
            String name = entry.name;
            int start = x + row.shift();
            int nameWidth = HudPanel.FACE_SPACE + HudPanel.measure(graphics,client.font,name);
            boolean hovered = false;
            if (clickable && row.clickable()) {
                var nameBounds = new HudPanel.Bounds(start, y, nameWidth, row.height());
                hits.add(new NicknameHit(entry.player, name, nameBounds));
                hovered = nameBounds.contains(mouseX, mouseY);
            }
            row.drawAvatar(graphics,start,y);
            HudPanel.text(graphics, client.font, name, start + HudPanel.FACE_SPACE, y, ARGB.multiplyAlpha(hovered ? 0xFF75D9FF : 0xFFFFFFFF,alpha));
            entry.indicator.draw(graphics, client.font, start + nameWidth, y, icons, alpha);
        }
        if (!footer.isEmpty()) HudPanel.text(graphics, client.font, footer, x, next, ARGB.white(opacity));
        if (clickable) nicknameHits = hits;
        return bounds;
    }

    String nicknameAt(ChatScreen chat, double x, double y, VolumeMode mode) {
        Minecraft client = Minecraft.getInstance();
        Session session = active;
        if (session == null || client.gui.screen() != chat || client.gui.hud.isHidden()
                || connection != client.getConnection() || !SolitudeServer.isCurrent(client)) return null;

        // Check the drawn coordinates even if new alerts have reordered the rows since the last frame.
        long now = System.nanoTime();
        for (NicknameHit hit : nicknameHits) {
            if (!hit.bounds.contains(x, y)) continue;
            Alert alert = session.alerts.get(hit.player);
            Level level = session.levels.get(hit.player);
            if (hit.name.equals(alert == null ? level == null ? "" : level.name : alert.name)
                    && (alert != null && alert.recent(now) || mode != VolumeMode.OFF && volumeRecent(now, level, session))) return hit.name;
        }
        return null;
    }

    private static boolean isRecent(long now, long time) {
        return time != 0 && now - time < ALERT_TTL;
    }

    private static boolean volumeRecent(long now, Level level, Session session) {
        return level != null && level.lastFrame != 0 && now - level.lastFrame < session.volumeHoldNanos;
    }

    private enum Reason { LOUD, RELATIVES, MUSIC }

    private static void mention(Session session, UUID player, String name, long now) {
        session.alerts.compute(player, (id, previous) -> {
            if (SolitudeModeration.isStaff(name)) return null;
            Alert old = previous == null ? new Alert(name, 0, 0, 0, 0, 0) : previous;
            if (old.mentionAt == 0 || now - old.mentionAt >= SIGNAL_REARM) session.signal.compareAndSet(null, new Signal(name, "MENTION"));
            return new Alert(name, old.loudAt, old.level, old.musicAt, now, old.relativeAt);
        });
    }

    private static void report(Session session, UUID player, String name, long now, Reason reason, int loudLevel, String speech) {
        session.alerts.compute(player, (id, previous) -> {
            if (SolitudeModeration.isStaff(name)) return null;
            Alert old = previous == null ? new Alert(name, 0, 0, 0, 0, 0) : previous;
            // Audio callbacks arrive every 20 ms. Signal only a new incident or a rise in severity.
            long last = switch (reason) {
                case LOUD -> old.loudAt;
                case RELATIVES -> old.relativeAt;
                case MUSIC -> old.musicAt;
            };
            if (last == 0 || now - last >= SIGNAL_REARM || loudLevel > old.level) {
                session.signal.set(new Signal(name, reason.name()));
                session.incidents.offer(switch (reason) {
                    case LOUD -> new Incident(player, name, Violation.LOUD, "уровень " + loudLevel + "/3, порог "
                            + session.minimum + "%, от " + TimeUnit.NANOSECONDS.toMillis(session.loudNanos) + " мс");
                    case RELATIVES -> new Incident(player, name, Violation.RELATIVES, "распознано: «" + speech + "»");
                    case MUSIC -> new Incident(player, name, Violation.MUSIC, "возможна музыка · проверьте звук");
                });
            }
            return switch (reason) {
                case LOUD -> new Alert(name, now, loudLevel, old.musicAt, old.mentionAt, old.relativeAt);
                case RELATIVES -> new Alert(name, old.loudAt, old.level, old.musicAt, old.mentionAt, now);
                case MUSIC -> new Alert(name, old.loudAt, old.level, now, old.mentionAt, old.relativeAt);
            };
        });
    }

    private record Session(ChatRules rules, boolean recognitionEnabled, int minimum, double loudPower, long loudNanos,
                           boolean musicEnabled, long volumeHoldNanos,
                           Map<UUID, Alert> alerts, Map<UUID, Level> levels, AtomicReference<Signal> signal, ArrayBlockingQueue<Incident> incidents) {}
    private record Signal(String name, String detector) {}
    private record Incident(UUID player, String name, Violation kind, String evidence) {}
    private record Frame(Session session, UUID player, String name, int sampleRate, int channels, short[] samples, long at) {}
    private record Level(String name, long lastFrame, long loudNanos, long quietNanos, double power, int level,
                         int volumePercent, VoiceIndicator.Wave wave) {}
    private record VoiceEntry(UUID player, String name, Alert alert, Level level) {
        long lastActivity() {
            long alertTime = alert == null ? 0 : alert.lastAlert();
            return Math.max(alertTime, level == null ? 0 : level.lastFrame);
        }
    }
    private record NicknameHit(UUID player, String name, HudPanel.Bounds bounds) {}
    private record HudEntry(UUID player, String name, VoiceIndicator indicator) {}
    private record Alert(String name, long loudAt, int level, long musicAt, long mentionAt, long relativeAt) {
        boolean recent(long now) {
            return isRecent(now, loudAt) || isRecent(now, relativeAt) || isRecent(now, mentionAt) || isRecent(now, musicAt);
        }

        long lastAlert() {
            long last = loudAt;
            if (last == 0 || mentionAt != 0 && mentionAt > last) last = mentionAt;
            if (last == 0 || relativeAt != 0 && relativeAt > last) last = relativeAt;
            return last == 0 || musicAt != 0 && musicAt > last ? musicAt : last;
        }
    }

    private static final class Speaker implements AutoCloseable {
        private final UUID player;
        private final String name;
        private final MusicDetector music;
        private long lastFrame;
        private final VoiceRecognition.Stream recognizer;

        Speaker(Frame frame, VoiceRecognition.Stream recognizer, boolean checkMusic) {
            player = frame.player;
            name = frame.name;
            music = checkMusic && frame.session.musicEnabled ? new MusicDetector() : null;
            this.recognizer = recognizer;
        }

        void accept(Frame frame) {
            lastFrame = frame.at;
            short[] mono = VoiceRecognition.mono16k(frame.samples, frame.sampleRate, frame.channels);
            if (music != null && music.accept(mono)) report(frame.session, player, name, frame.at, Reason.MUSIC, 0, null);
            if (recognizer != null) {
                checkSpeech(frame.session, frame.at, recognizer.accept(mono));
                if (recognizer.previewMention(frame.session.rules)) mention(frame.session, player, name, frame.at);
            }
        }

        void checkSpeech(Session session, long now, List<String> words) {
            if (words.isEmpty()) return;
            if (session.rules.matchesVoiceInsult(words)) {
                String transcript = String.join(" ", words).replace("  ", " … ");
                report(session, player, name, now, Reason.RELATIVES, 0, transcript);
            } else if (session.rules.mentionsFamily(words)) {
                mention(session, player, name, now);
            }
        }

        void finish(Session session, long now) {
            if (recognizer != null) checkSpeech(session, now, recognizer.finish());
        }

        @Override
        public void close() {
            if (recognizer != null) recognizer.close();
        }
    }
}
