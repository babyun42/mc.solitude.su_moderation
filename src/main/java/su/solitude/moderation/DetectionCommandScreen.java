package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class DetectionCommandScreen extends ModerationSettingsScreen {
    private String command;
    private String error;

    DetectionCommandScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Команда по детекту"));
        command = draft.detectionCommand;
    }

    @Override
    protected void initSettings() {
        int w = Math.min(380, width - 16);
        int left = (width - w) / 2;
        EditBox input = addTextInput(new EditBox(font, left, 46, w, 20, Component.literal("Вставка при клике на детект")));
        input.setMaxLength(220);
        input.setValue(command);
        input.setResponder(value -> {
            command = value;
            String next = value.strip();
            if (ModerationConfig.validDetectionCommand(next)) {
                error = null;
                if (!draft.detectionCommand.equals(next)) {
                    draft.detectionCommand = next;
                    changed();
                }
            } else {
                error = "Нужен {nick} или {command}; без переводов строк и §, до 220 символов";
            }
        });
        Button reset = addRenderableWidget(Button.builder(Component.literal("По умолчанию"), button -> {
            command = ModerationConfig.DEFAULT_DETECTION_COMMAND;
            input.setValue(command);
        }).bounds(left, 74, 120, 20).build());
        reset.setTooltip(tip(ModerationConfig.DEFAULT_DETECTION_COMMAND));
        addDoneButton(166);
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.centeredText(font, "Что вставлять в чат при нажатии на детект в чате", width / 2, 31, faded(0xD0D0D0));
        graphics.centeredText(font, "{nick} · {action} · {time} · {reason} · {rule} · {how}", width / 2, 114, faded(0x75D9FF));
        graphics.centeredText(font, "{how} — как избежать нарушения (для варна)", width / 2, 128, faded(0xD0D0D0));
        graphics.centeredText(font, "Ещё: {label} — название правила, {command} — строка команды без /", width / 2, 142, faded(0xD0D0D0));
        if (error != null) graphics.centeredText(font, error, width / 2, 166, faded(0xFF7777));
    }
}
