package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import su.solitude.moderation.Violation.Action;
import su.solitude.moderation.Violation.Penalty;

import java.util.Locale;
import java.util.function.Consumer;

final class PenaltyStepScreen extends ModerationSettingsScreen {
    private final Consumer<Penalty> save;
    private final boolean adding;
    private final Violation kind;
    private final String baseReason;
    private Action action;
    private String duration, reason, minutes;
    private EditBox reasonInput;
    private int left, w;

    PenaltyStepScreen(Screen parent, ModerationConfig draft, PenaltyRule rule, int index, Penalty step, boolean adding, Consumer<Penalty> save) {
        super(parent, draft, Component.literal(rule.name() + " · Шаг " + (index + 1)));
        this.save = save;
        this.adding = adding;
        kind = rule.trigger();
        baseReason = kind == Violation.CUSTOM ? rule.name() : kind.preset.reason();
        action = step.action();
        duration = action == Action.WARN ? rule.trigger().preset.duration() : step.duration();
        reason = step.reason();
        minutes = Integer.toString(step.minutes());
    }

    @Override
    protected void initSettings() {
        w = Math.min(360, width - 16);
        left = (width - w) / 2;
        EditBox time = addTextInput(new EditBox(font, left + w - 80, 46, 80, 20, Component.literal("Срок")));
        time.setMaxLength(6);
        time.setValue(duration);
        time.setResponder(value -> { duration = value.toLowerCase(Locale.ROOT); updateStep(); });
        time.active = action != Action.WARN;
        if (kind == Violation.AFK) {
            var wait = addTextInput(new EditBox(font, left + w - 80, 130, 80, 20, Component.literal("Минут AFK до предложения")));
            wait.setMaxLength(4);
            wait.setValue(minutes);
            wait.setTooltip(tip("1–1440 минут AFK подряд. Следующий шаг отсчитывается после отправки предыдущей меры. Таймер HUD задаётся отдельно."));
            wait.setResponder(value -> {
                boolean standard = defaultReason();
                minutes = value;
                wait.setTextColor(validMinutes() ? 0xFFE0E0E0 : 0xFFFF7777);
                if (validMinutes() && standard) useDefaultReason();
                updateStep();
            });
        }
        EditBox input = addTextInput(new EditBox(font, left, 103, w, 20, Component.literal("Причина")));
        reasonInput = input;
        input.setMaxLength(160);
        input.setValue(reason);
        input.setResponder(value -> { reason = value; updateStep(); });
        addRenderableWidget(CycleButton.<Action>builder(value -> Component.literal(value.label), action)
                .withValues(Action.WARN, Action.MUTE, Action.BAN).create(left, 46, w - 88, 20,
                        Component.literal("Мера"), (button, value) -> {
                             action = value;
                             time.active = action != Action.WARN;
                             if (kind.preset.action() != Action.WARN && defaultReason()) useDefaultReason();
                             updateStep();
                        }));
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> {
            Penalty step = current();
            if (!step.valid() || !validMinutes()) return;
            if (adding) save.accept(step);
            onClose();
        }).bounds(width / 2 - (adding ? 104 : 50), height - 26, 100, 20).build());
        if (adding) addRenderableWidget(Button.builder(Component.literal("Отмена"), button -> onClose())
                .bounds(width / 2 + 4, height - 26, 100, 20).build());
    }

    private void updateStep() {
        Penalty step = current();
        if (!adding && step.valid() && validMinutes()) save.accept(step);
    }

    private boolean validMinutes() {
        return kind != Violation.AFK || minutes.matches("[1-9][0-9]{0,3}") && Integer.parseInt(minutes) <= 1440;
    }

    private boolean defaultReason() {
        String suffix = ". " + kind.instruction;
        String base = reason.endsWith(suffix) ? reason.substring(0, reason.length() - suffix.length()) : reason;
        return base.equals(baseReason) || kind == Violation.AFK && base.matches("AFK более [0-9]{1,4} мин");
    }

    private void useDefaultReason() {
        String text = kind == Violation.AFK ? current().afkEvidence() : baseReason;
        reasonInput.setValue(action == Action.WARN ? kind.warning(text) : text);
    }

    private Penalty current() {
        return new Penalty(action, action == Action.WARN ? "" : duration, reason.strip(),
                kind == Violation.AFK && validMinutes() ? Integer.valueOf(minutes) : null);
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.text(font, "Тип наказания", left, 32, faded(0xFFFFFF));
        graphics.text(font, "Срок", left + w - 80, 32, faded(0xFFFFFF));
        graphics.text(font, action == Action.WARN ? "Варн выдаётся без срока" : kind.range.isEmpty() ? "Срок: 1s — секунды, 30m — минуты, 6h — часы, 21d — дни"
                        : "Пункт " + kind.point + ": " + kind.range + " · m — мин., h — ч., d — дни",
                left, 72, faded(0xBBD8ED));
        graphics.text(font, "Причина", left, 90, faded(0xFFFFFF));
        boolean afk = kind == Violation.AFK;
        if (afk) graphics.text(font, "Минут AFK до предложения", left, 136, faded(0xFFFFFF));
        int preview = afk ? 157 : 135;
        Penalty step = current();
        if (!validMinutes()) graphics.text(font, "Укажите от 1 до 1440 минут", left, preview, faded(0xFF7777));
        else if (step.valid()) {
            graphics.text(font, "Пример команды", left, preview, faded(0xBBD8ED));
            int y = preview + 14;
            for (var line : font.split(Component.literal("/" + step.command("Ник")), w)) {
                if (y > height - 39) break;
                graphics.text(font, line, left, y, faded(0xFFFFFF));
                y += 11;
            }
        } else graphics.text(font, "Проверьте срок и текст причины", left, preview, faded(0xFF7777));
    }
}
