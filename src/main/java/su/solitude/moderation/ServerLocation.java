package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.TeamColor;
import su.solitude.moderation.mixin.PlayerTabOverlayAccessor;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class ServerLocation {
    private static final Pattern STYLE = Pattern.compile("§[0-9a-fk-orx]|\\p{Cf}");
    private static final String SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘꞯʀꜱᴛᴜᴠᴡxʏᴢ";
    private static final Pattern TAB_MODE = Pattern.compile("вы\\h+на\\h+режиме\\h*[:»›→▸➜|\\-]?\\h*[\\[({«]?\\h*"
            + "([a-zа-яё][a-zа-яё0-9_-]{1,23}?)(?:[\\h_#-]*(\\d{1,4}))?(?![\\p{L}\\d_-])");
    private static final Pattern LABEL = Pattern.compile("(?<![\\p{L}\\d])(?:сервер|режим|server|mode|вы находитесь на)(?:\\h*[:»›→▸➜|\\-]\\h*|\\h+)"
            + "([a-zа-яё][a-zа-яё0-9_-]{1,23})(?:\\h*#\\h*(\\d{1,4}))?(?![\\p{L}\\d_.-])");
    private static final Pattern KNOWN = Pattern.compile("(?<![\\p{L}\\d_.-])(pillars|пилларс|пиларс|столбы|столбики|hub|хаб|lobby|лобби)"
            + "(?:[\\h_#-]*(\\d{1,4}))?(?![\\p{L}\\d_.-])");

    private static final Pattern LOBBY = Pattern.compile("(?:[a-zа-яё0-9]+[-_])?(?:lobby|лобби|hub|хаб)(?:\\d+|[-_][a-zа-яё0-9_-]*)?");

    static boolean playable(String mode) {
        return !mode.isEmpty() && !LOBBY.matcher(mode).matches()
                && !mode.equals("solitude") && !mode.equals("загрузка") && !mode.equals("loading");
    }

    static String current(Minecraft client) {
        if (client.level == null || client.player == null) return "";
        var tab = (PlayerTabOverlayAccessor) client.gui.hud.getTabList();
        // Solitude's footer identifies the instance even while the old sidebar is still visible.
        if (tab.solitude$footer() != null) {
            var mode = TAB_MODE.matcher(normalize(tab.solitude$footer().getString()));
            if (mode.find()) return mode(mode.group(1), mode.group(2));
        }
        List<String> lines = new ArrayList<>();
        var board = client.level.getScoreboard();
        var team = board.getPlayersTeam(client.player.getScoreboardName());
        var sidebar = team == null ? null : team.getColor().map(TeamColor::displaySlot).map(board::getDisplayObjective).orElse(null);
        if (sidebar == null) sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar != null) {
            append(lines, sidebar.getDisplayName());
            for (var entry : board.listPlayerScores(sidebar)) {
                if (!entry.isHidden()) append(lines, PlayerTeam.formatNameForTeam(board.getPlayersTeam(entry.owner()), entry.ownerName()));
            }
        }
        append(lines, tab.solitude$header());
        append(lines, tab.solitude$footer());
        lines.add(client.level.dimension().identifier().getPath());
        return find(lines);
    }

    private static void append(List<String> lines, Component text) {
        if (text != null) text.getString().lines().forEach(lines::add);
    }

    static String find(List<String> lines) {
        String fallback = "";
        String labeled = "";
        List<String> normalized = lines.stream().map(ServerLocation::normalize).toList();
        // Solitude's footer has the instance number, while the sidebar often only names the game.
        for (String text : normalized) {
            var tab = TAB_MODE.matcher(text);
            if (tab.find()) return mode(tab.group(1), tab.group(2));
        }
        // During transfers, the old numbered sidebar can coexist with a plain Lobby header.
        for (String text : normalized) {
            var known = KNOWN.matcher(text);
            while (known.find()) {
                String candidate = mode(known.group(1), known.group(2));
                if (!playable(candidate)) return candidate;
            }
        }
        for (String text : normalized) {
            var label = LABEL.matcher(text);
            var known = KNOWN.matcher(text);
            while (label.find()) {
                String name = label.group(1);
                if (name.equals("solitude") || name.equals("онлайн")) continue;
                boolean recognized = known.find(label.start(1)) && known.start() == label.start(1);
                String candidate = recognized ? mode(known.group(1), known.group(2)) : mode(name, label.group(2));
                if (Character.isDigit(candidate.charAt(candidate.length() - 1))) return candidate;
                if (labeled.isEmpty()) labeled = candidate;
            }
            if (known.find(0) && (fallback.isEmpty() || known.group(2) != null)) {
                fallback = mode(known.group(1), known.group(2));
            }
        }
        return labeled.isEmpty() || fallback.startsWith(labeled) ? fallback : labeled;
    }

    private static String normalize(String line) {
        String text = STYLE.matcher(Normalizer.normalize(line, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).replaceAll("");
        StringBuilder plain = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            int letter = SMALL_CAPS.indexOf(ch);
            if (letter >= 0) plain.append((char) ('a' + letter));
            else plain.append(switch (ch) {
                case 'ѕ' -> 's';
                case 'і', 'ı' -> 'i';
                case 'ғ' -> 'f';
                default -> ch;
            });
        }
        return plain.toString();
    }

    private static String mode(String name, String number) {
        String base = switch (name) {
            case "пилларс", "пиларс", "столбы", "столбики" -> "pillars";
            case "хаб" -> "hub";
            case "лобби" -> "lobby";
            default -> name;
        };
        return number == null ? base : base + number;
    }

    private ServerLocation() {}
}
