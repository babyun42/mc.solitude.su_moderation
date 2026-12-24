package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.stream.IntStream;

final class PlayerCheckScreen extends ModerationSettingsScreen {
    PlayerCheckScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Проверка игрока"));
    }

    @Override protected void initSettings() {
        int w = Math.min(290, width - 16), x = (width - w) / 2;
        addRenderableWidget(CycleButton.onOffBuilder(draft.playerChecks).create(x, 30, w, 20,
                Component.literal("Автопроверка /mod при детекте"), (b, v) -> { draft.playerChecks = v; changed(); }))
                .setTooltip(tip("При детекте проверяет активные варны, муты и баны, даже если предложения выключены. Для предложений дополнительно загружает жалобы. Если сервер не ответил, используется локальная история."));
        addRenderableWidget(CycleButton.onOffBuilder(draft.checkSummary).create(x, 56, w, 20,
                Component.literal("Сводка и подробности в чате"), (b, v) -> { draft.checkSummary = v; changed(); }));
        addRenderableWidget(CycleButton.onOffBuilder(draft.useServerHistory).create(x, 82, w, 20,
                Component.literal("Учитывать историю в наказании"), (b, v) -> { draft.useServerHistory = v; changed(); }))
                .setTooltip(tip("Только однозначные совпадения по причине и сроку из вкладки «Наказание». Жалобы не меняют наказание."));
        addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal(v == 0 ? "Выкл." : v + " с"), draft.checkCacheSeconds)
                .withValues(ModerationConfig.CHECK_CACHE).create(x, 108, w, 20, Component.literal("Кэш проверки"),
                        (b, v) -> { draft.checkCacheSeconds = v; changed(); }));
        addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal("UTC" + (v >= 0 ? "+" : "") + v), draft.serverUtcOffset)
                .withValues(IntStream.rangeClosed(-12, 14).boxed().toList()).create(x, 134, w, 20,
                        Component.literal("Время сервера"), (b, v) -> { draft.serverUtcOffset = v; changed(); }));
        addDoneButton(181);
    }

    @Override protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.centeredText(font, "Жалобы — только для справки.", width / 2, 167, faded(0x75D9FF));
        graphics.centeredText(font, "Выдача наказания — по подтверждению.", width / 2, 181, faded(0xD0D0D0));
    }
}
