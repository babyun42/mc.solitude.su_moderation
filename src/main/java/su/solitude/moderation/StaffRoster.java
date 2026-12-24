package su.solitude.moderation;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Server membership is shared by the live config, open editors and voice callbacks. */
final class StaffRoster {
    private record Roster(List<String> display, Set<String> lookup) {}
    private static final Roster EMPTY = new Roster(List.of(), Set.of());
    private static volatile Roster roster = EMPTY;

    static boolean contains(String lowerName) { return roster.lookup.contains(lowerName); }
    static List<String> names() { return roster.display; }
    static int size() { return names().size(); }
    static void clear() { roster = EMPTY; }

    static boolean isDirectory(ChestMenu menu) {
        if (menu.getRowCount() != 5) return false;
        var book = menu.getSlot(26).getItem();
        return book.is(Items.BOOK) && PlayerHistory.clean(book.getHoverName().getString()).equalsIgnoreCase("Все модераторы")
                && menu.getSlot(9).getItem().is(Items.CLOCK) && menu.getSlot(18).getItem().is(Items.COMPARATOR)
                && menu.getSlot(27).getItem().is(Items.COMPASS);
    }

    // The verified 6-row view has a contiguous list of heads and three red back buttons.
    // Reject partial content and unknown navigation instead of replacing a good snapshot.
    static Set<String> read(ChestMenu menu) {
        if (menu.getRowCount() != 6) return null;
        var result = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < 54; i++) {
            var item = menu.getSlot(i).getItem();
            if (i >= 48 && i <= 50) {
                if (!item.is(Items.STAINED_GLASS_PANE.red()) || !PlayerHistory.clean(item.getHoverName().getString()).equalsIgnoreCase("Назад")) return null;
                continue;
            }
            if (item.isEmpty()) continue;
            if (i >= 45 || i != result.size() || !item.is(Items.PLAYER_HEAD)) return null;
            var profile = item.get(DataComponents.PROFILE);
            String nick = profile == null ? "" : profile.name().orElse("");
            if (!SolitudeModeration.validUsername(nick) || !PlayerHistory.clean(item.getHoverName().getString()).equalsIgnoreCase(nick)
                    || !result.add(nick)) return null;
        }
        return result.isEmpty() ? null : Set.copyOf(result);
    }

    static void replace(Set<String> verified) {
        var previous = roster;
        roster = new Roster(verified.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList(),
                verified.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet()));
        if (!previous.lookup.equals(roster.lookup)) SolitudeModeration.excludeStaff();
        SolitudeModeration.LOGGER.info("Updated /mod list: {} moderators", size());
    }
}
