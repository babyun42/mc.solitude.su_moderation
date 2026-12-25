package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import su.solitude.moderation.ModerationConfig.VolumeMode;

final class VoiceSettingsScreen extends ModerationSettingsScreen {
    private static final Component VOLUME = Component.literal("Порог, % (1–100)");
    private static final Component DURATION = Component.literal("Время, мс (20–5000)");
    private static final Component HOLD = Component.literal("Память, мс (100–10000)");
    private String volume;
    private String duration;
    private String hold;
    private Component error;

    VoiceSettingsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Мод войс-чата"));
        volume = Integer.toString(draft.voiceLoudPercent);
        duration = Integer.toString(draft.voiceLoudMillis);
        hold = Integer.toString(draft.voiceVolumeHoldMillis);
    }

    @Override
    protected void initSettings() {
        int formWidth = Math.min(320, width - 16);
        int left = (width - formWidth) / 2;
        int column = (formWidth - 8) / 2;
        addRenderableWidget(CycleButton.onOffBuilder(draft.voiceEnabled).create(left, 31, column, 20,
                Component.literal("Детектор войса"), (button, value) -> { draft.voiceEnabled = value; changed(); }))
                .setTooltip(tip("Распознаёт русскую и английскую речь локально. Голубая реплика — упоминание родных, розовая — возможное оскорбление.\nПри отключённом Simple Voice Chat используется только приём. Микрофон остаётся выключенным."));
        addRenderableWidget(CycleButton.onOffBuilder(!draft.voicePlaybackMuted).create(left + column + 8, 31, column, 20,
                Component.literal("Звук игроков"), (button, value) -> { draft.voicePlaybackMuted = !value; changed(); }));
        EditBox volumeInput = addNumberField(VOLUME, volume, left, 69, column);
        volumeInput.setResponder(value -> { volume = value; updateNumbers(); });
        EditBox durationInput = addNumberField(DURATION, duration, left + column + 8, 69, column);
        durationInput.setResponder(value -> { duration = value; updateNumbers(); });
        addRenderableWidget(CycleButton.<VolumeMode>builder(mode -> Component.literal(mode.label), draft.voiceVolumeMode)
                .withValues(VolumeMode.values()).create(left, 103, column, 20, Component.literal("Громкость в HUD"),
                        (button, value) -> { draft.voiceVolumeMode = value; changed(); }))
                .setTooltip(tip("Полоска — текущий уровень. Волна — четыре последних отрезка речи, самый свежий справа. Чем громче голос, тем выше и краснее столбик. Проценты — значение от 0 до 100%. «Выкл.» скрывает громкость, сохраняя предупреждения."));
        EditBox holdInput = addNumberField(HOLD, hold, left + column + 8, 103, column);
        holdInput.setResponder(value -> { hold = value; updateNumbers(); });
        addRenderableWidget(CycleButton.booleanBuilder(Component.literal("Иконки"), Component.literal("Текст"), draft.voiceIcons)
                .create(left, 127, column, 20, Component.literal("Стиль HUD"), (button, value) -> { draft.voiceIcons = value; changed(); }));
        addRenderableWidget(CycleButton.onOffBuilder(draft.voiceMusicEnabled).create(left + column + 8, 127, column, 20,
                Component.literal("Музыка"), (button, value) -> { draft.voiceMusicEnabled = value; changed(); }))
                .setTooltip(tip("Ищет мелодию и ритм в голосе игрока примерно за 5 секунд. Порог громкости на этот детектор не влияет."));
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> { if (error == null) onClose(); })
                .bounds(width / 2 - 75, Math.min(height - 26, 198), 150, 20).build());
    }

    private EditBox addNumberField(Component label, String value, int x, int y, int width) {
        EditBox input = new EditBox(font, x, y, width, 18, label);
        input.setMaxLength(5);
        input.setValue(value);
        return addTextInput(input);
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        int left = (width - Math.min(320, width - 16)) / 2;
        graphics.text(font, VOLUME, left, 57, faded(0xD0D0D0));
        graphics.text(font, DURATION, width / 2 + 4, 57, faded(0xD0D0D0));
        graphics.text(font, HOLD, width / 2 + 4, 91, faded(0xD0D0D0));
        if (draft.voiceEnabled && height >= 220) {
            if (theme().loadingIndicatorEnabled() && SolitudeModeration.loadingVoice()) {
                String state = VoiceModels.downloading() ? "Загрузка моделей речи: " + VoiceModels.progress() + "%" : "Запуск распознавания речи";
                status(graphics, state, 167, 0xD0D0D0, true);
            } else if (VoiceModels.failed()) {
                status(graphics, "Ошибка загрузки модели · повтор через 2 мин", 167, 0xFF9977, false);
            }
        }
        if (SimpleVoiceReception.receiveOnly() && draft.voiceEnabled && height >= 235) {
            graphics.centeredText(font, "Simple Voice Chat: только приём", width / 2, 182, faded(0x75D9FF));
        }
        if (height >= 205) {
            int minimum = volume.matches("[0-9]{1,3}") ? Math.clamp(Integer.parseInt(volume), 1, 100) : draft.voiceLoudPercent;
            int center = width / 2;
            for (int i = 1; i <= 3; i++) {
                int x = center - 149 + (i - 1) * 60;
                VoiceIndicator.drawBars(graphics, x, 153, i, faded(VoiceIndicator.color(i)));
                graphics.text(font, "от " + VoiceIndicator.threshold(minimum, i) + "%", x + 12, 153, faded(0xFFFFFF));
            }
            VoiceIndicator.drawSpeech(graphics, center + 31, 153, faded(0xFF85BC));
            graphics.text(font, "родные", center + 44, 153, faded(0xFFFFFF));
            VoiceIndicator.drawNote(graphics, center + 92, 153, faded(VoiceIndicator.MUSIC_COLOR));
            graphics.text(font, "музыка", center + 105, 153, faded(0xFFFFFF));
        }
        if (error != null) graphics.centeredText(font, error, width / 2, height - 38, faded(0xFF7777));
    }

    private void updateNumbers() {
        int percent = volume.strip().matches("[0-9]{1,3}") ? Integer.parseInt(volume.strip()) : 0;
        int millis = duration.strip().matches("[0-9]{1,4}") ? Integer.parseInt(duration.strip()) : 0;
        int remembered = hold.strip().matches("[0-9]{1,5}") ? Integer.parseInt(hold.strip()) : 0;
        boolean volumeOk = percent >= 1 && percent <= 100, durationOk = millis >= 20 && millis <= 5000;
        boolean holdOk = remembered >= 100 && remembered <= 10000;
        if (volumeOk && percent != draft.voiceLoudPercent) { draft.voiceLoudPercent = percent; changed(); }
        if (durationOk && millis != draft.voiceLoudMillis) { draft.voiceLoudMillis = millis; changed(); }
        if (holdOk && remembered != draft.voiceVolumeHoldMillis) { draft.voiceVolumeHoldMillis = remembered; changed(); }
        error = volumeOk && durationOk && holdOk ? null : Component.literal("Введите числа в указанных пределах.");
    }
}
