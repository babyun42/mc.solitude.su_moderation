package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

final class PenaltyRuleScreen extends ModerationSettingsScreen {
    private final List<PenaltyRule> rules;
    private PenaltyRule current;
    private final Consumer<PenaltyRule> save;
    private Violation trigger;
    private String name, phrases, error;
    private int left;

    PenaltyRuleScreen(Screen parent, ModerationConfig draft, List<PenaltyRule> rules, PenaltyRule original, Consumer<PenaltyRule> save) {
        super(parent, draft, Component.literal(original == null ? "Добавить наказание" : "Изменить наказание"));
        this.rules = rules;
        this.current = original;
        this.save = save;
        trigger = original == null ? Violation.CUSTOM : original.trigger();
        name = original == null ? "" : original.name();
        phrases = original == null ? "" : original.phrases();
    }

    @Override
    protected void initSettings() {
        int w = Math.min(360, width - 16);
        left = (width - w) / 2;
        EditBox title = addTextInput(new EditBox(font, left, 43, w, 20, Component.literal("Название")));
        title.setMaxLength(32);
        title.setValue(name);
        title.setResponder(value -> { name = value; updateRule(); });
        EditBox words = addTextInput(new EditBox(font, left, 112, w, 20, Component.literal("Фразы в чате")));
        words.setMaxLength(512);
        words.setValue(phrases);
        words.setResponder(value -> { phrases = value; updateRule(); });
        words.visible = trigger == Violation.CUSTOM;
        addRenderableWidget(CycleButton.<Violation>builder(value -> Component.literal(value.label), trigger)
                .withValues(Violation.values()).create(left, 70, w, 20, Component.literal("Условие"), (button, value) -> {
                    boolean autoName = name.isBlank() || name.equals(trigger.label);
                    trigger = value;
                    words.visible = trigger == Violation.CUSTOM;
                    if (autoName) title.setValue(value == Violation.CUSTOM ? "" : value.label);
                    updateRule();
                }));
        if (current == null) {
            addRenderableWidget(Button.builder(Component.literal("Далее"), button -> submit())
                    .bounds(width / 2 - 104, height - 26, 100, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Отмена"), button -> onClose())
                    .bounds(width / 2 + 4, height - 26, 100, 20).build());
        } else addRenderableWidget(Button.builder(Component.literal("Готово"), button -> { if (error == null) onClose(); })
                .bounds(width / 2 - 75, height - 26, 150, 20).build());
    }

    private void updateRule() {
        error = null;
        if (current != null) submit();
    }

    private void submit() {
        String label = name.strip();
        if (!new Violation.Penalty(Violation.Action.WARN, "", label).valid()) {
            error = "Введите название, начиная с буквы или цифры";
        } else if (rules.stream().anyMatch(r -> r != current && r.name().equalsIgnoreCase(label))) {
            error = "Это название уже занято";
        } else if (trigger != Violation.CUSTOM && rules.stream().anyMatch(r -> r != current && r.trigger() == trigger)) {
            error = "Для этого условия уже есть наказание";
        } else if (trigger == Violation.CUSTOM && !ChatRules.hasPhrases(phrases)) {
            error = "Укажите хотя бы одну фразу";
        } else {
            PenaltyPlan plan = current == null ? ModerationConfig.defaultPlan(trigger, label) : current.plan();
            current = new PenaltyRule(current == null ? null : current.id(), label, trigger, phrases, plan);
            save.accept(current);
        }
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.text(font, "Название наказания", left, 30, faded(0xFFFFFF));
        if (trigger == Violation.CUSTOM) {
            graphics.text(font, "Слова или фразы через запятую", left, 99, faded(0xFFFFFF));
            graphics.text(font, "Пример: продам аккаунт, покупаю монет*", left, 139, faded(0xBBD8ED));
            graphics.text(font, "Первое совпадение важнее стандартного правила.", left, 153, faded(0xBBD8ED));
        } else {
            graphics.text(font, trigger.automatic() ? "Используется встроенный детектор." : "Ручной выбор через кнопку «По правилам».", left, 102, faded(0xBBD8ED));
            graphics.text(font, trigger.description(), left, 116, faded(0xBBD8ED));
        }
        if (error != null) graphics.centeredText(font, error, width / 2, height - 43, faded(0xFF7777));
    }
}
