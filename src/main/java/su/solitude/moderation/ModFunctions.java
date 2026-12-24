package su.solitude.moderation;

import net.minecraft.client.Minecraft;

import java.util.EnumMap;
import java.util.Locale;
import java.util.regex.Pattern;

/** Apply the mode once per game, and subordinate features only after a live server reply. */
final class ModFunctions {
    enum Preference {
        KEEP("Не менять"), ON("Вкл."), OFF("Выкл.");
        final String label;
        Preference(String label) { this.label = label; }
    }

    enum VanishDisplay {
        BOSS_BAR("Босс-бар"), ACTIONBAR("Actionbar"), HUD("HUD"), OFF("Скрыть");
        final String label;
        VanishDisplay(String label) { this.label = label; }
    }

    enum Feature {
        VANISH("Ваниш"), ANTICHEAT("Уведомления античита"), SPY("Спай");
        final String label;
        Feature(String label) { this.label = label; }

        String command() { return "mod " + name().toLowerCase(Locale.ROOT); }

        Preference desired(ModerationConfig config) {
            return switch (this) {
                case VANISH -> config.vanish;
                case ANTICHEAT -> config.anticheat;
                case SPY -> config.spy;
            };
        }
    }

    private static final int COMMAND_GAP = 20;
    // The server announces entry before all moderator permissions are usable.
    private static final int ENTRY_DELAY = 1 * 20;
    // A missing first reply is usually a transition race. Retry quickly, then back off.
    private static final int ENTRY_REPLY_TIMEOUT = 2 * 20;
    private static final int[] ENTRY_WAITS = { 1 * 20, 2 * 20, 4 * 20, 8 * 20, 15 * 20, 30 * 20 };
    private static final int REPLY_TIMEOUT = 25 * 20;
    private static final int FIRST_REPLY = 6 * 20;
    // If the server stays silent, only repeat the idempotent mode command, never the toggles.
    // Login may be acknowledged while subsequent commands still get no reply for over two minutes.
    private static final int[] MODE_WAITS = { 2 * 20, 4 * 20, 8 * 20, 15 * 20, 30 * 20, 45 * 20, 15 * 20 };
    private static final Pattern PREFIX = Pattern.compile("^(?:\\[?\\d{1,2}:\\d{2}:\\d{2}\\]? *\\|? *)?[⛨⚑] *");
    private static final Pattern DECORATION = Pattern.compile("(?i)§[0-9a-fk-orx]|\\p{Cf}");
    private static final Pattern FLIGHT_REPLY = Pattern.compile("(?:\\[?\\d{1,2}:\\d{2}:\\d{2}\\]? *\\|? *)?[⛨⚑]? *вы установили полет на (включено|выключено) для игрока ([a-z0-9_]{1,16})(?: \\(онлайн\\))?[.!]?");
    private static final Pattern STATUS = Pattern.compile("(?:режим )?(уведомления античита|ваниш|невидимость|spy|спай|шпион|прослушка|просмотр личных сообщений|просмотр локального чата) (включ|выключ|активирова|деактивирова)[а-я]*");
    private final EnumMap<Feature, Preference> actual = new EnumMap<>(Feature.class);
    private final EnumMap<Feature, Preference> configured = new EnumMap<>(Feature.class);
    private final EnumMap<Feature, Request> requests = new EnumMap<>(Feature.class);
    private boolean active;
    private Preference applied;
    private int settle;
    private Feature sending;
    private int delay, awaitingEntry, entryDelay;
    private int modeAttempts, modeWait;
    private boolean sendingCheck, flightNeedsCheck;
    private boolean entryRetry, sendingEntryRetry;
    private Preference flight;
    private int speed, waitingFlight;
    private boolean applyFlight, applySpeed, sendingFlight, flightConfirmed, flightRetried, manualFlight;

    private static final class Request {
        final Preference wanted;
        int attempts, waiting;
        boolean dispatched, retried, needsCheck;
        Request(Preference wanted) { this.wanted = wanted; }
    }

