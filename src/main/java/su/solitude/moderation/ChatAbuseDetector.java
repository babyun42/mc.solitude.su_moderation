package su.solitude.moderation;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

final class ChatAbuseDetector {
    private static final long REPEAT_WINDOW = TimeUnit.SECONDS.toNanos(12);
    private static final long FLOOD_WINDOW = TimeUnit.SECONDS.toNanos(5);
    private static final long ANNOUNCEMENT_WINDOW = TimeUnit.SECONDS.toNanos(30);
    private static final long TWITCH_WINDOW = TimeUnit.MINUTES.toNanos(10);
    private static final Pattern FORMATTING = Pattern.compile("§[0-9a-fk-orx]|\\p{Cf}");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern COUNTER = Pattern.compile("\\s+\\([xх×]\\s*\\d{1,5}\\)$");
    private static final Pattern DOT = Pattern.compile("\\h*(?:[.。•·]|[({\\[]\\h*(?:[.。•·]|точка|dot)\\h*[)}\\]]"
            + "|\\b(?:точка|dot)\\b)\\h*", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern DOMAIN = Pattern.compile("(?<![\\p{L}\\d._-])((?:[a-zа-яё0-9-]{1,63}\\.){1,8}"
            + "(?:ru|su|рф|com|net|org|io|gg|me|xyz|pro|online|site|top|fun|club|play|dev|live|store|info|cc|to|link|pw|space|tk|vip|ggwp|ua|by|kz|tv|gl|ly|co|one|eu|us))"
            + "(?![\\p{L}\\d_-]|\\.[\\p{L}\\d])");
    private static final Pattern URL = Pattern.compile("\\b(?:https?://|www\\.)([a-zа-яё0-9-]+(?:\\.[a-zа-яё0-9-]+)+)");
    private static final String OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern IP = Pattern.compile("(?<![\\d.])(?:" + OCTET + "\\.){3}" + OCTET + "(?!\\d|\\.\\d)");
    private static final String TWITCH_HOST = "(?:(?:www|m)\\.)?twit?ch\\.tv";
    private static final Pattern TWITCH_CHANNEL = Pattern.compile("(?<![\\p{L}\\p{N}_.-])(?:" + TWITCH_HOST + "|twit?ch|твит?ч[аеу]?)"
            + "[\\h/:=|—–@-]+(?:ник(?:нейм)?[\\h:=@-]+)?([a-z0-9_]{3,25})(?![\\p{L}\\p{N}_])");
    private static final Pattern INVITE = Pattern.compile("(?:заходи(?:те)?|залетай(?:те)?|переходи(?:те)?|го|приглашаю)\\s+"
            + "(?:на|в)\\s+(?:мой|наш|новый|другой|наш[уе]|мо[юе])\\s+(?:сервер|сервак|дискорд|телеграм|(канал)|группу)\\b"
            + "|(?:тг|телеграм|telegram|tg)\\s*[:—-]?\\s*@[a-z0-9_]{5,32}\\b", Pattern.UNICODE_CHARACTER_CLASS);
    private final LinkedHashMap<String, ArrayDeque<Message>> recent = new LinkedHashMap<>(64, 0.75f, true);
    private final LinkedHashMap<String, TwitchRun> twitchRuns = new LinkedHashMap<>();

    enum Detection {
        REPEAT("Спам", null), SPAM("Спам", Violation.SPAM), AD("Реклама", Violation.ADVERTISING),
        BOTH("Спам, реклама", Violation.ADVERTISING), TWITCH("Спам Twitch · 3 подряд", Violation.SPAM),
        CAPS("Капс", Violation.CAPS);

        final String label;
        final Violation violation;

        Detection(String label, Violation violation) {
            this.label = label;
            this.violation = violation;
        }
    }

    Detection check(String sender, String text, boolean spam, boolean ads, long now) {
        if (!SolitudeModeration.validUsername(sender) || !spam && !ads) return null;
        String normalized = FORMATTING.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)).replaceAll("").strip();
        if (normalized.isEmpty()) return null;
        normalized = COUNTER.matcher(normalized).replaceFirst("");
        String compact = DOT.matcher(normalized).replaceAll(".");
        String player = sender.toLowerCase(Locale.ROOT);
        var channel = TWITCH_CHANNEL.matcher(compact);
        String handle = channel.find() ? channel.group(1) : null;
        Detection repeated = null;
        if (spam) {
            TwitchRun previous = twitchRuns.remove(player);
            if (handle == null) {
                long letters = text.codePoints().filter(Character::isLetter).count();
                boolean caps = letters >= 5 && text.codePoints().filter(Character::isUpperCase).count() * 10 >= letters * 9;
                repeated = spam(player, compact, now, caps);
            } else {
                // Only this sender's next post continues the run; unrelated chat from others is irrelevant.
                boolean same = previous != null && previous.channel.equals(handle) && now - previous.last <= TWITCH_WINDOW;
                if (same && previous.penultimate != null && now - previous.penultimate <= TWITCH_WINDOW) repeated = Detection.TWITCH;
                twitchRuns.put(player, new TwitchRun(handle, same ? previous.last : null, now));
                if (twitchRuns.size() > 512) twitchRuns.pollFirstEntry();
            }
        }
        if (ads && advertising(normalized, compact, handle != null)) return repeated != null ? Detection.BOTH : Detection.AD;
        return repeated;
    }

    private Detection spam(String player, String text, long now, boolean caps) {
        String key = collapseRuns(SEPARATORS.matcher(text).replaceAll(""));
        if (key.isEmpty()) key = text;
        var messages = recent.computeIfAbsent(player, ignored -> new ArrayDeque<>());
        if (recent.size() > 512) recent.pollFirstEntry();
        while (!messages.isEmpty() && now - messages.getFirst().at > ANNOUNCEMENT_WINDOW) messages.removeFirst();
        int repeats = 1;
        int burst = 1;
        int announcements = 1;
        int nearRepeats = 1;
        int uppercase = 0;
        var sequence = new ArrayDeque<String>();
        for (Message previous : messages) {
            if (previous.caps) uppercase++;
            if (now - previous.at <= REPEAT_WINDOW && previous.key.equals(key)) repeats++;
            if (now - previous.at <= REPEAT_WINDOW && key.length() >= 4 && previous.key.length() >= 4
                    && similarMessage(previous.key, key)) nearRepeats++;
            if (key.length() >= 32 && previous.key.length() >= 32 && similarAnnouncement(previous.key, key)) announcements++;
            if (now - previous.at <= FLOOD_WINDOW) burst++;
            if (now - previous.at <= REPEAT_WINDOW) sequence.addLast(previous.key);
        }
        if (messages.size() == 16) messages.removeFirst();
        messages.addLast(new Message(key, now, caps));
        if (caps && uppercase >= 2) return Detection.CAPS;
        if (announcements >= 3 || repeats >= 3 || nearRepeats >= 3 || burst >= 6 || repeatingSequence(sequence, key)) {
            return Detection.SPAM;
        }
        // Flag a second long post early, but rule 3.1 requires at least three messages.
        return announcements == 2 ? Detection.REPEAT : null;
    }

    // Allow a short changed fragment (a price, number or one word) in otherwise identical long posts.
    private static boolean similarAnnouncement(String a, String b) {
        int shorter = Math.min(a.length(), b.length());
        int required = Math.max(a.length(), b.length()) * 9;
        if (shorter * 10 < required) return false;
        int prefix = 0;
        while (prefix < shorter && a.charAt(prefix) == b.charAt(prefix)) prefix++;
        int suffix = 0;
        while (prefix + suffix < shorter && a.charAt(a.length() - 1 - suffix) == b.charAt(b.length() - 1 - suffix)) suffix++;
        return (prefix + suffix) * 10 >= required;
    }

    // Chat users often vary only punctuation, one digit, or a stretched vowel between flood lines.
    private static boolean similarMessage(String a, String b) {
        int shorter = Math.min(a.length(), b.length());
        int longer = Math.max(a.length(), b.length());
        if (shorter * 10 < longer * 7) return false;
        int prefix = 0;
        while (prefix < shorter && a.charAt(prefix) == b.charAt(prefix)) prefix++;
        int suffix = 0;
        while (prefix + suffix < shorter && a.charAt(a.length() - 1 - suffix) == b.charAt(b.length() - 1 - suffix)) suffix++;
        return (prefix + suffix) * 10 >= longer * 7;
    }

    private static boolean repeatingSequence(ArrayDeque<String> previous, String current) {
        if (previous.size() < 5) return false;
        var all = new java.util.ArrayList<String>(previous);
        if (all.size() > 5) all = new java.util.ArrayList<>(all.subList(all.size() - 5, all.size()));
        all.add(current);
        for (int period = 2; period <= 3; period++) {
            boolean same = true;
            for (int i = period; i < all.size(); i++) {
                if (!all.get(i).equals(all.get(i - period))) {
                    same = false;
                    break;
                }
            }
            if (same) return true;
        }
        return false;
    }

    private static String collapseRuns(String text) {
        if (text.length() < 3) return text;
        StringBuilder result = new StringBuilder(text.length());
        int run = 0;
        char previous = 0;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            run = current == previous ? run + 1 : 1;
            if (run <= 2) result.append(current);
            previous = current;
        }
        return result.toString();
    }

    private static boolean advertising(String text, String compact, boolean twitch) {
        var invite = INVITE.matcher(text);
        while (invite.find()) if (!twitch || invite.group(1) == null) return true;
        if (externalHost(URL, text) || externalHost(DOMAIN, text)) return true;
        return IP.matcher(compact).find() || !compact.equals(text) && externalHost(DOMAIN, compact);
    }

    private static boolean externalHost(Pattern pattern, String text) {
        var matches = pattern.matcher(text);
        while (matches.find()) {
            String host = matches.group(1);
            if (!SolitudeServer.isProjectHost(host) && !host.matches(TWITCH_HOST)) return true;
        }
        return false;
    }

    void excludeStaff(ModerationConfig settings) {
        recent.keySet().removeIf(settings::isStaff);
        twitchRuns.keySet().removeIf(settings::isStaff);
    }

    void clear() {
        recent.clear();
        twitchRuns.clear();
    }

    private record Message(String key, long at, boolean caps) {}
    private record TwitchRun(String channel, Long penultimate, long last) {}
}
