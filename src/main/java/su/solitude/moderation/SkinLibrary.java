package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** One decision per texture, regardless of the account wearing it. */
final class SkinLibrary {
    enum Part {
        WHOLE("Весь скин"), HEAD("Голова"), FRONT("Грудь / живот"), BACK("Спина"),
        RIGHT_ARM("Правая рука"), LEFT_ARM("Левая рука"), WAIST("Пояс / пах"), LEGS("Ноги"), OUTER("Второй слой");
        final String label;
        Part(String label) { this.label = label; }
    }

    record Entry(String name, boolean blocked, Part part, String reason, boolean slim, String snapshot) {
        Entry {
            if (!SolitudeModeration.validUsername(name)) name = "Без ника";
            if (part == null) part = Part.WHOLE;
            reason = reason == null ? "" : reason.replaceAll("[\\p{Cntrl}§]", "").strip();
            if (reason.length() > 80) reason = reason.substring(0, 80);
            if (snapshot == null || snapshot.length() > 24000) snapshot = "";
        }

        String description() {
            if (!blocked) return "Белый список";
            return "Чёрный список · " + part.label + (reason.isEmpty() ? "" : ": " + reason);
        }

        Entry decision(boolean block, Part region, String note) {
            return new Entry(name, block, block ? region : Part.WHOLE, block ? note : "", slim, snapshot);
        }

        // Local 64x64 ARGB snapshot for offline review. Never fetch a texture from a saved URL.
        int[] pixels() {
            if (snapshot.isEmpty()) return null;
            try (var in = new InflaterInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(snapshot)))) {
                byte[] raw = in.readNBytes(64 * 64 * 4 + 1);
                if (raw.length != 64 * 64 * 4) return null;
                int[] pixels = new int[64 * 64];
                ByteBuffer.wrap(raw).asIntBuffer().get(pixels);
                return pixels;
            } catch (IOException | IllegalArgumentException e) {
                return null;
            }
        }
    }

    static Entry capture(String name, PlayerSkin skin, int[] pixels) {
        var buffer = ByteBuffer.allocate(64 * 64 * 4);
        buffer.asIntBuffer().put(pixels);
        var data = new ByteArrayOutputStream();
        try (var out = new DeflaterOutputStream(data)) {
            out.write(buffer.array());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return new Entry(name, false, Part.WHOLE, "", skin.model() == PlayerModelType.SLIM,
                Base64.getEncoder().encodeToString(data.toByteArray()));
    }

    private Map<String, Entry> entries = new LinkedHashMap<>();
    private transient List<SkinDetector.Analysis> examples;
    private final transient Map<SkinDetector.Analysis, Boolean> learned = new WeakHashMap<>();

    void migrate(Set<String> old) {
        if (entries == null) entries = new LinkedHashMap<>();
        entries.entrySet().removeIf(row -> row.getKey() == null || row.getKey().isBlank() || row.getValue() == null);
        if (old != null) {
            for (String id : old) if (id != null && !id.isBlank()) {
                entries.putIfAbsent(id, new Entry(null, true, Part.WHOLE, "Ранее отмеченный скин", false, ""));
            }
        }
    }

    SkinLibrary copy() {
        var result = new SkinLibrary();
        result.entries.putAll(entries);
        result.examples = examples;
        return result;
    }

    Entry get(String id) { return entries.get(id); }

    void set(String id, Entry entry) {
        if (entry == null) entries.remove(id);
        else entries.put(id, entry);
        examples = null;
        learned.clear();
    }

    List<String> keys(boolean blocked) {
        return entries.entrySet().stream().filter(row -> row.getValue().blocked == blocked)
                .map(Map.Entry::getKey).toList().reversed();
    }

    boolean recognizes(SkinDetector.Analysis candidate) {
        if (entries.isEmpty() || candidate.finding() == SkinDetector.Finding.NONE) return false;
        if (examples == null) {
            examples = new ArrayList<>();
            for (Entry entry : entries.values()) {
                if (entry.blocked) continue;
                int[] pixels = entry.pixels();
                if (pixels != null) examples.add(SkinDetector.analyze(pixels, entry.slim));
            }
        }
        return learned.computeIfAbsent(candidate, skin -> examples.stream().anyMatch(skin::similarTo));
    }

    static Identifier preview(Minecraft client, Entry entry, int slot) {
        int[] pixels = entry.pixels();
        if (pixels == null) return null;
        Identifier id = Identifier.fromNamespaceAndPath("solitude_moderation", "preview/" + slot);
        var texture = new DynamicTexture("Solitude skin preview", 64, 64, true);
        var image = texture.getPixels();
        for (int i = 0; i < pixels.length; i++) image.setPixel(i % 64, i / 64, pixels[i]);
        texture.upload();
        client.getTextureManager().register(id, texture);
        return id;
    }
}
