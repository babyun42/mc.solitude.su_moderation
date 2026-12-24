package su.solitude.moderation;

import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Items;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** One server menu at a time. Never navigate a screen opened by the moderator. */
final class PlayerChecks {
    private enum Page { ROOT, HISTORY, BACK, REPORTS, DIRECTORY, ALL_STAFF }
    private static final Set<String> RESERVED = Set.of("on", "off", "list", "vanish", "spy", "anticheat", "joinscan", "help", "reload");
    private static final int TIMEOUT = 60;
    private static final int STAFF_REFRESH = 60 * 60 * 20;
    private static final long LATE_REPLY = TimeUnit.SECONDS.toNanos(10);
    // A server can open a page more than once, or after the check was cancelled.
    // Remember only pages we explicitly requested, scoped to this connection.
    private record Expected(Page page, String name) {
        boolean matches(MenuType<?> type, String title) {
            return switch (page) {
                case DIRECTORY -> type == MenuType.GENERIC_9x5 && title.matches("(?iu).{1,40} модераторов");
                case ALL_STAFF -> type == MenuType.GENERIC_9x6 && title.equalsIgnoreCase("Список модераторов");
                case ROOT, BACK -> type == MenuType.GENERIC_9x4 && title.equalsIgnoreCase("/mod " + name);
                case HISTORY -> type == MenuType.GENERIC_9x6 && title.matches("(?iu)Наказания: *" + Pattern.quote(name) + "(?:[^a-z0-9_].{0,80})?");
                case REPORTS -> type == MenuType.GENERIC_9x6 && title.matches("(?iu)Жалобы на " + Pattern.quote(name) + "(?: \\[ALL\\])? \\(стр\\. 1\\)");
            };
        }
    }
    private final LinkedHashMap<Expected, Long> recentPages = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, Long> hiddenIds = new LinkedHashMap<>();
    private Expected expected;
    private Expected manualPage;
    private long manualDeadline;
    private final LinkedHashMap<UUID, Request> queue = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, Request> cache = new LinkedHashMap<>();
    private Request current;
    private ClientPacketListener connection;
    private Page page;
    private ChestMenu owned;
    private boolean waiting, sending;
    private boolean needsModerator;
    private int timeout, settle, cooldown;

    private int staffDelay, staffFailures;
    private Set<String> candidate;
    private boolean refresh;
    private long manualListUntil;
    private ChestMenu manualList;
    private Set<String> manualCandidate;

    boolean busy() { return connection != null; }
    boolean loadingStaff() { return refresh || busy() && current == null; }

    boolean canRefreshStaff() {
        return SolitudeModeration.gameActive() && SolitudeModeration.canCheckPlayers() && !needsModerator && !loadingStaff();
    }

    void refreshStaff() {
        if (canRefreshStaff()) refresh = true;
    }

    String staffStatus() {
        if (loadingStaff()) return "Загружаю /mod list…";
        if (needsModerator) return "Для загрузки нужен /mod on";
        if (staffFailures > 0) return "Не удалось обновить /mod list";
        return StaffRoster.size() == 0 ? "Список ещё не загружен" : "";
    }

    static final class Request {
        final UUID target;
        final String name;
        long finished;
        boolean needsModerator, reported;
        PlayerHistory result = new PlayerHistory(null, null);
        Request(UUID target, String name) { this.target = target; this.name = name; }
        boolean fresh(ModerationConfig config) {
            return finished != 0 && result.penalties() != null && System.nanoTime()-finished < TimeUnit.SECONDS.toNanos(config.checkCacheSeconds);
        }
    }

    Request request(UUID target, String name, ModerationConfig config) {
        return request(target, name, config, false);
    }

    boolean cached(Request request, ModerationConfig config) {
        return cache.get(request.target) == request && request.fresh(config);
    }

    Request request(UUID target, String name, ModerationConfig config, boolean historyOnly) {
        if (!config.playerChecks || config.isStaff(name) || RESERVED.contains(name.toLowerCase(Locale.ROOT))) return null;
        if (needsModerator) {
            var denied = new Request(target, name);
            denied.needsModerator = true;
            denied.finished = System.nanoTime();
            return denied;
        }
        Request saved = cache.get(target);
        if (saved != null && (historyOnly || saved.result.reports() != null) && saved.name.equals(name) && saved.fresh(config)) return saved;
        return queue.computeIfAbsent(target, id -> new Request(id, name));
    }

