package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

final class AfkSettingsScreen extends ModerationSettingsScreen {
    private static final int TOP = 33;
    private static final int FIRST_ROW = TOP + 37;
    private static final int SECOND_ROW = FIRST_ROW + 34;
    private static final int LINKS = SECOND_ROW + 24;
    private static final int DONE = LINKS + 43;
    private static final Component SECONDS = Component.literal("Время, с (5–3600)");
    private static final Component RADIUS = Component.literal("Полуширина зоны, блоков");
    private static final Component EXIT_DISTANCE = Component.literal("Расстояние выхода, блоков (1–128)");
    private String seconds;
    private String radius;
    private String exitDistance;
    private Component error;

    AfkSettingsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Мод AFK"));
        seconds = Integer.toString(draft.afkSeconds);
        radius = Double.toString(draft.afkRadius);
        exitDistance = Double.toString(draft.afkExitDistance);
    }

    @Override
    protected void initSettings() {
        int formWidth = Math.min(348, width - 16);
        int left = (width - formWidth) / 2;
        int column = (formWidth - 8) / 2;
        int right = left + column + 8;
        addRenderableWidget(CycleButton.onOffBuilder(draft.afkEnabled).create(left, TOP, formWidth, 20,
                Component.literal("Детектор AFK"), (button, value) -> { draft.afkEnabled = value; changed(); }));
        addNumberField(SECONDS, seconds, left, FIRST_ROW, column, value -> seconds = value);
        addNumberField(RADIUS, radius, right, FIRST_ROW, column, value -> radius = value);
        addNumberField(EXIT_DISTANCE, exitDistance, left, SECOND_ROW, formWidth, value -> exitDistance = value);
        addRenderableWidget(Button.builder(Component.literal("Белый список AFK"), button -> minecraft.gui.setScreen(
                new DictionaryScreen(this, draft, Component.literal("Белый список AFK"), "По одному нику на строку.",
                        draft.afkWhitelist, value -> draft.afkWhitelist = value))).bounds(left, LINKS, column, 20).build());
        addRenderableWidget(Button.builder(Component.literal("История AFK"), button -> minecraft.gui.setScreen(
                new AfkHistoryScreen(this, draft))).bounds(right, LINKS, column, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> { if (error == null) onClose(); })
                .bounds(width / 2 - 75, DONE, 150, 20).build());
    }

    private void addNumberField(Component label, String value, int x, int y, int fieldWidth, Consumer<String> responder) {
        EditBox field = new EditBox(font, x, y, fieldWidth, 18, label);
        field.setMaxLength(12);
        field.setValue(value);
        field.setResponder(text -> { responder.accept(text); updateNumbers(); });
        addTextInput(field);
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        int formWidth = Math.min(348, width - 16);
        int left = (width - formWidth) / 2;
        graphics.text(font, SECONDS, left, FIRST_ROW - 12, faded(0xD0D0D0));
        graphics.text(font, RADIUS, left + (formWidth - 8) / 2 + 8, FIRST_ROW - 12, faded(0xD0D0D0));
        graphics.text(font, EXIT_DISTANCE, left, SECOND_ROW - 12, faded(0xD0D0D0));
        if (error != null) graphics.centeredText(font, error, width / 2, DONE - 16, faded(0xFF7777));
    }

    private void updateNumbers() {
        int time = seconds.strip().matches("[0-9]{1,4}") ? Integer.parseInt(seconds.strip()) : 0;
        double zone = number(radius), distance = number(exitDistance);
        boolean timeOk = time >= 5 && time <= 3600, zoneOk = zone >= 0.5 && zone <= 32, distanceOk = distance >= 1 && distance <= 128;
        if (timeOk && draft.afkSeconds != time) { draft.afkSeconds = time; changed(); }
        if (zoneOk && draft.afkRadius != zone) { draft.afkRadius = zone; changed(); }
        if (distanceOk && draft.afkExitDistance != distance) { draft.afkExitDistance = distance; changed(); }
        error = timeOk && zoneOk && distanceOk ? null : Component.literal("Пределы: 5–3600 с, зона 0,5–32, выход 1–128 блоков.");
    }

    private static double number(String text) {
        try { return Double.parseDouble(text.strip().replace(',', '.')); }
        catch (NumberFormatException ignored) { return Double.NaN; }
    }
}