    void reset() {
        applied = null;
        settle = 0;
        exit();
    }

    private void exit() {
        active = false;
        requests.clear();
        configured.clear();
        actual.clear();
        delay = awaitingEntry = entryDelay = 0;
        clearCheck();
        flightNeedsCheck = false;
        entryRetry = sendingEntryRetry = false;
        flight = null;
        manualFlight = flightConfirmed = flightRetried = false;
        waitingFlight = 0;
        applyFlight = applySpeed = false;
    }

    boolean listening() { return active || awaitingEntry > 0 || entryRetry; }
    boolean waitingForMode() { return settle > 0 || awaitingEntry > 0 || entryDelay > 0 || entryRetry || modeAttempts > 0; }
    boolean waitingForFlight() { return active && (waitingFlight > 0 || flightNeedsCheck || applyFlight); }
    boolean waitingFor(Feature feature) {
        var request = requests.get(feature);
        return active && request != null && request.waiting >= 0;
    }

    boolean vanishEnabled() { return active && actual.get(Feature.VANISH) == Preference.ON; }

    boolean vanishKnown() { return active && actual.containsKey(Feature.VANISH); }

    String vanishDisplayText() {
        Preference state = actual.get(Feature.VANISH);
        return state == null ? "Ваниш: ожидание" : "Ваниш: " + (state == Preference.ON ? "включён" : "выключен");
    }

    boolean canLoadStaff(ModerationConfig config) {
        return active && canCheck(config) && modeAttempts == 0 && !flightNeedsCheck && waitingFlight == 0
                && requests.values().stream().noneMatch(r -> r.waiting >= 0);
    }

    private void clearCheck() {
        modeAttempts = modeWait = 0;
    }

    boolean canCheck(ModerationConfig config) {
        if (settle > 0 || awaitingEntry > 0 || entryDelay > 0 || entryRetry || delay > 0) return false;
        return active || config.moderator == Preference.KEEP;
    }

    String modeStatus() {
        if (settle > 0) return applied == Preference.ON ? "Подготовка /mod on" : "Подготовка /mod off";
        if (awaitingEntry > 0) return "Жду подтверждения /mod on от сервера";
        if (entryRetry) return "Повторный вход /mod on · " + (modeAttempts + 1) + "/" + ENTRY_WAITS.length
                + " · " + ((modeWait + 19) / 20) + " с";
        if (entryDelay > 0) return "Вход подтверждён · ожидание прав: " + ((entryDelay + 19) / 20) + " с";
        if (modeAttempts > 0) return "Повторная проверка /mod on · " + modeAttempts + "/" + MODE_WAITS.length + " · " + ((modeWait + 19) / 20) + " с";
        if (active) return "Режим модератора подтверждён";
        if (SolitudeModeration.gameActive()) return "Режим модератора не подтверждён · /mod on";
        return "В лобби и до определения режима команды отключены";
    }

    String flightStatus(Minecraft client) {
        if (!active || entryDelay > 0 || awaitingEntry > 0) return "Полёт — после подтверждения /mod on";
        if (manualFlight && client.player != null) return client.player.getAbilities().mayfly
                ? "Полёт разрешён · вручную" : "Полёт выключен · вручную";
        if (flight == null || flight == Preference.KEEP) return "Полёт: без автопереключения";
        if (client.gameMode == null || !client.gameMode.getPlayerMode().isSurvival()) return "Полёт: управляется режимом игры";
        if (flightNeedsCheck) return "Полёт: жду ответа на /mod on";
        if (applyFlight) return "Полёт: в очереди";
        if (waitingFlight > 0) return "Полёт: жду обновления прав от сервера";
        if (client.player == null || client.player.getAbilities().mayfly != (flight == Preference.ON)) return "Полёт: сервер не подтвердил /fly";
        return flight == Preference.ON ? "Полёт разрешён · двойной прыжок для взлёта" : "Полёт выключен";
    }