    void clear() {
        closeOwned(Minecraft.getInstance(), true);
        current = null;
        connection = null;
        expected = null;
        manualPage = null;
        queue.clear();
        cache.clear();
        needsModerator = false;
        cooldown = 0;
        candidate = null;
        manualList = null;
        manualCandidate = null;
        manualListUntil = 0;
        refresh = false;
        staffDelay = staffFailures = 0;
    }

    void resetMenus() {
        recentPages.clear();
        hiddenIds.clear();
        manualPage = null;
    }

    void invalidate(String name) {
        cache.values().removeIf(r -> r.name.equalsIgnoreCase(name));
        if (current != null && current.name.equalsIgnoreCase(name)) finish(Minecraft.getInstance(), false);
    }

    // Late replies may still be pending just after leaving a game or disabling the mod.
    void allowManualMenu(String command) {
        if (recentPages.isEmpty()) return;
        var parts = command.strip().split(" +", 3);
        if (parts.length == 2 && parts[0].equalsIgnoreCase("mod"))
            recentPages.keySet().removeIf(p -> p.name.equalsIgnoreCase(parts[1]));
    }

    void commandSent(String command) {
        if (sending) return;
        var parts = command.strip().split(" +", 3);
        if (parts.length < 2 || !parts[0].equalsIgnoreCase("mod")) return;
        if (parts[1].equalsIgnoreCase("off")) denyPending();
        invalidate(parts[1]);
        if (busy()) finish(Minecraft.getInstance(), false);
        // An explicit /mod <name> or /mod list always belongs to the user.
        if (parts.length == 2) {
            recentPages.keySet().removeIf(p -> p.name.equalsIgnoreCase(parts[1]));
            manualPage = null;
            if (parts[1].equalsIgnoreCase("list")) {
                manualPage = new Expected(Page.DIRECTORY, "list");
                manualListUntil = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
                refresh = false;
            } else if (SolitudeModeration.validUsername(parts[1]) && !RESERVED.contains(parts[1].toLowerCase(Locale.ROOT))) {
                manualPage = new Expected(Page.ROOT, parts[1]);
            }
            if (manualPage != null) manualDeadline = System.nanoTime() + LATE_REPLY;
        }
        if (parts[1].equalsIgnoreCase("on")) {
            needsModerator = false;
            staffFailures = 0;
            staffDelay = 20;
        }
        cooldown = 20;
    }

    void message(String raw) {
        if (!busy() || page != Page.ROOT && page != Page.DIRECTORY || !waiting || raw.contains("▸") || raw.length() > 200) return;
        String text = PlayerHistory.clean(raw).toLowerCase(Locale.ROOT);
        if (!text.matches("(?:\\[?\\d{1,2}:\\d{2}:\\d{2}\\]? *\\|? *)?[⛨⚑]? *используйте /mod on(?:[ .!].*)?")) return;
        denyPending();
        finish(Minecraft.getInstance(), false);
    }

    private void denyPending() {
        needsModerator = true;
        refresh = false;
        for (var pending : queue.values()) {
            pending.needsModerator = true;
            pending.finished = System.nanoTime();
        }
        queue.clear();
    }

    private static boolean free(Minecraft client, boolean staff) {
        return client.player != null && client.player.isAlive() && (client.gui.screen() == null || client.gui.screen() instanceof ChatScreen
                || staff && client.gui.screen() instanceof StaffScreen);
    }

