package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import su.solitude.moderation.ModFunctions.Feature;
import su.solitude.moderation.ModFunctions.Preference;
import su.solitude.moderation.ModFunctions.VanishDisplay;

final class ModFunctionsScreen extends ModerationSettingsScreen {
    ModFunctionsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Мод функции"));
    }

    @Override
    protected void initSettings() {
        int w = Math.min(290, width - 16);
        addRenderableWidget(CycleButton.<Preference>builder(value -> Component.literal(value.label), draft.moderator)
                .withValues(Preference.values()).create((width - w) / 2, 27, w, 20,
                        Component.literal("Режим модератора /mod on/off"), (button, value) -> {
                            draft.moderator = value;
                            changed();
                    })).setTooltip(tip("Автовход через 0,1 с. Если функции не отвечают, мод проверяет /mod on с паузами до 3 минут. После подтверждения загружает персонал из /mod list. Ручные изменения имеют приоритет."));
        for (Feature feature : Feature.values()) {
            int y = 66 + feature.ordinal() * 39;
            int left = (width - w) / 2;
            int featureWidth = feature == Feature.VANISH ? (w - 6) / 2 : w;
            addRenderableWidget(CycleButton.<Preference>builder(value -> Component.literal(value.label), feature.desired(draft))
                    .withValues(Preference.values()).create(left, y, featureWidth, 20,
                            Component.literal(feature.label), (button, value) -> {
                                switch (feature) {
                                    case VANISH -> draft.vanish = value;
                                    case ANTICHEAT -> draft.anticheat = value;
                                    case SPY -> draft.spy = value;
                                }
                                changed();
                    }))
                    .setTooltip(tip("/" + feature.command() + " · Если 6 с нет ответа и автовход включён, мод повторно проверит /mod on. Повтор переключения возможен только после подтверждения режима. Ручная команда отменяет повтор."));
            if (feature == Feature.VANISH) {
                addRenderableWidget(CycleButton.<VanishDisplay>builder(value -> Component.literal(value.label), draft.vanishDisplay)
                        .withValues(VanishDisplay.values()).create(left + featureWidth + 6, y, w - featureWidth - 6, 20,
                                Component.literal("Отображение"), (button, value) -> { draft.vanishDisplay = value; changed(); }))
                        .setTooltip(tip("Состояние ваниша: босс-бар, Actionbar, HUD в текущей теме или скрыть. Для HUD перетащите панель, чтобы переместить её, или нажмите для настройки фона."));
            }
        }
        int left = (width - w) / 2;
        int half = (w - 6) / 2;
        int y = Math.min(201, height - 50);
        addRenderableWidget(CycleButton.<Preference>builder(value -> Component.literal(value.label), draft.flight)
                .withValues(Preference.values()).create(left, y, half, 20, Component.literal("Полёт"),
                        (button, value) -> { draft.flight = value; changed(); }))
                .setTooltip(tip("Через 1 с после /mod on проверяет разрешение полёта. При автовходе перед повторным включением ждёт подтверждения режима и сверяет права ещё раз. В творческом режиме и наблюдении не переключает."));
        addRenderableWidget(new AbstractSliderButton(left + half + 6, y, half, 20, speedLabel(), draft.flightSpeed / 10.0) {
            @Override protected void updateMessage() { setMessage(speedLabel()); }
            @Override protected void applyValue() {
                int speed = (int) Math.round(value * 10);
                if (speed != draft.flightSpeed) { draft.flightSpeed = speed; changed(); }
            }
        }).setTooltip(tip("/flyspeed 0–10 · Применяется при «Полёт: Вкл.» после разрешения полёта сервером."));
        addDoneButton();
    }

    private Component speedLabel() { return Component.literal("Скорость: " + draft.flightSpeed + " из 10"); }

    @Override
    protected boolean showVanishPreview() {
        return draft.vanish != Preference.OFF && draft.vanishDisplay == VanishDisplay.HUD;
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        status(graphics,SolitudeModeration.modeStatus(),52,0x75D9FF,SolitudeModeration.waitingForMode());
        for (Feature feature : Feature.values()) {
            status(graphics,SolitudeModeration.featureStatus(feature),89+feature.ordinal()*39,0xD0D0D0,SolitudeModeration.waitingFor(feature));
        }
        if (height >= 244) status(graphics,SolitudeModeration.flightStatus(),182,0xD0D0D0,SolitudeModeration.waitingForFlight());
    }
}
