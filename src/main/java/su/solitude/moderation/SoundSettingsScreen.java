package su.solitude.moderation;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** All sound switches, volumes and per-detector sound choices in one place. */
final class SoundSettingsScreen extends ModerationSettingsScreen {
    SoundSettingsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Звуки мода"));
    }

    @Override
    protected void initSettings() {
        int w = Math.min(320, width - 16), x = (width - w) / 2;
        addRenderableWidget(CycleButton.onOffBuilder(draft.chatSoundEnabled).create(x, 28, w, 20,
                Component.literal("Звуки чата"), (button, value) -> { draft.chatSoundEnabled = value; changed(); }));
        addSignalVolume(x, 52, w, () -> draft.chatSoundPercent, value -> draft.chatSoundPercent = value, "chat.RELATIVES");
        addSoundPicker("all", x, 76, w);

        addRenderableWidget(CycleButton.onOffBuilder(draft.voiceSoundEnabled).create(x, 108, w, 20,
                Component.literal("Звуки войс-чата"), (button, value) -> { draft.voiceSoundEnabled = value; changed(); }));
        addSignalVolume(x, 132, w, () -> draft.voiceSoundPercent, value -> draft.voiceSoundPercent = value, "voice.LOUD");

        addRenderableWidget(CycleButton.onOffBuilder(draft.skinSoundEnabled).create(x, 164, w, 20,
                Component.literal("Звуки скинов"), (button, value) -> { draft.skinSoundEnabled = value; changed(); }));
        addSignalVolume(x, 188, w, () -> draft.skinSoundPercent, value -> draft.skinSoundPercent = value, "skin");

        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(width / 2 - 50, Math.min(height - 26, 264), 100, 20).build());
    }

    @Override
    protected void extractSettings(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (height >= 254) graphics.centeredText(font, "Выберите детектор и звук Minecraft.", width / 2, Math.min(246,height-40), faded(0xD0D0D0));
    }
}