    String status(Feature feature) {
        if (awaitingEntry > 0) return "Ожидание подтверждения входа";
        if (!active) return "После /mod on";
        if (entryDelay > 0) return "Ожидание прав модератора";
        var request = requests.get(feature);
        if (request != null) {
            if (request.waiting < 0) return (request.dispatched ? "Сервер не подтвердил /" : "Клиент отменил /") + feature.command();
            if (request.needsCheck) return "Нет ответа · проверяю /mod on";
            if (request.waiting > 0) return "Жду ответ на /" + feature.command() + " · " + ((request.waiting + 19) / 20) + " с";
            return request.retried ? "В очереди после проверки /mod on" : "В очереди";
        }
        return actual.containsKey(feature) ? "На сервере: " + actual.get(feature).label : "Без автопереключения";
    }

    void commandSent(String command, ModerationConfig config) {
        command = command.strip().replaceAll(" +", " ");
        if (command.equalsIgnoreCase("fly") || command.toLowerCase(Locale.ROOT).startsWith("flyspeed ")) {
            if (!sendingFlight) {
                if (command.equalsIgnoreCase("fly")) {
                    manualFlight = true;
                    flightConfirmed = flightRetried = false;
                    flight = config.flight;
                    flightNeedsCheck = false;
                    applyFlight = false;
                    waitingFlight = 0;
                }
                speed = config.flightSpeed;
                applySpeed = false;
            }
            return;
        }
        if (sending != null && sending.command().equalsIgnoreCase(command)) {
            requests.get(sending).dispatched = true;
            return;
        }
        if (command.equalsIgnoreCase("mod on")) {
            if (sendingCheck) return; // Keep confirmed states and any outstanding replies.
            entryRetry = false;
            if (!sendingEntryRetry) clearCheck();
            flightNeedsCheck = false;
            applied = config.moderator;
            settle = entryDelay = delay = 0;
            active = false;
            flight = null;
            manualFlight = false;
            waitingFlight = 0;
            requests.clear();
            configured.clear();
            awaitingEntry = config.moderator == Preference.ON ? ENTRY_REPLY_TIMEOUT : REPLY_TIMEOUT;
            return;
        }
        if (command.equalsIgnoreCase("mod off")) {
            applied = config.moderator;
            settle = 0;
            exit();
            return;
        }
        // Never undo a moderator's manual change while an older reply is pending.
        for (Feature feature : Feature.values()) {
            if (!feature.command().equalsIgnoreCase(command)) continue;
            requests.remove(feature);
            actual.remove(feature);
            configured.put(feature, feature.desired(config));
        }
    }

