package su.solitude.moderation;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import su.solitude.moderation.Violation.Action;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** A snapshot of the two server pages. A missing page is different from an empty one. */
record PlayerHistory(List<Entry> penalties, List<Entry> reports) {
    private static final Pattern NAME = Pattern.compile("(?iu)^(Варн|(?:Мут|Бан)(?: по IP)?|Жалоба) #([0-9]+)$");
    private static final Pattern FIELD = Pattern.compile("^[^\\p{L}\\p{N}]*([а-яА-ЯёЁ ]+): *(.*)$");
    private static final Pattern FORMAT = Pattern.compile("(?i)§[0-9a-fk-orx]|[\\p{Cf}\\p{Co}\\uFFFC]");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
    static final String SKIN_WARNING = "Смените скин у вас минута , команда для смены /skin random , и напишите в чат ник запрещенного скина";
    static final String SKIN_BAN = "Запрещенный скин (изображены не приличные органы или символики)";
    private static final Pattern SKIN_POINT = Pattern.compile("^(?:п(?:ункт)?\\.? )?4\\.7(?:[ :)]|[.,] |$).*");

    record Entry(String title, Action action, String status, String reason, String by, String date,
                 String duration, String expires, String server, String player) {
        String details() {
            String info = action == null ? player + " · " + server + " · От: " + by : "Кем: " + by + " · " + duration + " · До: " + expires;
            return title + " · " + status + " · " + date + "\n" + reason + "\n" + info;
        }

        boolean active(LocalDateTime now) {
            LocalDateTime end = time(expires);
            return status.equalsIgnoreCase("Действует") && (end == null || end.isAfter(now));
        }

        boolean verifiedActive(LocalDateTime now) {
            LocalDateTime start = time(date);
            return start != null && !start.isAfter(now) && time(expires) != null && active(now);
        }
    }

    static String clean(String value) {
        return FORMAT.matcher(value).replaceAll("").replaceAll("[\\h\\v]+", " ").strip();
    }

    static List<String> lore(ItemStack item) {
        var lore = item.get(DataComponents.LORE);
        if (lore == null) return List.of();
        return lore.lines().stream().limit(40).flatMap(line -> line.getString().lines())
                .map(PlayerHistory::clean).filter(s -> !s.isEmpty() && s.length() <= 512).toList();
    }

    static List<Entry> read(ChestMenu menu, String name, boolean reports) {
        var entries = new ArrayList<Entry>();
        var seen = new HashSet<String>();
        boolean empty = false;
        // The last row is navigation. Slots after it are the moderator's own inventory.
        for (int i = 0; i < (menu.getRowCount() - 1) * 9; i++) {
            ItemStack item = menu.getSlot(i).getItem();
            if (item.isEmpty()) continue;
            String title = clean(item.getHoverName().getString());
            var lines = lore(item);
            String emptyLabel = "История игрока " + name + " пуста.";
            if (!reports && item.getItem() == Items.STONE && (title.equalsIgnoreCase(emptyLabel)
                    || lines.stream().anyMatch(emptyLabel::equalsIgnoreCase))) {
                empty = true;
                continue;
            }
            var m = NAME.matcher(title);
            if (!m.matches()) return null;
            String type = m.group(1).toLowerCase(Locale.ROOT);
            Action action = type.startsWith("мут") ? Action.MUTE : type.startsWith("бан") ? Action.BAN : type.equals("варн") ? Action.WARN : null;
            if (reports != (action == null)) return null;
            if (item.getItem() != (reports ? Items.BOOK : switch (action) {
                case WARN -> Items.PUFFERFISH;
                case MUTE -> Items.STRUCTURE_VOID;
                case BAN -> Items.BARRIER;
                default -> null;
            })) return null;
            Map<String, String> fields = new HashMap<>();
            for (String line : lines) {
                var f = FIELD.matcher(line);
                if (f.matches() && fields.put(f.group(1).strip().toLowerCase(Locale.ROOT), f.group(2)) != null) return null;
            }
            String player = fields.getOrDefault(reports ? "на игрока" : "игрок", "");
            String nick = reports ? player.replaceFirst("(?iu) *\\((?:онлайн|офф?лайн)\\)$", "") : player;
            if (!nick.equalsIgnoreCase(name) || !fields.containsKey("статус") || !fields.containsKey("причина")) return null;
            if (!seen.add(action + ":" + m.group(2))) continue;
            entries.add(new Entry(title, action, fields.get("статус"), fields.get("причина"),
                    fields.getOrDefault(reports ? "от кого" : "кем", "?"), fields.getOrDefault(reports ? "дата" : "выдано", "?"),
                    fields.getOrDefault("срок", "?"), fields.getOrDefault("истекает", "?"), fields.getOrDefault("сервер", "?"), player));
        }
        if (!reports && empty != entries.isEmpty()) return null;
        entries.sort(Comparator.comparing((Entry e) -> time(e.date), Comparator.nullsLast(Comparator.reverseOrder())));
        return List.copyOf(entries);
    }

    private static LocalDateTime time(String value) {
        try { return LocalDateTime.parse(value, DATE); }
        catch (DateTimeParseException ignored) { return null; }
    }

    String summary(LocalDateTime now) {
        String history = penalties == null ? "История недоступна" : "Активных варнов: " + count(Action.WARN, now)
                + " · В истории мутов: " + count(Action.MUTE, null) + " · Банов: " + count(Action.BAN, null);
        return history + (reports == null ? " · Жалобы недоступны" : " · Открытых жалоб: "
                + reports.stream().filter(e -> e.status.equalsIgnoreCase("Открыта")).count() + " (стр. 1)");
    }

