package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import su.solitude.moderation.Violation.Penalty;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

final class PenaltySettingsScreen extends ModerationSettingsScreen {
    private final List<PenaltyRule> rules;
    private int first, visible, left, w;

    PenaltySettingsScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Наказание"));
        rules = new ArrayList<>(draft.rules);
    }

    @Override
    protected void initSettings() {
        w = Math.min(430, width - 16);
        left = (width - w) / 2;
        addRenderableWidget(CycleButton.onOffBuilder(draft.proposalsEnabled).create(width / 2 - 100, 24, 200, 20,
                Component.literal("Предлагать наказания"), (button, value) -> { draft.proposalsEnabled = value; changed(); }))
                .setTooltip(tip("Без таймера. При выходе с сервера оставшиеся предложения отклоняются."));
        int pending = SolitudeModeration.pendingCount();
        var review = button("Ожидают решения: " + pending, width / 2 - 143, height - 26, 180, SolitudeModeration::showPending);
        review.active = pending > 0 && SolitudeModeration.gameActive();
        review.setTooltip(tip("Снова показать открытые предложения этого режима в чате."));
        visible = Math.max(1, (height - 114) / 22);
        first = Math.clamp(first, 0, Math.max(0, rules.size() - visible));
        for (int i = first; i < Math.min(first + visible, rules.size()); i++) {
            int index = i, y = 61 + (i - first) * 22;
            PenaltyRule rule = rules.get(i);
            PenaltyPlan plan = rule.plan();
            int column = w / 3;
            Violation kind = rule.trigger();
            button(rule.name(), left, y, column - 3, () -> edit(index)).setTooltip(tip(
                    "Изменить: " + rule.name() + "\n" + (kind.automatic() ? "Детектор: " : "Вручную: ") + kind.label
                            + (rule.phrases().isEmpty() ? "\n" + kind.description() : ": " + rule.phrases())));
            String label = !plan.enabled() ? "Выкл." : plan.steps().isEmpty() ? "+ Добавить" : plan.steps().stream()
                    .map(Penalty::label).collect(Collectors.joining(" → "));
            String hint = plan.steps().stream().map(p -> p.label() + " · " + p.reason()).collect(Collectors.joining("\n"));
            button(label, left + column, y, w - column - 64, () -> chain(index, rule))
                    .setTooltip(tip(hint.isEmpty() ? "Настроить цепочку" : hint));
            button("Удалить", left + w - 61, y, 61, () -> {
                rules.remove(index);
                updateRules();
                rebuildWidgets();
            }).setTooltip(tip("Удалить наказание «" + rule.name() + "» вместе с цепочкой"));
        }
        int addWidth = Math.min(150, w - 208);
        String addLabel = addWidth < 126 ? "+ Добавить" : "+ Добавить наказание";
        button(addLabel, left, height - 52, addWidth, () -> edit(rules.size())).active = rules.size() < PenaltyRule.LIMIT;
        button("По правилам", left + addWidth + 4, height - 52, 92,
                () -> minecraft.gui.setScreen(new RuleBookScreen(this, draft)))
                .setTooltip(tip("Найти пункт правил и предложить наказание для игрока по нику."));
        if (rules.size() > visible) {
            button("<", left + w - 106, height - 52, 22, () -> scroll(-visible)).active = first > 0;
            button(">", left + w - 22, height - 52, 22, () -> scroll(visible)).active = first + visible < rules.size();
        }
        button("Готово", width / 2 + 43, height - 26, 100, this::onClose);
    }

    private void updateRules() {
        draft.rules = List.copyOf(rules);
        changed();
    }

    private Button button(String text, int x, int y, int width, Runnable click) {
        if (!styledControls() && font.width(text) > width - 8) text = font.plainSubstrByWidth(text, width - 16) + "…";
        return addRenderableWidget(Button.builder(Component.literal(text), button -> click.run()).bounds(x, y, width, 20).build());
    }

    private void edit(int index) {
        PenaltyRule original = index == rules.size() ? null : rules.get(index);
        minecraft.gui.setScreen(new PenaltyRuleScreen(this, draft, rules, original, rule -> {
            if (original == null) chain(index, rule);
            else {
                rules.set(index, rule);
                updateRules();
            }
        }));
    }

    private void chain(int index, PenaltyRule rule) {
        minecraft.gui.setScreen(new PenaltyPlanScreen(this, draft, rule, plan -> {
            if (index == rules.size()) {
                rules.add(rule.withPlan(plan));
                first = Math.max(0, rules.size() - visible);
            } else rules.set(index, rule.withPlan(plan));
            updateRules();
        }));
    }

    private void scroll(int delta) {
        int next = Math.clamp(first + delta, 0, Math.max(0, rules.size() - visible));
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
        graphics.centeredText(font, "Изменить правило", left + w / 6, 49, faded(0xBBD8ED));
        graphics.centeredText(font, "Цепочка мер", left + 2 * w / 3 - 32, 49, faded(0xBBD8ED));
        if (rules.isEmpty()) graphics.centeredText(font, "Нет наказаний", width / 2, 104, faded(0xBBD8ED));
        if (rules.size() > visible) graphics.centeredText(font, (first + 1) + "–" + (first + visible) + "/" + rules.size(),
                left + w - 53, height - 46, faded(0xFFFFFF));
    }
}
