package su.solitude.moderation;

import su.solitude.moderation.Violation.Action;

import java.util.Locale;
import java.util.regex.Pattern;

/** A Solitude system notice, never a player's message or the local command echo. */
record ServerPenalty(String target, Action action, String reason) {
    private static final Pattern DECORATION = Pattern.compile("(?i)§[0-9a-fk-orx]|\\p{Cf}|\uFFFC");
    private static final Pattern NOTICE = Pattern.compile(
            "^(?:\\[?\\d{1,2}:\\d{2}:\\d{2}\\]?\\h*\\|?\\h*)?([\uE863\uE85B\uE85A])\\h*\\R\\h*"
            + "[a-z0-9_]{1,16}\\h+(предупредил|замутил|забанил)а?\\h+([a-z0-9_]{1,16})"
            + "(?:\\h+на\\h+[^\\r\\n]{1,45})?\\h*\\R\\h*(?:по причине:\\h*)?([^\\r\\n]{1,240})"
            + "(?:\\s*\\([xх×]\\d+\\))?$");

    static ServerPenalty parse(String message) {
        if (message.length() > 600 || message.contains("▸") || !message.contains("\n")) return null;
        String text = DECORATION.matcher(message).replaceAll("").strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
        var m = NOTICE.matcher(text);
        if (!m.matches()) return null;
        Action action = switch (m.group(1)) {
            case "\uE863" -> m.group(2).equals("предупредил") ? Action.WARN : null;
            case "\uE85B" -> m.group(2).equals("замутил") ? Action.MUTE : null;
            case "\uE85A" -> m.group(2).equals("забанил") ? Action.BAN : null;
            default -> null;
        };
        return action == null ? null : new ServerPenalty(m.group(3), action, m.group(4).strip());
    }

    boolean matches(Violation kind, String expected) {
        if (reason.equals(expected.toLowerCase(Locale.ROOT).replace('ё', 'е'))) return true;
        // Rule 3.1 is shared by chat spam, loud sounds and music: the number alone isn't sufficient.
        return switch (kind) {
            case SPAM -> reason.contains("спам") || reason.contains("флуд");
            case ADVERTISING -> reason.contains("реклам") || reason.startsWith("3.2 ");
            case RELATIVES -> reason.startsWith("3.4 ") || reason.contains("родств") || reason.contains("родных")
                    || reason.contains("про мать") || reason.contains("про батю") || reason.contains("про маму");
            case MUSIC -> reason.contains("музык");
            case LOUD -> reason.contains("громк") || reason.contains("звуки") || reason.contains("микро");
            case ADMISSION -> reason.startsWith("3.10 ") || reason.contains("читах") || reason.contains("читы");
            case CAPS -> reason.contains("капс");
            case CUSTOM, INSULT -> false;
            default -> reason.startsWith(kind.point + " ");
        };
    }
}
