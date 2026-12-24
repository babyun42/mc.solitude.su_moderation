package su.solitude.moderation;

import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

final class SoundPickerScreen extends SearchListScreen<String> {
    private record Detector(String key, String name) {}
    private final List<Detector> detectors = new ArrayList<>();
    private Detector detector;
    private HighlightSound playing;

    SoundPickerScreen(Screen parent, ModerationConfig draft, String section) {
        super(parent, draft, "Звуки Minecraft · нажмите на название для выбора");
        addDetectors(section);
        detector = detectors.getFirst();
    }

    private void addDetectors(String section) {
        if (section.equals("all") || section.equals("skin")) detectors.add(new Detector("skin", "Скины"));
        if (!section.equals("skin")) {
            if (section.equals("all") || section.equals("chat")) {
                detectors.add(new Detector("chat.RELATIVES", Violation.RELATIVES.label));
                detectors.add(new Detector("chat.TWITCH", "Спам Twitch"));
            }
            if (section.equals("all") || section.equals("voice")) detectors.add(new Detector("voice.LOUD", "Громкий голос"));
            if (section.equals("all") || section.equals("voice")) detectors.add(new Detector("voice.MUSIC", "Музыка"));
            for (Violation kind : Violation.values()) {
                if (!kind.automatic() || kind == Violation.AFK || kind == Violation.CUSTOM || kind == Violation.LOUD || kind == Violation.MUSIC) continue;
                if (section.equals("all") && kind != Violation.RELATIVES) {
                    detectors.add(new Detector("chat." + kind.name(), kind.label));
                }
                if (section.equals("all") || section.equals("voice") && kind == Violation.RELATIVES) {
                    detectors.add(new Detector("voice." + kind.name(), kind.label));
                }
            }
            if (section.equals("all") || section.equals("chat")) for (var rule : draft.rules) {
                if (rule.trigger() == Violation.CUSTOM) detectors.add(new Detector("chat." + rule.id(), rule.name()));
            }
        }
    }

    @Override protected void header() {
        var cycle = addRenderableWidget(CycleButton.<Detector>builder(d -> Component.literal(d.name), detector)
                .withValues(detectors).create(left, 24, w - 122, 20, Component.literal("Детектор"), (button, value) -> {
                    detector = value;
                    stop();
                    scroll(0);
                }));
        cycle.active = detectors.size() > 1;
        button("Сбросить", left + w - 118, 24, 70, () -> select(null));
        button("Стоп", left + w - 44, 24, 44, this::stop);
    }

    @Override protected List<String> entries() {
        return minecraft.getSoundManager().getAvailableSounds().stream().map(Object::toString).sorted().toList();
    }

    @Override protected String label(String id) { return (id.equals(draft.sound(detector.key)) ? "✓ " : "") + id; }
    @Override protected String hint(String id) { return id; }
    @Override protected String status() { return "Выбрано: " + draft.sound(detector.key); }
    @Override protected boolean canPreview() { return true; }

    @Override protected void select(String id) {
        draft.setSound(detector.key, id);
        changed();
        scroll(0);
    }

    @Override protected void preview(String id) {
        stop();
        playing = HighlightSound.play(minecraft, volume(), id);
    }

    private int volume() {
        String key = detector.key;
        if (key.equals("skin")) return draft.skinSoundPercent;
        return key.startsWith("voice.") ? draft.voiceSoundPercent : draft.chatSoundPercent;
    }

    private void stop() {
        if (playing != null) minecraft.getSoundManager().stop(playing);
        playing = null;
    }

    @Override public void removed() {
        stop();
        super.removed();
    }
}
