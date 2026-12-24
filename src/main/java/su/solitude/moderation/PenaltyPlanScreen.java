package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import su.solitude.moderation.Violation.Penalty;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class PenaltyPlanScreen extends ModerationSettingsScreen {
    private final PenaltyRule rule;
    private final Consumer<PenaltyPlan> save;
    private final boolean creating;
    private final List<Penalty> steps = new ArrayList<>();
    private boolean enabled, repeatLast;
    private int hours, first, visible;

    PenaltyPlanScreen(Screen parent, ModerationConfig draft, PenaltyRule rule, Consumer<PenaltyPlan> save) {
        super(parent, draft, Component.literal("Наказание · " + rule.name()));
        this.rule = rule;
        this.save = save;
        creating = !draft.rules.contains(rule);
        load(rule.plan());
    }

    private void load(PenaltyPlan plan) {
        enabled = plan.enabled();
        hours = plan.hours();
        repeatLast = plan.repeatLast();
        steps.clear();
        steps.addAll(plan.steps());
        first = 0;
    }

    @Override
    protected void initSettings() {
        int w = Math.min(390, width - 16), left = (width - w) / 2;
        addRenderableWidget(CycleButton.onOffBuilder(enabled).create(left, 25, w / 2 - 2, 20,
                Component.literal("Предлагать"), (button, value) -> { enabled = value; updatePlan(); }));
        addRenderableWidget(CycleButton.<Integer>builder(h -> Component.literal(h < 24 ? h + " ч" : h / 24 + " дн."), hours)
                .withValues(PenaltyPlan.HOURS).create(left + w / 2 + 2, 25, w / 2 - 2, 20,
                        Component.literal("Период"), (button, value) -> { hours = value; updatePlan(); }))
                .setTooltip(tip("Учитывать только отправленные меры за этот период для каждого игрока отдельно."));
        addRenderableWidget(CycleButton.<Boolean>builder(repeat -> Component.literal(repeat ? "Повторять последний шаг" : "Начать сначала"), repeatLast)
                .withValues(false, true).create(left, 49, w, 20, Component.literal("После цепочки"), (button, value) -> { repeatLast = value; updatePlan(); }));

        visible = Math.max(1, (height - 139) / 22);
        first = Math.clamp(first, 0, Math.max(0, steps.size() - visible));
        for (int i = first; i < Math.min(first + visible, steps.size()); i++) {
            int index = i, y = 76 + (i - first) * 22;
            Penalty step = steps.get(i);
            String text = (i + 1) + ". " + step.label() + (rule.trigger() == Violation.AFK ? " · AFK " + step.minutes() + " мин" : "") + " · " + step.reason();
            int row = w - 116;
            if (!styledControls() && font.width(text) > row - 10) text = font.plainSubstrByWidth(text, row - 19) + "…";
            button(text, left, y, row, () -> edit(index)).setTooltip(tip(
                    "Изменить шаг " + (index + 1) + "\n/" + step.command("Ник")));
            button("↑", left + row + 3, y, 22, () -> move(index, -1)).active = i > 0;
            button("↓", left + row + 28, y, 22, () -> move(index, 1)).active = i + 1 < steps.size();
            button("Удалить", left + row + 53, y, 63, () -> {
                steps.remove(index);
                updatePlan();
                rebuildWidgets();
            });
        }
        button("+ Добавить", left, height - 54, 95, () -> edit(steps.size())).active = steps.size() < PenaltyPlan.LIMIT;
        button("По умолчанию", left + 99, height - 54, 104, () -> {
            load(ModerationConfig.defaultPlan(rule.trigger(), rule.name()));
            updatePlan();
            rebuildWidgets();
        }).setTooltip(tip("Вернуть стандартные меры для этого нарушения."));
        if (steps.size() > visible) {
            button("<", left + w - 92, height - 54, 22, () -> scroll(-visible)).active = first > 0;
            button(">", left + w - 22, height - 54, 22, () -> scroll(visible)).active = first + visible < steps.size();
        }
        if (creating) {
            button("Готово", width / 2 - 104, height - 26, 100, () -> {
                save.accept(new PenaltyPlan(enabled, hours, repeatLast, steps));
                onClose();
            });
            button("Отмена", width / 2 + 4, height - 26, 100, this::onClose);
        } else addDoneButton();
    }

    private void updatePlan() {
        if (!creating) save.accept(new PenaltyPlan(enabled, hours, repeatLast, steps));
    }

    private Button button(String text, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(text), button -> click.run()).bounds(x, y, w, 20).build());
    }

    private void edit(int index) {
        boolean add = index == steps.size();
        Penalty initial = add ? ModerationConfig.defaultPlan(rule.trigger(), rule.name()).steps().getLast() : steps.get(index);
        minecraft.gui.setScreen(new PenaltyStepScreen(this, draft, rule, index, initial, add, step -> {
            if (add) {
                steps.add(step);
                first = Math.max(0, steps.size() - visible);
            } else steps.set(index, step);
            updatePlan();
        }));
    }

    private void move(int index, int delta) {
        int next = index + delta;
        Collections.swap(steps, index, next);
        updatePlan();
        if (next < first || next >= first + visible) first += delta;
        rebuildWidgets();
    }

    private void scroll(int delta) {
        int next = Math.clamp(first + delta, 0, Math.max(0, steps.size() - visible));
        if (next != first) {
            first = next;
            rebuildWidgets();
        }
    }

    @Override
    protected boolean scrollSettings(double x, double y, double horizontal, double vertical) {
        scroll(-(int) Math.signum(vertical));
        return true;
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (steps.isEmpty()) graphics.centeredText(font, "Нет шагов — наказание не предлагается", width / 2, 88, faded(0xBBD8ED));
        if (steps.size() > visible) graphics.centeredText(font, (first + 1) + "–" + (first + visible),
                (width + Math.min(390, width - 16)) / 2 - 46, height - 48, faded(0xFFFFFF));
    }
}