    void tick(Minecraft client, ModerationConfig config, Set<Request> needed, Set<Request> historyOnly, Request skin) {
        readManualList(client);
        if (!config.playerChecks && !queue.isEmpty()) {
            for (var pending : queue.values()) pending.finished = System.nanoTime();
            queue.clear();
        }
        if (cooldown > 0) cooldown--;
        if (staffDelay > 0) staffDelay--;
        long cutoff = System.nanoTime() - TimeUnit.SECONDS.toNanos(config.checkCacheSeconds);
        cache.values().removeIf(r -> r.finished <= cutoff || config.isStaff(r.name));
        queue.values().removeIf(r -> r != skin && !needed.contains(r) && !historyOnly.contains(r) || config.isStaff(r.name));
        if (!busy()) {
            // Don't start an automatic request on top of a delayed manual /mod reply.
            if (manualPage != null && System.nanoTime() < manualDeadline) return;
            manualPage = null;
            boolean staff = refresh || staffDelay == 0 && !needsModerator && SolitudeModeration.canLoadStaff()
                    && (queue.isEmpty() || StaffRoster.size() == 0 && skin == null);
            if (!staff && queue.isEmpty()) return;
            if (cooldown > 0 || !SolitudeModeration.canCheckPlayers() || !free(client, staff) || client.player.containerMenu != client.player.inventoryMenu
                    || !client.player.inventoryMenu.getCarried().isEmpty()) return;
            if (staff) refresh = false;
            if (!staff) current = skin != null && queue.get(skin.target) == skin ? skin : queue.firstEntry().getValue();
            connection = client.getConnection();
            var mod = connection.getCommands().getRoot().getChild("mod");
            if (!staff && (!online() || mod != null && mod.getChildren().stream().anyMatch(node -> node instanceof com.mojang.brigadier.tree.LiteralCommandNode<?>
                    && node.getName().equalsIgnoreCase(current.name)))) {
                finish(client, false);
                return;
            }
            await(staff ? Page.DIRECTORY : Page.ROOT);
            sending = true;
            try { connection.sendCommand(staff ? "mod list" : "mod " + current.name); }
            finally { sending = false; }
            return;
        }
        if (current != null && (!queue.containsKey(current.target) || !online()) || !free(client, current == null) || client.getConnection() != connection
                || client.player.containerMenu != (owned == null ? client.player.inventoryMenu : owned)
                || --timeout <= 0 || owned != null && !owned.getCarried().isEmpty()) {
            finish(client, false);
            return;
        }
        if (waiting || settle-- > 0) return;
        switch (page) {
            case DIRECTORY -> {
                if (StaffRoster.isDirectory(owned)) click(26, Page.ALL_STAFF);
            }
            case ALL_STAFF -> {
                Set<String> names = StaffRoster.read(owned);
                if (names != null && names.equals(candidate)) {
                    finish(client, true);
                    StaffRoster.replace(names);
                } else {
                    candidate = names;
                    settle = 2;
                }
            }
            case ROOT, BACK -> {
                // Both the item's type and the target in its description must agree with the title.
                if (!button(32, true) || !button(30, false)) return;
                if (page == Page.ROOT) click(32, Page.HISTORY);
                else click(30, Page.REPORTS);
            }
            case HISTORY -> {
                var back = owned.getSlot(49).getItem();
                if (back.getItem() != Items.ARROW || !PlayerHistory.clean(back.getHoverName().getString()).equalsIgnoreCase("Назад к модерации " + current.name)) return;
                var entries = PlayerHistory.read(owned, current.name, false);
                if (entries == null && timeout > TIMEOUT - 10) return;
                current.result = new PlayerHistory(entries, null);
                if (needed.contains(current)) click(49, Page.BACK);
                else finish(client, true);
            }
            case REPORTS -> {
                if (owned.getSlot(49).getItem().getItem() != Items.ARROW || owned.getSlot(45).getItem().getItem() != Items.HOPPER) return;
                var entries = PlayerHistory.read(owned, current.name, true);
                if ((entries == null || entries.isEmpty()) && timeout > TIMEOUT - 8) return;
                current.result = new PlayerHistory(current.result.penalties(), entries);
                finish(client, true);
            }
        }
    }

    private boolean online() {
        var info = connection.getPlayerInfo(current.target);
        return info != null && info.getProfile().name().equals(current.name);
    }

    private boolean button(int slot, boolean history) {
        var item = owned.getSlot(slot).getItem();
        if (item.getItem() != (history ? Items.GLISTERING_MELON_SLICE : Items.MELON_SLICE)) return false;
        if (!PlayerHistory.clean(item.getHoverName().getString()).equalsIgnoreCase(history ? "История наказаний" : "Список жалоб")) return false;
        String lore = String.join(" ", PlayerHistory.lore(item)).toLowerCase(Locale.ROOT);
        return lore.endsWith((history ? "все наказания игрока " : "все жалобы на ") + current.name.toLowerCase(Locale.ROOT));
    }

    private void await(Page next) {
        page = next;
        expected = new Expected(next, current == null ? "list" : current.name);
        recentPages.put(expected, System.nanoTime()+LATE_REPLY);
        if (recentPages.size() > 64) recentPages.pollFirstEntry();
        waiting = true;
        timeout = TIMEOUT;
    }

    private void click(int slot, Page next) {
        await(next);
        // Server menu buttons do not move stacks. Avoid predicting a pickup on the player's cursor.
        connection.send(new ServerboundContainerClickPacket(owned.containerId, owned.getStateId(), (short) slot, (byte) 0,
                ContainerInput.PICKUP, Int2ObjectMaps.emptyMap(), HashedStack.EMPTY));
    }

