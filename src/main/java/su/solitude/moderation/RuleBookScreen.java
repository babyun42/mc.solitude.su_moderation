package su.solitude.moderation;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class RuleBookScreen extends SearchListScreen<RuleBookScreen.Entry> {
    record Entry(String point, String name, String sanction, String description, PenaltyRule rule) {
        int order() {
            int n = 0;
            String[] parts = point.split(" ")[0].split("\\.");
            for (int i = 0; i < 3; i++) n = n * 100 + (parts.length > i ? Integer.parseInt(parts[i]) : 0);
            return n;
        }
    }

    private String nick = "", message = "Введите ник и выберите пункт. Отправка — только после подтверждения.";

    RuleBookScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, "Наказание по правилам · поиск по пункту или причине");
    }

    @Override protected List<Entry> entries() {
        var result = new ArrayList<Entry>();
        for (var rule : draft.rules) {
            Violation kind = rule.trigger();
            if (kind.point.isEmpty()) continue;
            String warnings = switch (kind.warnings) { case 1 -> "Варн / "; case 2 -> "2 варна / "; default -> ""; };
            String sanction = warnings + kind.preset.action().label + " " + kind.range;
            var hint = new StringBuilder(kind.preset.reason()).append("\nПо правилам: ").append(sanction);
            if (rule.enabled()) for (var step : rule.plan().steps()) hint.append("\n").append(step.label()).append(": ").append(step.reason());
            else hint.append("\nЦепочка отключена");
            result.add(new Entry(kind.point, rule.name(), sanction, hint.toString(), rule));
        }
        // The rules give no numeric term. Keep these out of the automatic command path.
        result.add(new Entry("2.1", "Недопустимый ник или титул", "Бан навсегда", "Нарушение требований к никнейму или титулу", null));
        result.add(new Entry("5.6", "Удаление файлов", "Бан по усмотрению", "Удаление файлов или очистка корзины во время проверки", null));
        result.add(new Entry("6.1", "Махинации с оплатами", "Бан без возврата", "Махинации с оплатами или введение администрации в заблуждение", null));
        result.sort(Comparator.comparingInt(Entry::order));
        return result;
    }

    @Override protected void header() {
        var input = addTextInput(new EditBox(font, left, 24, w, 20, Component.literal("Ник игрока")));
        input.setHint(inputHint("Ник игрока"));
        input.setMaxLength(16);
        input.setValue(nick);
        input.setResponder(value -> nick = value.strip());
    }

    @Override protected String status() { return message; }
    @Override protected String label(Entry item) { return item.point + " · " + item.name + " · " + item.sanction; }
    @Override protected String hint(Entry item) {
        return label(item) + "\n" + item.description + (item.rule == null ? "\nСкопировать причину для ручной выдачи" : "");
    }

    @Override protected void select(Entry item) {
        if (item.rule == null) {
            minecraft.keyboardHandler.setClipboard(item.point + " — " + item.description);
            message = "Причина скопирована. " + item.sanction + " — оформите вручную.";
        } else if (!SolitudeModeration.inGame()) message = "Предложения доступны только в игровом режиме Solitude.";
        else if (!item.rule.enabled()) message = "Включите цепочку этого правила в настройках наказаний.";
        else if (!SolitudeModeration.validUsername(nick)) message = "Укажите ник игрока.";
        else if (draft.isStaff(nick)) message = "Игрок в списке персонала. Предложение отключено.";
        else if (!SolitudeModeration.suggest(nick, item.rule)) message = "Проверьте ник, присутствие игрока и открытые предложения.";
    }
}
