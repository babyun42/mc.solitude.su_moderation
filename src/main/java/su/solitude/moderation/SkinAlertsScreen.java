package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class SkinAlertsScreen extends ModerationSettingsScreen {
    SkinAlertsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Оповещения о скинах"));
    }

    @Override
    protected void initSettings() {
        int w = Math.min(300, width - 16), x = (width - w) / 2;
        addRenderableWidget(CycleButton.onOffBuilder(draft.skinMessages).create(x, 35, w, 20,
                Component.literal("Сообщения в чате"), (button, value) -> { draft.skinMessages = value; changed(); }));
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(width / 2 - 50, Math.min(height - 26, 150), 100, 20).build());
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.centeredText(font, "Без сообщений сигнал не звучит.", width / 2, 113, faded(0xD0D0D0));
        graphics.centeredText(font, "Красная рамка в галерее остаётся.", width / 2, 126, faded(0xD0D0D0));
    }
}