    void message(String raw, ModerationConfig config) {
        if (!listening() || raw.contains("▸") || raw.length() > 200) return;
        String text = DECORATION.matcher(raw).replaceAll("").replaceAll("[\\h\\v]+", " ").strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (waitingFlight > 0 || flightRetried && applyFlight) {
            var reply = FLIGHT_REPLY.matcher(text);
            var player = Minecraft.getInstance().player;
            if (reply.matches() && player != null && reply.group(2).equalsIgnoreCase(player.getGameProfile().name())) {
                flightConfirmed = reply.group(1).equals("включено") == (flight == Preference.ON);
                if (flightConfirmed) {
                    flightNeedsCheck = false;
                    applyFlight = false;
                    waitingFlight = REPLY_TIMEOUT;
                }
                return;
            }
        }
        var prefix = PREFIX.matcher(text);
        if (!prefix.find()) return;
        text = text.substring(prefix.end()).replaceFirst("[.!]? *(?:\\([xх×] *\\d+\\))?$", "");
        if (text.contains("недостаточно прав") || text.contains("нет прав") || text.contains("нет доступа")
                || text.contains("не разрешено") || text.contains("permission") || text.contains("неизвестная команда")
                || text.contains("команда недоступна")) {
            if (!active && (awaitingEntry > 0 || entryRetry)) {
                exit();
                SolitudeModeration.LOGGER.info("Moderator entry rejected by server; automatic features suspended");
            }
            return;
        }
        if (text.equals("вы вошли в режим модератора") || text.equals("режим модератора уже включен")
                || text.equals("режим модератора включен") || text.equals("вы уже в режиме модератора")
                || text.equals("вы уже находитесь в режиме модератора")) {
            if (active && modeAttempts > 0 && config.moderator == Preference.ON) {
                // Only release unresolved requests. A late reply or a manual change cancels its retry.
                clearCheck();
                if (!text.contains("уже")) entryDelay = ENTRY_DELAY;
                delay = Math.max(delay, COMMAND_GAP);
                for (var pending : requests.values()) {
                    if (!pending.needsCheck) continue;
                    pending.needsCheck = false;
                    pending.retried = true;
                }
                if (flightNeedsCheck) {
                    flightNeedsCheck = false;
                    waitingFlight = 0;
                    flightRetried = applyFlight = true;
                }
                SolitudeModeration.LOGGER.info("Moderator mode re-confirmed; resuming unanswered requests");
                return;
            }
            // A reply received during the backoff still confirms the same entry.
            if (awaitingEntry == 0 && !entryRetry) return;
            awaitingEntry = 0;
            entryRetry = false;
            modeAttempts = modeWait = 0;
            if (!text.contains("уже")) actual.clear();
            active = true;
            entryDelay = ENTRY_DELAY;
            syncPreferences(config);
            SolitudeModeration.LOGGER.info("Moderator mode confirmed; pending features: {}", requests.keySet());
            return;
        }
        if (text.equals("вы вышли из режима модератора") || text.equals("режим модератора уже выключен")
                || text.equals("режим модератора выключен") || text.startsWith("используйте /mod on ")) {
            int attempts = active ? 0 : modeAttempts;
            exit();
            if (config.moderator == Preference.ON) scheduleEntryRetry(attempts);
            return;
        }
        if (text.matches("вы (?:теперь |снова )?невидимы(?: для игроков)?")) reply(Feature.VANISH, true);
        else if (text.matches("вы (?:теперь |снова )?(?:видимы|больше не невидимы)(?: для игроков)?")) reply(Feature.VANISH, false);
        else {
            var status = STATUS.matcher(text);
            if (!status.matches()) return;
            Feature feature = switch (status.group(1)) {
                case "уведомления античита" -> Feature.ANTICHEAT;
                case "ваниш", "невидимость" -> Feature.VANISH;
                default -> Feature.SPY;
            };
            reply(feature, status.group(2).equals("включ") || status.group(2).equals("активирова"));
        }
    }

    private void reply(Feature feature, boolean enabled) {
        Preference state = enabled ? Preference.ON : Preference.OFF;
        actual.put(feature, state);
        Request request = requests.get(feature);
        if (request == null) {
            // A manual answer proves commands work again. Recheck the mode for the other pending features.
            if (modeAttempts > 0 && modeAttempts < MODE_WAITS.length) modeWait = Math.min(modeWait, 2 * COMMAND_GAP);
            return;
        }
        SolitudeModeration.LOGGER.info("Moderator feature {} confirmed: {} (wanted {})", feature, state, request.wanted);
        request.needsCheck = false;
        if (request.attempts == 1) request.retried = false;
        if (request.wanted == state || request.attempts >= (request.retried ? 3 : 2)) {
            requests.remove(feature);
        } else {
            request.waiting = 0;
            delay = Math.max(delay, COMMAND_GAP);
        }
    }

    // Apply edits once. A manual command still wins until the preference changes again.
    private void syncPreferences(ModerationConfig config) {
        for (Feature feature : Feature.values()) {
            Preference wanted = feature.desired(config);
            if (configured.put(feature, wanted) == wanted) continue;
            var previous = requests.remove(feature);
            if (wanted == Preference.KEEP || actual.get(feature) == wanted) continue;
            var request = new Request(wanted);
            if (previous != null && (previous.waiting > 0 || previous.needsCheck)) {
                request.waiting = previous.waiting;
                request.dispatched = previous.dispatched;
                request.attempts = previous.attempts;
                request.needsCheck = previous.needsCheck;
                request.retried = previous.retried;
            }
            requests.put(feature, request);
        }
    }

