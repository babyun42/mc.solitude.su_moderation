package su.solitude.moderation;

import java.util.regex.Pattern;

enum Violation {
    SPAM("Спам / флуд", "3.1", Action.MUTE, "1h", "1–24 ч", "Спам или флуд в чате", "Не повторяйте сообщения и не засоряйте чат."),
    AFK("AFK", "", Action.BAN, "1s", "", "AFK более 15 минут", "Не оставайтесь в AFK для накрутки часов."),
    ADVERTISING("Реклама", "3.2", Action.MUTE, "24h", "24–240 ч", "Реклама стороннего ресурса", "Не рекламируйте ресурсы, не связанные с проектом."),
    RELATIVES("Оск. родных", "3.4", Action.MUTE, "6h", "6–48 ч", "Оскорбление родственников", "Не упоминайте родных в негативном или саркастическом ключе."),
    LOUD("Громкий звук", "3.1", Action.MUTE, "1h", "1–24 ч", "Громкие звуки в голосовом чате", "Убавьте громкость и не мешайте другим игрокам."),
    MUSIC("Музыка?", "3.1", Action.MUTE, "1h", "1–24 ч", "Мешающие звуки саундпада в голосовом чате", "Не включайте мешающие звуки в войсе."),
    ADMISSION("Признание в читах", "3.10", Action.BAN, "21d", "21 день", "Признание в использовании читов", "Не используйте запрещённое ПО."),
    CAPS("Капс", "3.1", Action.MUTE, "1h", "1–24 ч", "Капс от трёх сообщений", "Не пишите сообщения заглавными буквами."),
    INSULT("Оскорбление игрока", "3.1", Action.MUTE, "1h", "1–24 ч", "Оскорбление или унижение игрока", "Не оскорбляйте и не унижайте игроков."),
    CHECK("Вызов на проверку", "3.7", Action.MUTE, "6h", "6–24 ч", "Публичный вызов на проверку читов", "Не вызывайте игроков на проверку публично.", 1),
    CONTACTS("Контакты в чате", "3.8", Action.MUTE, "1h", "1–12 ч", "Публикация контактов в общем чате", "Передавайте контакты только в личных сообщениях.", 1),
    TOPIC("Не по теме чата", "3.3 + 3.9", Action.MUTE, "1h", "1–12 ч", "Сообщение не по теме чата", "Используйте тематический чат только по назначению.", 1),
    RACISM("Расизм", "3.5", Action.MUTE, "12h", "12–72 ч", "Расизм или разжигание межнационального конфликта", "Не разжигайте межнациональные конфликты."),
    BYPASS("Обход мута", "3.6", Action.BAN, "1d", "1–3 дн.", "Обход блокировки чата", "Не обходите мут через таблички, других игроков или иным способом.", 2),
    REQUESTS("Навязчивые просьбы", "3.11", Action.MUTE, "1h", "1–12 ч", "Навязчивые просьбы к администрации", "Не выпрашивайте ресурсы или помощь вне поддержки.", 1),
    THIRD_PARTY("Чужой аккаунт", "2.2", "30d", "30–90 дн.", "Использование аккаунта третьими лицами"),
    OWNER("Ответственность владельца", "2.3", "30d", "30–90 дн.", "Нарушение под учётной записью владельца"),
    TRANSFER("Передача аккаунта", "2.4", "30d", "30–90 дн.", "Продажа или передача аккаунтов или привилегий"),
    ACCOUNTS("Лимит аккаунтов", "2.6", "7d", "7–30 дн.", "Превышение лимита аккаунтов для фарма наград или в Королевской битве"),
    BUGS("Использование багов", "4.1", "30d", "30–120 дн.", "Использование багов и недоработок сервера"),
    FRAUD("Мошенничество", "4.1", "30d", "30–120 дн.", "Мошенничество или обман администрации"),
    TRADE("Торговля за деньги", "4.1", "30d", "30–120 дн.", "Торговля игровыми ценностями за реальные деньги"),
    CHEATS("Запрещённое ПО", "4.2.1", "20d", "20–90 дн.", "Использование запрещённого ПО, читов или скриптов"),
    STORAGE("Хранение читов", "4.2.2", "10d", "10 дней", "Хранение читов, сторонних программ или скриптов"),
    GHOST("Хранение Ghost", "4.2.3", "10d", "10 дней", "Хранение Ghost-клиента"),
    ASSIST("Помощь нарушителям", "4.3", "14d", "14–60 дн.", "Помощь нарушителям, сокрытие их действий или игра с ними в команде"),
    BAN_EVASION("Обход банов", "4.4", "30d", "30–120 дн.", "Неоднократные блокировки и их обход"),
    LAG("Намеренные лаги", "4.5", "30d", "30–120 дн.", "Намеренное нарушение работы сервера"),
    IMPERSONATION("Лжеадминистрация", "4.6", Action.BAN, "60d", "до 60 дн.", "Имитация администрации", "Не выдавайте себя за администрацию в нике, префиксе или чате.", 1),
    SYMBOLS("Объекты и скины", "4.7", Action.BAN, "7d", "до 7 дн.", "Неприемлемый объект или символика", "Уберите запрещённый рисунок со скина или постройки.", 1),
    INCITEMENT("Подстрекательство", "4.8", Action.BAN, "14d", "до 14 дн.", "Подстрекательство к нарушениям в видео", "Не призывайте игроков нарушать правила.", 1),
    TEAM("Тим+", "4.9", "7d", "до 7 дн.", "Превышение разрешённого на режиме размера команды"),
    FARM("Фарм топа", "4.10", "7d", "до 7 дн.", "Фарм наград или мест в топе с другом или фейковым аккаунтом"),
    DAMAGE("Вред до PvP", "4.11", "7d", "до 7 дн.", "Вред игрокам до начала PvP или намеренное покушение на союзника"),
    COORDS("Выдача координат", "4.12", "7d", "до 7 дн.", "Передача чужих координат в режиме наблюдателя"),
    GRIEF("Гриф на одном блоке", "4.13", "60d", "до 60 дн.", "Гриферство на режиме Один блок"),
    STALL("Затягивание PvP", "4.14", Action.BAN, "14d", "до 14 дн.", "Задержка игры во время PvP вне Анархии", "Не затягивайте бой на этом режиме.", 1),
    REFUSAL("Требования проверки", "5.1", "90d", "до 90 дн.", "Невыполнение требований проверяющего при проверке на читы"),
    QUIT("Выход с проверки", "5.7", "30d", "от 30 дн.", "Выход из игры до окончания проверки"),
    CUSTOM("Свои фразы в чате", "", Action.MUTE, "1h", "", "Нарушение в чате", "Не повторяйте это нарушение.", 2);

