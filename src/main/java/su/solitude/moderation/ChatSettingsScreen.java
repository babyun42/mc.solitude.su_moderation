package su.solitude.moderation;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

final class ChatSettingsScreen extends ModerationSettingsScreen {
    ChatSettingsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Мод чата"));
    }

    @Override
    protected void initSettings() {
        int formWidth = Math.min(320, width - 16);
        int left = (width - formWidth) / 2;
        int column = (formWidth - 8) / 2;
        int right = left + column + 8;
        addRenderableWidget(CycleButton.onOffBuilder(draft.chatEnabled).create(left, 31, formWidth, 20,
                Component.literal("Красный чат"), (button, value) -> { draft.chatEnabled = value; changed(); }))
                .setTooltip(tip("Обычные упоминания родных не подсвечиваются. Для пункта 3.4 учитываются реплики автора за 20 секунд и общий чат за минуту. Нажмите «Контекст» в предложении, чтобы увидеть переписку."));
        Button detection = addRenderableWidget(Button.builder(Component.literal("Команда по детекту"),
                button -> minecraft.gui.setScreen(new DetectionCommandScreen(this, draft)))
                .bounds(left, 79, formWidth, 20).build());
        detection.setTooltip(tip("Что вставлять в чат при нажатии на детект: " + draft.detectionCommand));
        addDictionaryButton("Родственники", draft.relatives, value -> draft.relatives = value, left, 103, column);
        addDictionaryButton("Оскорбления", draft.insults, value -> draft.insults = value, right, 103, column);
        addDictionaryButton("Готовые фразы", draft.phrases, value -> draft.phrases = value, left, 127, formWidth);
        addRenderableWidget(CycleButton.onOffBuilder(draft.spamEnabled).create(left, 151, column, 20,
                Component.literal("Спам"), (button, value) -> { draft.spamEnabled = value; changed(); }))
                .setTooltip(tip("В том числе 3 сообщения об одном канале Twitch подряд за 10 минут. Обычная реплика автора прерывает серию."));
        addRenderableWidget(CycleButton.onOffBuilder(draft.adsEnabled).create(right, 151, column, 20,
                Component.literal("Реклама"), (button, value) -> { draft.adsEnabled = value; changed(); }));
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(width / 2 - 50, Math.min(height - 26, 195), 100, 20).build());
    }

    private void addDictionaryButton(String name, String text, Consumer<String> onSave, int x, int y, int buttonWidth) {
        Component label = Component.literal(name);
        String hint = name.equals("Оскорбления") ? "Для войса: рядом с родством. По одному правилу на строку, * — любое окончание."
                : "По одному правилу на строку. * в конце — любое окончание.";
        addRenderableWidget(Button.builder(label, button -> minecraft.gui.setScreen(new DictionaryScreen(this, draft,
                label, hint, text, onSave)))
                .bounds(x, y, buttonWidth, 20).build());
    }
}
