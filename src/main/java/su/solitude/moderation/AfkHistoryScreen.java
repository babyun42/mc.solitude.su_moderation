package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

final class AfkHistoryScreen extends ModerationSettingsScreen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());
    private static final int ROW_HEIGHT = 20;
    private final List<Button> rows = new ArrayList<>();
    private List<AfkHistory.Entry> entries = List.of();
    private Button clear;
    private int first;

    AfkHistoryScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("История AFK"));
    }

    @Override
    protected void initSettings() {
        int formWidth = Math.min(380, width - 16);
        int left = (width - formWidth) / 2;
        addRenderableWidget(CycleButton.<Integer>builder(days -> Component.literal(days == 0 ? "Выкл." : days + " дн."), draft.afkHistoryDays)
                .withValues(1, 3, 7, 14, 30, 90, 0).create(width / 2 - 90, 26, 180, 20,
                        Component.literal("Автоочистка"), (button, days) -> { draft.afkHistoryDays = days; changed(); }));
        clear = addRenderableWidget(Button.builder(Component.literal("Очистить историю"), button -> {
            SolitudeModeration.clearAfkHistory();
            refresh();
        }).bounds(width / 2 - 114, height - 26, 128, 20).build());
        rows.clear();
        for (int i = 0; i < Math.max(1, (height - 80) / ROW_HEIGHT); i++) {
            int row = i;
            rows.add(addRenderableWidget(Button.builder(Component.empty(), button ->
                    SolitudeModeration.openModerationChat(minecraft, entries.get(first + row).name()))
                    .bounds(left, 50 + i * ROW_HEIGHT, formWidth, ROW_HEIGHT - 2).build()));
        }
        refresh();
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(width / 2 + 22, height - 26, 92, 20).build());
    }

    @Override
    public void tick() {
        if (!entries.equals(SolitudeModeration.afkHistory())) refresh();
    }

    private void refresh() {
        entries = SolitudeModeration.afkHistory();
        first = Math.clamp(first, 0, Math.max(0, entries.size() - rows.size()));
        clear.active = !entries.isEmpty();
        for (int i = 0; i < rows.size(); i++) {
            Button row = rows.get(i);
            row.visible = first + i < entries.size();
            row.active = row.visible && SolitudeModeration.inGame();
            if (!row.visible) continue;
            var entry = entries.get(first + i);
            String server = entry.server() == null || entry.server().isBlank() ? "—" : entry.server();
            String label = DATE.format(Instant.ofEpochMilli(entry.endedAt())) + "  ·  " + entry.name()
                    + "  ·  " + AfkDetector.duration(entry.seconds()) + "  ·  " + server;
            row.setMessage(Component.literal(label));
            row.setTooltip(tip(label + (row.active ? "\n" + draft.commandFor(entry.name()) : "")));
        }
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (entries.isEmpty()) graphics.centeredText(font, "Завершённых наблюдений пока нет", width / 2, 58, faded(0xAAAAAA));
    }

    @Override
    protected boolean scrollSettings(double x, double y, double horizontal, double vertical) {
        first -= (int) Math.signum(vertical) * 3;
        refresh();
        return true;
    }
}