    void tick(Minecraft client, ModerationConfig config) {
        if (!config.enabled || !SolitudeModeration.inGame()) {
            reset();
            return;
        }
        if (applied != config.moderator) {
            applied = config.moderator;
            settle = applied == Preference.KEEP ? 0 : 2;
        }
        if (settle > 0) {
            if (--settle == 0) client.player.connection.sendCommand(applied == Preference.ON ? "mod on" : "mod off");
            return;
        }
        if (awaitingEntry > 0) {
            if (--awaitingEntry == 0) {
                if (config.moderator == Preference.ON) scheduleEntryRetry(modeAttempts);
                else {
                    clearCheck();
                    SolitudeModeration.LOGGER.warn("Server did not confirm /mod on; moderator features suspended");
                }
            }
            return;
        }
        if (entryRetry) {
            tickEntryRetry(client, config);
            if (!active) return;
        }
        if (!active) return;
        if (client.player == null || client.level == null) return;
        syncPreferences(config);
        if (entryDelay > 0) entryDelay--;
        if (delay > 0) delay--;
        tickFlight(client, config);
        if (entryDelay > 0) return;
        for (Feature feature : Feature.values()) {
            Request request = requests.get(feature);
            if (request == null || request.needsCheck) continue;
            // A slow response for one toggle must not block other features.
            if (request.waiting != 0) {
                if (request.waiting > 0 && --request.waiting == 0) {
                    if (request.attempts == 1 && request.dispatched && config.moderator == Preference.ON) {
                        request.needsCheck = true;
                    } else {
                        request.waiting = -1;
                        SolitudeModeration.LOGGER.warn("Moderator feature {}: no reply after {} attempt(s)", feature, request.attempts);
                    }
                }
                continue;
            }
            if (delay > 0 || SolitudeModeration.checkingPlayer()) continue;
            request.attempts++;
            request.dispatched = false;
            request.waiting = request.attempts == 1 && config.moderator == Preference.ON ? FIRST_REPLY : REPLY_TIMEOUT;
            delay = COMMAND_GAP;
            actual.remove(feature);
            sending = feature;
            try {
                client.player.connection.sendCommand(feature.command());
                if (!request.dispatched) request.waiting = -1;
                SolitudeModeration.LOGGER.info("Moderator feature {} attempt {}: {}", feature, request.attempts,
                        request.dispatched ? "sent" : "cancelled by client");
            } finally {
                sending = null;
            }
        }
        tickCheck(client, config);
    }

    private void scheduleEntryRetry(int attempts) {
        if (attempts >= ENTRY_WAITS.length) {
            exit();
            SolitudeModeration.LOGGER.warn("Moderator entry retry limit reached");
            return;
        }
        entryRetry = true;
        modeAttempts = attempts;
        modeWait = ENTRY_WAITS[attempts];
        SolitudeModeration.LOGGER.warn("Server did not confirm /mod on; retrying in {} ticks", modeWait);
    }

    private void tickEntryRetry(Minecraft client, ModerationConfig config) {
        if (config.moderator != Preference.ON) {
            exit();
            return;
        }
        if (modeWait > 0 && --modeWait > 0) return;
        if (SolitudeModeration.checkingPlayer() || client.player == null) return;
        entryRetry = false;
        modeAttempts++;
        sendingEntryRetry = true;
        try {
            // Only the Fabric COMMAND callback starts the timer for a dispatched command.
            SolitudeModeration.LOGGER.info("Retrying moderator entry /mod on ({}/{})", modeAttempts, ENTRY_WAITS.length);
            client.player.connection.sendCommand("mod on");
            if (awaitingEntry == 0) clearCheck();
        } finally {
            sendingEntryRetry = false;
        }
    }