    final String label;
    final Penalty preset;
    final String point, range, instruction;
    final int warnings;
    static final String CARD_REASON = "3.8 — Публикация номера банковской карты в общем чате";
    static final String CARD_INSTRUCTION = "Не публикуйте личные данные в общем чате.";
    static final String CARD_WARNING = CARD_REASON + ". " + CARD_INSTRUCTION;

    Violation(String label, String point, String duration, String range, String reason) {
        this(label, point, Action.BAN, duration, range, reason, "Не повторяйте это нарушение.");
    }

    Violation(String label, String point, Action action, String duration, String range, String reason, String instruction) {
        this(label, point, action, duration, range, reason, instruction, 0);
    }

    Violation(String label, String point, Action action, String duration, String range, String reason, String instruction, int warnings) {
        this.label = label;
        this.point = point;
        this.range = range;
        this.instruction = instruction;
        this.warnings = warnings;
        String text = point.isEmpty() ? reason : point + " — " + reason;
        preset = new Penalty(action, duration, action == Action.WARN ? warning(text) : text);
    }

    boolean automatic() {
        return switch (this) {
            case AFK, SPAM, ADVERTISING, RELATIVES, LOUD, MUSIC, ADMISSION, CAPS, INSULT, CHECK, CONTACTS, CUSTOM -> true;
            default -> false;
        };
    }

    String description() {
        if (this == AFK) return "Время непрерывного AFK задаётся в каждом шаге.";
        if (this == CONTACTS) return "Пункт 3.8 · Контакты и номера карт в общем чате";
        return "Пункт " + point + " · " + range;
    }

    String warning(String reason) {
        return reason + ". " + instruction;
    }

    String draftReason(Penalty penalty) {
        String text = penalty.reason().strip();
        if (this == CONTACTS && text.equals(CARD_WARNING)) return text;
        if (penalty.action() != Action.WARN) {
            if (text.endsWith(". " + instruction)) text = text.substring(0, text.length() - instruction.length() - 2);
            if (text.equalsIgnoreCase(instruction) || text.equals(point)) return preset.reason();
            return text;
        }
        // A moderator may already have supplied an instruction in the warning step.
        if (text.contains(instruction) || text.matches("(?iu)^(?:[0-9.]+ *[—–:-]? *)?(?:не |[а-яё]+те ).*")) return text;
        return text.equals(point) ? instruction : warning(text);
    }

    enum Action {
        MUTE("Мут", "mute"), BAN("Бан", "ban"), WARN("Варн", "warn"), OFF("Выкл.", "");

        final String label;
        final String command;

        Action(String label, String command) {
            this.label = label;
            this.command = command;
        }
    }

    record Penalty(Action action, String duration, String reason, Integer afkMinutes) {
        Penalty(Action action, String duration, String reason) { this(action, duration, reason, null); }

        Penalty {
            if (afkMinutes != null && (afkMinutes < 1 || afkMinutes > 1440)) afkMinutes = null;
        }

        int minutes() { return afkMinutes == null ? 15 : afkMinutes; }
        String afkEvidence() { return minutes() == 15 ? AFK.preset.reason() : "AFK более " + minutes() + " мин"; }
        private static final Pattern DURATION = Pattern.compile("[1-9][0-9]{0,4}[smhd]");
        private static final Pattern REASON = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} .,!?:()_+/—–-]{0,159}");

        boolean valid() {
            return action != null && (action == Action.WARN || duration != null && DURATION.matcher(duration).matches())
                    && reason != null && REASON.matcher(reason).matches();
        }

        String command(String name) {
            return "mod " + name + " " + action.command + " " + (action == Action.WARN ? "" : duration + " ") + reason;
        }

        // Keep the moderator's steps, durations and custom wording for 3.8.
        Penalty forCard() {
            if (!reason.equals(CONTACTS.preset.reason()) && !reason.equals(CONTACTS.warning(CONTACTS.preset.reason()))) return this;
            return new Penalty(action, duration, action == Action.WARN ? CARD_WARNING : CARD_REASON);
        }

        String label() {
            return action.label + (action == Action.WARN ? "" : " " + duration);
        }
    }
}
