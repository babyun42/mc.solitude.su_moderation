package su.solitude.moderation;

import com.google.gson.JsonParser;
import com.sun.jna.Function;
import com.sun.jna.Native;
import net.fabricmc.loader.api.FabricLoader;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipInputStream;

final class VoiceRecognition implements AutoCloseable {
    private final String modelName;
    private static final int RATE = 16000;
    private Model model;
    private Function result;
    private Function partialResult;
    private Function finalResult;
    private boolean unavailable;

    VoiceRecognition(String modelName) {
        this.modelName = modelName;
    }

    void prepare() {
        if (unavailable || model != null) return;
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            var library = Native.getNativeLibrary(LibVosk.class);
            result = library.getFunction("vosk_recognizer_result");
            partialResult = library.getFunction("vosk_recognizer_partial_result");
            finalResult = library.getFunction("vosk_recognizer_final_result");
            model = new Model(modelDirectory(modelName).toAbsolutePath().toString());
            SolitudeModeration.LOGGER.info("Local voice recognizer ready: {}", modelName);
        } catch (IOException | RuntimeException | LinkageError e) {
            unavailable = true;
            SolitudeModeration.LOGGER.warn("Voice model unavailable: {}", modelName, e);
        }
    }

    Stream openStream() {
        prepare();
        if (unavailable) return null;
        try {
            return new Stream(new Recognizer(model, RATE), result, finalResult, partialResult);
        } catch (IOException | RuntimeException e) {
            unavailable = true;
            SolitudeModeration.LOGGER.warn("Could not start speech recognition: {}", modelName, e);
            return null;
        }
    }

    private static synchronized Path modelDirectory(String modelName) throws IOException {
        Path root = FabricLoader.getInstance().getGameDir().resolve(".solitude-moderation").toAbsolutePath().normalize();
        Path directory = root.resolve(modelName);
        Path ready = directory.resolve(".extracted");
        if (Files.isRegularFile(ready)) return directory;
        try (InputStream input = VoiceRecognition.class.getResourceAsStream("/assets/solitude_moderation/voice/" + modelName + ".zip")) {
            if (input == null) throw new IOException("Missing bundled language model: " + modelName);
            try (ZipInputStream zip = new ZipInputStream(input)) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    Path path = root.resolve(entry.getName()).normalize();
                    if (!path.startsWith(directory)) throw new IOException("Invalid language model archive");
                    if (entry.isDirectory()) {
                        Files.createDirectories(path);
                    } else {
                        Files.createDirectories(path.getParent());
                        Files.copy(zip, path, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
        }
        Files.writeString(ready, modelName);
        return directory;
    }

    @Override
    public void close() {
        if (model != null) model.close();
    }

    static short[] mono16k(short[] samples, int sampleRate, int channels) {
        if (sampleRate == RATE && channels == 1) return samples;
        int inputFrames = samples.length / channels;
        short[] mono = new short[Math.max(1, inputFrames * RATE / sampleRate)];
        for (int i = 0; i < mono.length; i++) {
            int from = i * inputFrames / mono.length;
            int to = Math.max(from + 1, (i + 1) * inputFrames / mono.length);
            int sum = 0;
            for (int j = from * channels; j < to * channels; j++) sum += samples[j];
            mono[i] = (short) (sum / ((to - from) * channels));
        }
        return mono;
    }

    static final class Stream implements AutoCloseable {
        private static final double MIN_WORD_CONFIDENCE = 0.65;
        private static final double MAX_WORD_GAP = 0.6;
        private final Recognizer recognizer;
        private final Function result;
        private final Function finalResult;
        private final Function partialResult;
        private int samplesSincePreview;
        private int previewWords;

        Stream(Recognizer recognizer, Function result, Function finalResult, Function partialResult) {
            this.recognizer = recognizer;
            recognizer.setWords(true);
            recognizer.setPartialWords(true);
            this.result = result;
            this.finalResult = finalResult;
            this.partialResult = partialResult;
        }

        List<String> accept(short[] mono) {
            if (recognizer.acceptWaveForm(mono, mono.length)) {
                samplesSincePreview = previewWords = 0;
                return words(result);
            }
            samplesSincePreview += mono.length;
            return List.of();
        }

        // Long, uninterrupted speech may not produce a final result for many seconds.
        // Only use the stable part of Vosk's preview for HUD hints, never for a sanction.
        boolean previewMention(ChatRules rules) {
            if (samplesSincePreview < RATE) return false;
            samplesSincePreview = 0;
            List<String> preview = words(partialResult);
            return rules.mentionsFamily(preview, previewStart);
        }

        List<String> finish() {
            return words(finalResult);
        }

        private int previewStart;

        private List<String> words(Function function) {
            // Vosk returns UTF-8 JSON regardless of the Windows ANSI code page.
            var pointer = function.invokePointer(new Object[] {recognizer.getPointer()});
            if (pointer == null) return List.of();
            var json = JsonParser.parseString(pointer.getString(0, StandardCharsets.UTF_8.name())).getAsJsonObject();
            boolean preview = function == partialResult;
            var words = json.getAsJsonArray(preview ? "partial_result" : "result");
            if (words == null || words.isEmpty()) return List.of();
            int start = preview ? previewWords : 0;
            if (preview) previewWords = words.size();
            if (start >= words.size()) return List.of();
            // Include the previous possessive (e.g. «у меня»), but only highlight new words.
            int context = Math.max(0, start - 6);
            List<String> accepted = new ArrayList<>(words.size() - context);
            double previousEnd = Double.NaN;
            for (int i = context; i < words.size(); i++) {
                var word = words.get(i).getAsJsonObject();
                if (word.get("start").getAsDouble() - previousEnd > MAX_WORD_GAP) accepted.add("");
                if (preview && i == start) previewStart = accepted.size();
                previousEnd = word.get("end").getAsDouble();
                String text = word.get("word").getAsString().replace('ё', 'е');
                double confidence = word.get("conf").getAsDouble();
                // Allow uncertain modifiers, not uncertain accusations or skipped negations.
                accepted.add(confidence >= MIN_WORD_CONFIDENCE || confidence >= 0.4 && ChatRules.voiceLink(text) ? text : "");
            }
            return accepted;
        }

        @Override
        public void close() {
            recognizer.close();
        }
    }
}