    String activeSummary(LocalDateTime now) {
        return penalties == null ? "История недоступна" : "Активных варнов: " + count(Action.WARN, now)
                + " · Мутов: " + count(Action.MUTE, now) + " · Банов: " + count(Action.BAN, now);
    }

    private long count(Action action, LocalDateTime now) {
        return penalties.stream().filter(e -> e.action == action && (now == null || e.active(now))).count();
    }

    String warning(LocalDateTime now) {
        if (penalties == null) return "";
        boolean ban = count(Action.BAN, now) > 0, mute = count(Action.MUTE, now) > 0;
        return ban && mute ? "Уже действуют бан и мут" : ban ? "Уже действует бан" : mute ? "Уже действует мут" : "";
    }

    private static String normalize(String s) {
        return clean(s).toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[–—-]", " ")
                .replaceAll(" +", " ").replaceFirst("[.!]+$", "").strip();
    }

    boolean skinWarned(LocalDateTime now) {
        if (penalties == null) return false;
        String expected = normalize(SKIN_WARNING).replaceAll("[ ,.!]+", " ");
        for (var entry : penalties) {
            if (entry.action != Action.WARN || !entry.verifiedActive(now)) continue;
            String reason = normalize(entry.reason);
            if (SKIN_POINT.matcher(reason).matches() || reason.replaceAll("[ ,.!]+", " ").equals(expected)) return true;
        }
        return false;
    }

    private static boolean matches(String reason, PenaltyRule rule) {
        Violation kind = rule.trigger();
        String point = kind.point;
        String text = normalize(reason);
        if (text.isEmpty()) return false;
        if (text.matches("[0-9. ]+")) {
            if (!text.equals(point)) return false;
            // Even when other rules are disabled, the server can still use their point.
            for (Violation other : Violation.values()) if (other != kind && point.equals(other.point)) return false;
            return true;
        }
        if (rule.plan().steps().stream().anyMatch(p -> normalize(p.reason()).equals(text))) return true;
        if (kind == Violation.AFK) return rule.plan().steps().stream().anyMatch(p -> p.action() == Action.WARN
                && normalize(kind.draftReason(p)).equals(text));
        if (point.isEmpty()) return false;
        String prefix = normalize(point) + " ";
        String body = text.startsWith(prefix) ? text.substring(prefix.length()) : text;
        String standard = normalize(kind.preset.reason()).substring(prefix.length());
        if (body.equals(standard) || body.equals(normalize(kind.warning(standard))) || body.equals(normalize(kind.label))
                || !kind.instruction.equals(Violation.CUSTOM.instruction) && body.equals(normalize(kind.instruction))) return true;
        for (var step : rule.plan().steps()) {
            String configured = normalize(step.reason());
            if (configured.startsWith(prefix)) configured = configured.substring(prefix.length());
            if (body.equals(configured) || step.action() == Action.WARN && body.equals(normalize(kind.warning(configured)))) return true;
        }
        return switch (kind) {
            case SPAM -> body.matches("(?:спам|флуд|спам ?(?:/|и|или) ?флуд|не спамьте|не флудите)(?: в чате)?");
            case CAPS -> body.matches("(?:капс|капс в чате|не капсите|не пишите капсом)");
            case LOUD -> body.matches("(?:громкий микрофон|сбавьте громкость микрофона|сделайте микрофон тише)");
            case MUSIC -> body.matches("(?:выключите музыку|музыка в войсе|музыка в голосовом чате|воспроизведение музыки в голосовом чате)");
            case RELATIVES -> body.matches("(?:оск(?:орбление|\\.)?|упоминание|не оскорбляйте|не упоминайте|не говорите про) (?:родных|родителей|родственников)");
            case INSULT -> body.matches("оск(?:орбление|\\.)? игрока");
            case CONTACTS -> text.equals(normalize(Violation.CARD_WARNING)) || text.equals(normalize(Violation.CARD_REASON))
                    || body.matches("(?:публикация|передача) (?:контактов|номера телефона|номера (?:банковской )?карты)(?: в (?:общем )?чате)?");
            case CHECK -> body.equals("публичный вызов на проверку");
            default -> false;
        };
    }

    int step(PenaltyRule rule, List<PenaltyRule> rules, LocalDateTime now) {
        if (penalties == null || rule.plan().steps().size() < 2) return 0;
        var plan = rule.plan();
        int step = 0;
        for (var entry : penalties.reversed()) {
            LocalDateTime issued = time(entry.date);
            if (issued == null || issued.isAfter(now) || !issued.isAfter(now.minusHours(plan.hours()))
                    || !matches(entry.reason, rule) || rules.stream().anyMatch(other -> !other.id().equals(rule.id()) && matches(entry.reason, other))) continue;
            if (!entry.verifiedActive(now)) {
                if (entry.action != Action.WARN && entry.status.equalsIgnoreCase("Истекло") && !plan.repeatLast()) step = 0;
                continue;
            }
            if (entry.action == plan.steps().get(step).action()) {
                if (++step == plan.steps().size()) step = plan.repeatLast() ? step - 1 : 0;
            } else if (entry.action != Action.WARN) step = 0;
        }
        return step;
    }
}
