package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class GeneralSettingsScreen extends ModerationSettingsScreen {
    private String command;
    private String toggle;
    private String error;
    private boolean reset;

    GeneralSettingsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Настройки мода"));
        command = draft.playerCommand;
        toggle = draft.toggleCommand;
    }

    @Override
    protected void initSettings() {
        int w = Math.min(290, width - 16);
        int left = (width - w) / 2;
        EditBox input = addTextInput(new EditBox(font, left, 46, w, 20, Component.literal("Команда по нику")));
        input.setMaxLength(100);
        input.setValue(command);
        input.setResponder(value -> { command = value; updateCommands(); });
        EditBox shortcut = addTextInput(new EditBox(font, left, 104, w, 20, Component.literal("Вкл. / выкл. мода")));
        shortcut.setMaxLength(33);
        shortcut.setValue(toggle);
        shortcut.setResponder(value -> { toggle = value; updateCommands(); });
        shortcut.setTooltip(tip("Локальная команда без аргументов. Клавиша меняется в управлении Minecraft."));
        addRenderableWidget(CycleButton.onOffBuilder(draft.learningEnabled).create(left, 132, w, 20, Component.literal("Обучение по решениям"),
                (button, value) -> { draft.learningEnabled = value; changed(); })).setTooltip(tip(
                        "Учитывает подтверждения, правки и отказы. Через 30 секунд и 3 минуты сверяет повторы и наказания по ответам сервера. Данные хранятся на этом компьютере."));
        var clear = addRenderableWidget(Button.builder(Component.literal("Сбросить обучение"), button -> {
            draft.resetLearning = reset = true;
            changed();
            autosave(true);
            button.active = false;
            button.setMessage(Component.literal("Обучение сброшено"));
        }).bounds(left, 156, w, 20).build());
        clear.active = !reset;
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> {
            if (error == null) onClose();
        }).bounds(width / 2 - 75, Math.min(height - 26, 202), 150, 20).build());
    }

    private void updateCommands() {
        String template = command.strip().replaceAll(" +", " ");
        if (!template.contains("{nick}")) template += " {nick}";
        String alias = toggle.strip();
        if (!alias.startsWith("/")) alias = "/" + alias;
        error = null;
        if (!ModerationConfig.validToggleCommand(alias)) error = "Команда без пробелов, например /STtoggle";
        else if (!alias.equals(draft.toggleCommand)) {
            draft.toggleCommand = alias;
            changed();
        }
        if (!ModerationConfig.validPlayerCommand(template)) error = "Пример: /mod {nick}";
        else if (!template.equals(draft.playerCommand)) {
            draft.playerCommand = template;
            changed();
        }
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.centeredText(font, "Команда по клику на ник в чате, HUD и истории", width / 2, 31, faded(0xD0D0D0));
        graphics.centeredText(font, "{nick} — ник игрока. Например: /spec {nick}", width / 2, 72, faded(0x75D9FF));
        graphics.centeredText(font, "Команда вкл. / выкл. мода · Клавиша: " + SolitudeModeration.toggleKeyName(),
                width / 2, 90, faded(0xD0D0D0));
        graphics.centeredText(font, error == null ? "Сброс обучения не удаляет варны." : error,
                width / 2, 184, faded(error == null ? 0xD0D0D0 : 0xFF7777));
    }
}