    private void tickCheck(Minecraft client, ModerationConfig config) {
        if (!flightNeedsCheck && requests.values().stream().noneMatch(r -> r.needsCheck)) {
            clearCheck();
            return;
        }
        if (config.moderator == Preference.ON) {
            if (modeWait > 0 && --modeWait > 0) return;
            if (modeAttempts < MODE_WAITS.length) {
                if (delay > 0 || SolitudeModeration.checkingPlayer()) return;
                // Group missing replies from the same burst behind a single mode check.
                if (modeAttempts == 0 && requests.values().stream().anyMatch(r -> r.attempts == 1 && r.waiting > 0)) return;
                modeWait = MODE_WAITS[modeAttempts++];
                delay = COMMAND_GAP;
                sendingCheck = true;
                try {
                    SolitudeModeration.LOGGER.info("No moderator reply; checking /mod on ({}/{})", modeAttempts, MODE_WAITS.length);
                    client.player.connection.sendCommand("mod on");
                } finally {
                    sendingCheck = false;
                }
                return;
            }
        }
        clearCheck();
        for (var request : requests.values()) {
            if (!request.needsCheck) continue;
            request.needsCheck = false;
            request.waiting = -1;
        }
        if (flightNeedsCheck) {
            flightNeedsCheck = false;
            waitingFlight = 0;
            applySpeed = false;
        }
        SolitudeModeration.LOGGER.warn("Moderator recheck stopped; unanswered toggles will not be repeated");
    }

    private void tickFlight(Minecraft client, ModerationConfig config) {
        if (flight != config.flight) {
            manualFlight = false;
            flight = config.flight;
            waitingFlight = 0;
            flightRetried = flightConfirmed = flightNeedsCheck = false;
            applyFlight = flight != Preference.KEEP;
            applySpeed = flight == Preference.ON;
        }
        if (speed != config.flightSpeed) {
            speed = config.flightSpeed;
            applySpeed = flight == Preference.ON;
        }
        // The tab list can lag a mode change or omit vanished moderators entirely.
        if (entryDelay > 0 || flight == Preference.KEEP || client.gameMode == null || !client.gameMode.getPlayerMode().isSurvival()) return;
        // mayfly is the server's permission. flying only tells us whether the player is airborne.
        boolean allowed = client.player.getAbilities().mayfly;
        boolean wanted = flight == Preference.ON;
        if (waitingFlight > 0) {
            if (allowed == wanted) {
                waitingFlight = 0;
                flightNeedsCheck = false;
            } else {
                if (flightNeedsCheck) return;
                if (--waitingFlight > 0) return;
                // /fly toggles. Only retry enabling once, after rechecking the live permission
                // and the server's own success message. Never repeat a disable command.
                if (!wanted || flightRetried || flightConfirmed) {
                    applySpeed = false;
                    SolitudeModeration.LOGGER.warn("Flight permission unchanged after /fly; no further commands");
                    return;
                }
                if (config.moderator == Preference.ON) {
                    flightNeedsCheck = true;
                    waitingFlight = REPLY_TIMEOUT;
                    return;
                }
                flightRetried = true;
                applyFlight = true;
            }
        }
        if (delay > 0 || SolitudeModeration.checkingPlayer()) return;
        if (applyFlight) {
            applyFlight = false;
            if (allowed != wanted) {
                waitingFlight = wanted && !flightRetried ? FIRST_REPLY : REPLY_TIMEOUT;
                sendFlight(client, "fly");
                return;
            }
        }
        if (applySpeed && allowed) {
            applySpeed = false;
            sendFlight(client, "flyspeed " + Math.clamp(speed, 0, 10));
        }
    }

    private void sendFlight(Minecraft client, String command) {
        delay = COMMAND_GAP;
        sendingFlight = true;
        try {
            client.player.connection.sendCommand(command);
            SolitudeModeration.LOGGER.info("Moderator flight: /{} (mayfly={})", command, client.player.getAbilities().mayfly);
        } finally {
            sendingFlight = false;
        }
    }
}