    boolean open(ClientPacketListener source, ClientboundOpenScreenPacket packet) {
        var client = Minecraft.getInstance();
        if (source != client.getConnection() || client.player == null) return false;
        int id = packet.getContainerId();
        long now = System.nanoTime();
        hiddenIds.remove(id); // Container IDs are reused, including by visible menus.
        recentPages.values().removeIf(until -> now >= until);
        if (!busy() && recentPages.isEmpty() && manualPage == null) return false;
        String title = PlayerHistory.clean(packet.getTitle().getString());
        if (manualPage != null && (manualPage.matches(packet.getType(), title) || manualPage.page == Page.DIRECTORY
                && new Expected(Page.ALL_STAFF, "list").matches(packet.getType(), title))) {
            manualPage = null;
            return false;
        }
        boolean matches = source == connection && expected != null && expected.matches(packet.getType(), title);
        if (!matches && recentPages.keySet().stream().noneMatch(p -> p.matches(packet.getType(), title))) {
            if (busy()) {
                closeOwned(client, false);
                finish(client, false);
            }
            return false;
        }
        hiddenIds.put(id, now+LATE_REPLY);
        if (hiddenIds.size() > 64) hiddenIds.pollFirstEntry();
        if (!matches || !free(client, current == null) || client.player.containerMenu != (owned == null ? client.player.inventoryMenu : owned)) {
            // The user may already be typing in another screen. Discard only the
            // late automated response and never navigate or close the user's GUI.
            if (matches) {
                closeOwned(client, false);
                finish(client, false);
            }
            source.send(new ServerboundContainerClosePacket(id));
            return true;
        }
        // Vanilla still handles content, state IDs, slot updates and player inventory synchronization.
        owned = (ChestMenu) packet.getType().create(id, client.player.getInventory());
        client.player.containerMenu = owned;
        candidate = null;
        if (waiting) timeout = TIMEOUT;
        waiting = false;
        settle = 3;
        return true;
    }

    // A manually opened directory stays visible. Only observe the complete list,
    // never click its buttons or replace the moderator's current container.
    private void readManualList(Minecraft client) {
        if (manualListUntil == 0) return;
        if (System.nanoTime() >= manualListUntil) manualListUntil = 0;
        if (manualListUntil == 0 || !(client.gui.screen() instanceof ContainerScreen screen)
                || !PlayerHistory.clean(screen.getTitle().getString()).equalsIgnoreCase("Список модераторов")) {
            manualCandidate = null;
            manualList = null;
            return;
        }
        var menu = screen.getMenu();
        var names = StaffRoster.read(menu);
        if (names != null && menu == manualList && names.equals(manualCandidate)) {
            StaffRoster.replace(names);
            manualListUntil = 0;
            manualList = null;
            manualCandidate = null;
            staffFailures = 0;
            staffDelay = STAFF_REFRESH;
        } else {
            manualList = menu;
            manualCandidate = names;
        }
    }

    boolean closed(ClientPacketListener source, int id) {
        if (source != Minecraft.getInstance().getConnection()) return false;
        Long until = hiddenIds.get(id); // Also absorb repeated closes until the ID is reused.
        if (owned == null || source != connection || owned.containerId != id) return until != null && System.nanoTime() < until;
        closeOwned(Minecraft.getInstance(), false);
        if (!waiting) finish(Minecraft.getInstance(), false);
        return true;
    }

    private void closeOwned(Minecraft client, boolean send) {
        if (owned != null && client.player != null && client.player.containerMenu == owned) {
            client.player.containerMenu = client.player.inventoryMenu;
            if (send && connection == client.getConnection() && connection.getConnection().isConnected())
                connection.send(new ServerboundContainerClosePacket(owned.containerId));
        }
        owned = null;
    }

    private void finish(Minecraft client, boolean complete) {
        closeOwned(client, true);
        expected = null;
        if (current == null) {
            connection = null;
            candidate = null;
            staffFailures = complete ? 0 : staffFailures + 1;
            staffDelay = complete || staffFailures >= 3 ? STAFF_REFRESH : 30 * 20;
            cooldown = 20;
            if (!complete) SolitudeModeration.LOGGER.warn("Could not verify /mod list; keeping previous staff exclusions");
            return;
        }
        current.finished = System.nanoTime();
        queue.remove(current.target);
        if (complete && current.result.penalties() != null) {
            cache.put(current.target, current);
            if (cache.size() > 64) cache.pollFirstEntry();
        }
        current = null;
        connection = null;
        cooldown = complete ? 20 : 40;
    }
}
