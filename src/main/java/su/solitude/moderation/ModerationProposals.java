package su.solitude.moderation;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import su.solitude.moderation.Violation.Action;
import su.solitude.moderation.Violation.Penalty;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Local, one-use decisions. Never interpret a command embedded in a chat message as an approval. */
final class ModerationProposals {
    private static final long FIRST_CHECK = TimeUnit.SECONDS.toNanos(30);
    private static final long FINAL_CHECK = TimeUnit.MINUTES.toNanos(3);
    private static final long REPEAT_GAP = TimeUnit.SECONDS.toNanos(5);
    private static final long NEW_CHAT_GAP = TimeUnit.SECONDS.toNanos(3);
    private static final long SAME_CHAT_GAP = TimeUnit.SECONDS.toNanos(15);
    private static final long CHECK_LIMIT = TimeUnit.SECONDS.toNanos(10);
    static final String PREFIX = "/solitude-review ";
    private static final Pattern FORMATTING = Pattern.compile("(?i)§[0-9a-fk-orx]|\\p{Cf}");
    private static final Pattern SPACE = Pattern.compile("[\\p{Cc}\\p{Z}]+");
    private static final Pattern EDIT = Pattern.compile("(?i)^mod +([a-z0-9_]{1,16}) +(?:(warn)|((?:mute|ban)) +([1-9][0-9]{0,4}[smhd])) +(.+)$");
    final ModerationMemory memory = new ModerationMemory();
    final PlayerChecks checks = new PlayerChecks();
    private final LinkedHashMap<String, Proposal> proposals = new LinkedHashMap<>();
    // Checks without a proposal cannot be approved, learned or sent as a punishment.
    private final LinkedHashMap<PlayerChecks.Request, Long> detections = new LinkedHashMap<>();
    private final ArrayDeque<DetectionLink> detectionLinks = new ArrayDeque<>();
    private record DetectionLink(ClickEvent.SuggestCommand link, PlayerChecks.Request check,
                                 PenaltyRule rule, boolean card, int step) {}
    private record PendingClick(ChatScreen chat, EditBox input, String text, ClickEvent.SuggestCommand link) {}
    private PendingClick pendingClick;
    private final LinkedHashMap<String, LinkedHashMap<String, Proposal>> parked = new LinkedHashMap<>();
    private ClientPacketListener connection;
    private Proposal confirming;
    private Proposal editing;
    private ChatScreen editor;
    private SkinDraft skinDraft;

    void clear() {
        parked.clear();
        clearActive();
    }

    private void clearActive() {
        checks.clear();
        detections.clear();
        detectionLinks.clear();
        pendingClick = null;
        connection = null;
        confirming = null;
        editing = null;
        editor = null;
        skinDraft = null;
        proposals.clear();
    }

    void pause(String game) {
        if (!game.isEmpty()) {
            proposals.values().removeIf(p -> !p.shown || p.resolved);
            if (!proposals.isEmpty()) parked.put(game, new LinkedHashMap<>(proposals));
        }
        clearActive();
    }

    void resume(String game, Minecraft client) {
        var saved = parked.remove(game);
        if (saved == null) return;
        connection = client.getConnection();
        proposals.putAll(saved);
    }

    void disconnect(ModerationConfig config) {
        var missed = new HashSet<String>();
        var supported = new HashSet<String>();
        int declined = 0;
        var groups = new java.util.ArrayList<>(parked.values());
        groups.add(proposals);
        for (var group : groups) for (var p : group.values()) {
            if (!p.shown || config.isStaff(p.name)) continue;
            if (config.learningEnabled && p.key != null && !p.declined) {
                if (p.repeated || p.observed != null) {
                    memory.observe(p.key, p.repeated, p.observed == p.recorded ? null : p.observed);
                    supported.add(p.key);
                } else if (!p.resolved) missed.add(p.key);
                else supported.add(p.key);
            }
            if (!p.resolved) {
                p.declined = true;
                p.close();
                declined++;
            }
        }
        missed.removeAll(supported);
        memory.reviewMissed(missed);
        if (declined > 0) SolitudeModeration.LOGGER.info("Auto-declined {} unanswered proposals at disconnect", declined);
        clear();
    }

    int pendingCount() {
        return (int) proposals.values().stream().filter(p -> p.shown && !p.resolved).count();
    }

    void showPending(Minecraft client) {
        if (!SolitudeModeration.inGame() || client.getConnection() != connection) return;
        client.gui.setScreen(new ChatScreen("", false));
        showPage(client, null);
    }

    private void showPage(Minecraft client, String start) {
        // Keep older decisions reachable even when the vanilla chat buffer wraps.
        int shown = 0;
        for (var entry : proposals.entrySet()) {
            if (start != null && !entry.getKey().equals(start)) continue;
            start = null;
            var p = entry.getValue();
            if (!p.shown || p.resolved) continue;
            if (shown++ == 5) {
                client.gui.hud.getChat().addClientSystemMessage(button("Ещё предложения", ChatFormatting.AQUA,
                        "more " + entry.getKey(), "Показать следующие предложения"));
                break;
            }
            show(client, SolitudeModeration.settings(), p, entry.getKey());
        }
    }

    void excludeStaff(ModerationConfig config) {
        detections.keySet().removeIf(check -> config.isStaff(check.name));
        detectionLinks.removeIf(d -> config.isStaff(d.check.name));
        for (var group : parked.values()) group.values().removeIf(p -> config.isStaff(p.name));
        for (var p : proposals.values()) if (config.isStaff(p.name)) checks.invalidate(p.name);
        proposals.values().removeIf(p -> config.isStaff(p.name));
        if (editing != null && config.isStaff(editing.name)) {
            editing = null;
            editor = null;
        }
    }

    void rulesChanged(ModerationConfig config) {
        detectionLinks.removeIf(d -> !config.rules.contains(d.rule));
        proposals.values().removeIf(p -> !config.rules.contains(p.rule));
        for (var group : parked.values()) group.values().removeIf(p -> !config.rules.contains(p.rule));
        if (editing != null && !config.rules.contains(editing.rule)) {
            editing = null;
            editor = null;
        }
    }

    Penalty offer(Minecraft client, ModerationConfig config, UUID speaker, String name, Violation kind, String evidence) {
        return offer(client, config, speaker, name, config.rule(kind), evidence);
    }

    Penalty offer(Minecraft client, ModerationConfig config, UUID speaker, String name, PenaltyRule rule, String evidence) {
        return offer(client, config, speaker, name, rule, evidence, null);
    }

    static PlayerInfo online(ClientPacketListener current, String name) {
        var info = current.getPlayerInfo(name);
        if (info != null) return info;
        for (var candidate : current.getOnlinePlayers()) {
            if (candidate.getProfile().name().equalsIgnoreCase(name)) return candidate;
        }
        return null;
    }

    void openSkin(Minecraft client, PlayerInfo player, ModerationConfig config) {
        var profile = player.getProfile();
        String name = profile.name();
        if (!SolitudeModeration.inGame() || config.isStaff(name) || !SolitudeModeration.validUsername(name)
                || client.player == null || profile.id().equals(client.player.getUUID())
                || client.getConnection() == null || client.getConnection().getPlayerInfo(profile.id()) != player) return;
        if (connection != client.getConnection()) {
            if (connection != null) disconnect(config);
            connection = client.getConnection();
        }
        var request = config.useServerHistory ? checks.request(profile.id(), name, config, true) : null;
        var draft = new SkinDraft(player, request);
        client.gui.setScreen(draft);
        skinDraft = draft;
        if (request != null && request.finished == 0) status(client, "Проверяю варны за скин · " + name + "…");
        updateSkin(client, config, System.nanoTime());
    }

    private void updateSkin(Minecraft client, ModerationConfig config, long now) {
        var draft = skinDraft;
        if (draft == null) return;
        var profile = draft.player.getProfile();
        String name = profile.name();
        if (client.gui.screen() != draft || !draft.blank() || config.isStaff(name)
                || connection.getPlayerInfo(profile.id()) != draft.player) {
            skinDraft = null;
            return;
        }
        var request = draft.request;
        if (request != null && request.finished == 0 && now - draft.opened < TimeUnit.SECONDS.toNanos(8)) return;
        skinDraft = null;
        var history = request == null || request.finished == 0 ? null : request.result;
        boolean repeat = history != null && history.skinWarned(LocalDateTime.now(ZoneOffset.ofHours(config.serverUtcOffset)));
        if (history == null || history.penalties() == null) {
            status(client, request != null && request.needsModerator ? "Для проверки нужен /mod on. Подготовлен варн."
                    : "История не проверена. Подготовлен варн, проверь вручную.");
        } else if (repeat) status(client, "Есть действующий варн за скин или 4.7. Проверь, прошла ли минута и сменил ли игрок скин.");
        draft.fill("/mod " + name + (repeat ? " ban 1d " + PlayerHistory.SKIN_BAN : " warn " + PlayerHistory.SKIN_WARNING));
    }

    private static final class SkinDraft extends ChatScreen {
        final PlayerInfo player;
        final PlayerChecks.Request request;
        final long opened = System.nanoTime();

        SkinDraft(PlayerInfo player, PlayerChecks.Request request) {
            super("", false);
            this.player = player;
            this.request = request;
        }

        boolean blank() { return input.getValue().isEmpty(); }
        void fill(String command) {
            initial = command;
            insertText(command, true);
        }
    }

    Penalty offer(Minecraft client, ModerationConfig config, UUID speaker, String name, PenaltyRule rule,
                  String evidence, ChatContext.Excerpt chat) {
        return offer(client, config, speaker, name, rule, evidence, chat, false, 0);
    }

    Penalty offerCard(Minecraft client, ModerationConfig config, String name) {
        return offer(client, config, null, name, config.rule(Violation.CONTACTS),
                "[Номер банковской карты скрыт]", null, true, 0);
    }

    boolean offerAfk(Minecraft client, ModerationConfig config, UUID target, String name, long start) {
        return target != null && offer(client, config, target, name, config.rule(Violation.AFK), "AFK", null, false, start) != null;
    }

    private Penalty offer(Minecraft client, ModerationConfig config, UUID speaker, String name, PenaltyRule rule,
                          String evidence, ChatContext.Excerpt chat, boolean card, long afkStart) {
        boolean manual = evidence == null;
        if ((!manual && !config.proposalsEnabled) || !SolitudeModeration.inGame()
                || !SolitudeModeration.validUsername(name) || config.isStaff(name) || client.getConnection() == null) return null;
        if (rule == null || !rule.enabled()) return null;
        var current = client.getConnection();
        var info = speaker == null ? online(current, name) : current.getPlayerInfo(speaker);
        if (info == null || !info.getProfile().name().equalsIgnoreCase(name)) return null;
        name = info.getProfile().name();
        UUID target = info.getProfile().id();
        if (target.equals(client.player.getUUID()) || name.equalsIgnoreCase(client.player.getGameProfile().name())) return null;
        if (connection != current) {
            if (connection != null) disconnect(config);
            connection = current;
        }
        long now = System.nanoTime();
        Proposal replace = null;
        for (var existing : proposals.reversed().values()) {
            if (!existing.target.equals(target) || !existing.rule.id().equals(rule.id())) continue;
            long age = now - existing.created;
            if (existing.shown && existing.key != null && !existing.declined && age >= REPEAT_GAP && (age < FINAL_CHECK || !existing.resolved)) {
                existing.repeated = true;
            }
            if (existing.resolved && now - existing.closed < TimeUnit.SECONDS.toNanos(4)) return null;
            if (!existing.resolved) {
                if (card == existing.card) {
                    if (chat == null || existing.chat == null || !existing.shown) return null;
                    boolean same = existing.chat.evidence().equalsIgnoreCase(evidence);
                    if (age < (same ? SAME_CHAT_GAP : NEW_CHAT_GAP)) return null;
                }
                replace = existing;
            }
            break;
        }
        if (editing != null && editing.target.equals(target) && editing.rule.id().equals(rule.id())) return null;
        String exampleId = chat != null && chat.replyOnly() ? rule.id() + ":reply" : rule.id();
        boolean afk = rule.trigger() == Violation.AFK;
        // A shared placeholder must never learn a dismissal for every player.
        String key = !manual && !afk && !card && config.learningEnabled ? ModerationMemory.example(exampleId, speaker, evidence) : null;
        int step = memory.step(target, rule);
        Penalty penalty = memory.suggest(key, rule.plan().steps().get(step));
        if (penalty == null) return null;
        if (card) penalty = penalty.forCard();
        // Keep follow-up checks, but only the newest prompt may dispatch a command.
        if (replace != null) replace.close();
        String text = manual ? "Выбрано вручную" : plain(evidence, 180);
        var proposal = new Proposal(target, name, rule, penalty, key, step,
                (manual || afk ? "" : speaker == null ? "Чат: " : "Войс: ") + text, chat, now, card);
        proposal.afkStart = afkStart;
        if (!manual) proposal.check = checks.request(target, name, config);
        proposals.put(UUID.randomUUID().toString(), proposal);
        return penalty;
    }

    private static String plain(String value, int limit) {
        String text = SPACE.matcher(FORMATTING.matcher(value).replaceAll("")).replaceAll(" ").strip();
        return text.codePointCount(0, text.length()) > limit ? text.substring(0, text.offsetByCodePoints(0, limit)) + "…" : text;
    }

    PlayerChecks.Request detect(Minecraft client, ModerationConfig config, UUID target, String name) {
        if (!config.playerChecks || !SolitudeModeration.gameActive() || client.getConnection() == null || client.player == null
                || !SolitudeModeration.validUsername(name) || config.isStaff(name)) return null;
        var info = target == null ? online(client.getConnection(), name) : client.getConnection().getPlayerInfo(target);
        if (info == null || !info.getProfile().name().equalsIgnoreCase(name) || info.getProfile().id().equals(client.player.getUUID())) return null;
        var check = checks.request(info.getProfile().id(), info.getProfile().name(), config, true);
        if (check != null && !check.reported) detections.putIfAbsent(check, System.nanoTime());
        return check;
    }

    // The red chat line is rendered before the menu reply. Reuse its exact click event
    // for duplicate lines so all of them resolve to the checked step of this case.
    ClickEvent.SuggestCommand chatLink(String name, PenaltyRule rule, Penalty suggested, boolean card, boolean hint) {
        var client = Minecraft.getInstance();
        var config = SolitudeModeration.settings();
        if (!hint) for (var p : proposals.reversed().values()) {
            if (!p.name.equalsIgnoreCase(name) || !p.rule.id().equals(rule.id()) || p.resolved || p.card != card) continue;
            if (config.playerChecks && (p.check == null || p.shown && !checks.cached(p.check, config))) break;
            if (p.originalLink == null) p.originalLink = new ClickEvent.SuggestCommand(
                    SolitudeModeration.detectionCommandFor(p.name, p.penalty, p.rule));
            return p.originalLink;
        }
        var check = detect(client, config, null, name);
        int step = -1;
        if (suggested == null) {
            var info = client.getConnection() == null ? null : online(client.getConnection(), name);
            step = info == null ? 0 : memory.step(info.getProfile().id(), rule);
            suggested = rule.plan().steps().get(step);
            if (card) suggested = suggested.forCard();
        }
        var link = new ClickEvent.SuggestCommand(SolitudeModeration.detectionCommandFor(name, suggested, rule));
        if (check != null) {
            detectionLinks.addLast(new DetectionLink(link, check, rule, card, step));
            if (detectionLinks.size() > 256) detectionLinks.removeFirst();
        }
        return link;
    }

    private String checkedCommand(ClickEvent.SuggestCommand link, boolean requireCheck) {
        for (var p : proposals.values()) {
            if (link != p.originalLink) continue;
            if (requireCheck && (p.resolved || !p.shown || p.check == null || !onlineTarget(p.check))) return null;
            return SolitudeModeration.detectionCommandFor(p.name, p.penalty, p.rule);
        }
        for (var d : detectionLinks) if (link == d.link) {
            var config = SolitudeModeration.settings();
            if (!onlineTarget(d.check) || config.isStaff(d.check.name)) return null;
            if (config.useServerHistory && d.step >= 0) {
                var now = LocalDateTime.now(ZoneOffset.ofHours(config.serverUtcOffset));
                int step = d.check.result.step(d.rule, config.rules, now);
                if (step > d.step) {
                    var penalty = d.rule.plan().steps().get(step);
                    return SolitudeModeration.detectionCommandFor(d.check.name, d.card ? penalty.forCard() : penalty, d.rule);
                }
            }
            return link.command();
        }
        return requireCheck ? null : link.command();
    }

    boolean historyLink(ClickEvent.SuggestCommand link) {
        for (var p : proposals.values()) if (link == p.originalLink) return p.check != null;
        for (var d : detectionLinks) if (link == d.link) return true;
        return false;
    }

    private boolean checking(ClickEvent.SuggestCommand link) {
        for (var p : proposals.values()) {
            if (link == p.originalLink) return p.check != null && !p.shown && !p.resolved;
        }
        for (var d : detectionLinks) if (link == d.link) return detections.containsKey(d.check);
        return false;
    }

    void insertChecked(ChatScreen chat, ClickEvent.SuggestCommand link, boolean requireCheck) {
        pendingClick = null;
        if (checking(link)) {
            if (chat.getFocused() instanceof EditBox input) pendingClick = new PendingClick(chat, input, input.getValue(), link);
            return;
        }
        String command = checkedCommand(link, requireCheck);
        if (command != null) chat.insertText(command, true);
    }

    private boolean onlineTarget(PlayerChecks.Request check) {
        var player = connection == null ? null : connection.getPlayerInfo(check.target);
        return player != null && player.getProfile().name().equals(check.name);
    }

    private void updateDetections(Minecraft client, ModerationConfig config, long now) {
        if (detections.isEmpty() && pendingClick == null) return;
        var serverNow = LocalDateTime.now(ZoneOffset.ofHours(config.serverUtcOffset));
        detections.entrySet().removeIf(entry -> {
            var check = entry.getKey();
            if (!config.playerChecks || check.reported || config.isStaff(check.name) || !onlineTarget(check)) return true;
            if (check.finished == 0 && now - entry.getValue() < CHECK_LIMIT) return false;
            check.reported = true;
            var warning = check.needsModerator ? "Для проверки нужен /mod on" : check.result.warning(serverNow);
            if (config.checkSummary || !warning.isEmpty()) {
                var message = Component.literal("[Мод] " + check.name).withStyle(ChatFormatting.AQUA);
                if (config.checkSummary) message.append(Component.literal(" · " + check.result.activeSummary(serverNow)).withStyle(ChatFormatting.DARK_AQUA));
                if (!warning.isEmpty()) message.append(Component.literal(" · " + warning).withStyle(ChatFormatting.RED));
                client.gui.hud.getChat().addClientSystemMessage(message);
            }
            return true;
        });
        var click = pendingClick;
        if (click == null) return;
        if (client.gui.screen() != click.chat || click.chat.getFocused() != click.input || !click.input.getValue().equals(click.text)) {
            pendingClick = null;
        } else if (!checking(click.link)) insertChecked(click.chat, click.link, true);
    }

    void serverPenalty(Minecraft client, ServerPenalty notice) {
        if (connection == null || connection != client.getConnection()) return;
        detectionLinks.removeIf(d -> d.check.name.equalsIgnoreCase(notice.target()));
        detections.keySet().removeIf(check -> check.name.equalsIgnoreCase(notice.target()));
        checks.invalidate(notice.target());
        long now = System.nanoTime();
        // Attribute a notice only to the newest matching case. A ban can already have removed the player.
        for (var p : proposals.reversed().values()) {
            if (!p.name.equalsIgnoreCase(notice.target()) || p.resolved && now - p.closed >= FINAL_CHECK
                    || !notice.matches(p.rule.trigger(), p.expectedReason)) continue;
            var online = connection.getPlayerInfo(p.name);
            if (p.declined || online != null && !p.target.equals(online.getProfile().id())) return;
            p.observed = notice.action();
            if (!p.resolved) p.close();
            if (p.finalCheck) memory.observe(p.key, p.repeated, p.observed);
            return;
        }
    }

    private boolean finished(Proposal p, long now) {
        long age = now - p.created;
        if (p.key == null || p.declined || !p.shown) return p.resolved && now - p.closed >= REPEAT_GAP;
        if (!p.finalCheck && ((!p.firstCheck && age >= FIRST_CHECK) || age >= FINAL_CHECK)) {
            // Only apply new evidence: a newer case may already have updated the same example.
            memory.observe(p.key, p.repeated, p.observed == p.recorded ? null : p.observed);
            p.repeated = false;
            p.recorded = p.observed;
            p.firstCheck = true;
            p.finalCheck = age >= FINAL_CHECK;
        }
        return p.finalCheck && p.resolved && now - p.closed >= REPEAT_GAP;
    }

    // Defer until after the original message has been added, outside the server chat hook.
    void tick(Minecraft client) {
        if (!SolitudeModeration.inGame() || client.getConnection() == null) return;
        if (connection != client.getConnection()) {
            if (connection != null) disconnect(SolitudeModeration.settings());
            connection = client.getConnection();
        }
        long now = System.nanoTime();
        if (editing != null && (editor != client.gui.screen() || editing.resolved)) {
            editor = null;
            editing = null;
        }
        proposals.values().removeIf(p -> finished(p, now));
        var config = SolitudeModeration.settings();
        var needed = new HashSet<PlayerChecks.Request>();
        for (var p : proposals.values()) {
            if (p.shown || p.resolved || p.check == null || p.check.finished != 0) continue;
            if (now - p.created < CHECK_LIMIT) needed.add(p.check);
        }
        updateSkin(client, config, now);
        checks.tick(client, config, needed, detections.keySet(), skinDraft == null ? null : skinDraft.request);
        updateSkin(client, config, now);
        for (var entry : proposals.entrySet()) {
            Proposal p = entry.getValue();
            if (p.shown || p.resolved) continue;
            if (p.check != null && p.check.finished == 0 && needed.contains(p.check)) continue;
            var serverNow = LocalDateTime.now(ZoneOffset.ofHours(config.serverUtcOffset));
            if (p.check != null) {
                var info = connection.getPlayerInfo(p.target);
                if (info == null || !info.getProfile().name().equals(p.name) || config.isStaff(p.name)) { p.close(); continue; }
                // Never add the local count to the server count: our own warnings appear in both.
                int serverStep = config.useServerHistory ? p.check.result.step(p.rule, config.rules, serverNow) : 0;
                if (serverStep > p.step) {
                    var penalty = memory.suggest(p.key, p.rule.plan().steps().get(serverStep));
                    if (penalty == null) { p.close(); continue; }
                    if (p.card) penalty = penalty.forCard();
                    p.step = serverStep;
                    p.penalty = penalty;
                    p.expectedReason = penalty.reason();
                    p.adjusted = true;
                }
            }
            if (p.afkStart != 0 && !SolitudeModeration.afkReady(p.target, p.afkStart, p.penalty.minutes())) {
                p.close();
                continue;
            }
            p.shown = true;
            if (p.check != null) p.check.reported = true;
            show(client, config, p, entry.getKey());
        }
        updateDetections(client, config, now);
    }

    private void show(Minecraft client, ModerationConfig config, Proposal p, String id) {
            var serverNow = LocalDateTime.now(ZoneOffset.ofHours(config.serverUtcOffset));
            String context = memory.context(p.key);
            String reason = p.penalty.reason();
            if (!p.rule.name().equals(p.rule.trigger().label) && !p.rule.name().equals(reason)) {
                reason = p.rule.name() + " · " + reason;
            }
            var link = SolitudeModeration.detectionLink(Style.EMPTY, p.name, p.penalty, p.rule);
            var prompt = Component.empty().append(Component.literal("[Мод] ").setStyle(link.withColor(ChatFormatting.AQUA)))
                    .append(Component.literal(p.name).setStyle(SolitudeModeration.nickLink(Style.EMPTY, p.name)
                            .withColor(ChatFormatting.YELLOW).withBold(true)))
                    .append(Component.literal(" · " + reason).setStyle(link.withColor(ChatFormatting.WHITE)));
            if (p.chat != null && p.chat.question() != null) {
                var q = p.chat.question();
                prompt.append(Component.literal("\nВопрос · " + q.name() + ": " + plain(q.text(), 90)).withStyle(ChatFormatting.DARK_AQUA));
            }
            String evidence = p.rule.trigger() == Violation.AFK && p.evidence.equals("AFK") ? p.penalty.afkEvidence() : p.evidence;
            prompt.append(Component.literal("\n" + evidence).setStyle(link.withColor(ChatFormatting.GRAY)));
            if (p.chat != null) prompt.append(" ").append(button("Контекст", ChatFormatting.AQUA, "context " + id,
                    "Показать соседние реплики и сообщения игрока до и после срабатывания"));
            if (!context.isEmpty()) prompt.append(Component.literal("\n" + context).withStyle(ChatFormatting.DARK_AQUA));
            if (p.check != null) {
                PlayerHistory history = p.check.result;
                if (config.checkSummary) {
                    prompt.append(Component.literal("\n" + history.summary(serverNow)).withStyle(ChatFormatting.DARK_AQUA));
                    if (history.penalties() != null) prompt.append(" ").append(button("История", ChatFormatting.AQUA, "history0 " + id, "Показать наказания"));
                    if (history.reports() != null) prompt.append(" ").append(button("Жалобы", ChatFormatting.AQUA, "reports0 " + id, "Показать жалобы с первой страницы"));
                } else if (history.penalties() == null) prompt.append(Component.literal("\nИстория недоступна").withStyle(ChatFormatting.GRAY));
                String warning = history.warning(serverNow);
                if (p.check.needsModerator) warning = "Для проверки нужен /mod on";
                if (!warning.isEmpty()) prompt.append(Component.literal("\n" + warning).withStyle(ChatFormatting.RED));
                if (p.adjusted) prompt.append(Component.literal("\nПовтор по истории сервера · за " + p.rule.plan().hours() + " ч").withStyle(ChatFormatting.YELLOW));
            }
            prompt.append(actions(p, id));
            client.gui.hud.getChat().addClientSystemMessage(prompt);
    }

    private static Component actions(Proposal p, String id) {
        String command = "/" + p.penalty.command(p.name);
        String action = p.rule.plan().actionLabel(p.step, p.penalty);
        Violation kind = p.rule.trigger();
        if (!kind.range.isEmpty() && p.penalty.action() == kind.preset.action()) action += " (" + kind.range + ")";
        return Component.literal("\n" + action + " ").withStyle(ChatFormatting.GOLD)
                .append(button("Подтвердить", ChatFormatting.GREEN, "yes " + id, "Отправить: " + command))
                .append(" ").append(button("Изменить", ChatFormatting.YELLOW, "edit " + id,
                        "Вставить в чат: " + SolitudeModeration.detectionCommandFor(p.name, p.penalty, p.rule)))
                .append(" ").append(button("Отклонить", ChatFormatting.RED, "no " + id, "Отклонить предложение"));
    }

    private static Component button(String label, ChatFormatting color, String request, String hint) {
        // Chat actions always use the client's own font, hit testing and tooltips, independently of themes.
        return Component.literal("[" + label + "]").withStyle(style -> style.withColor(color)
                .withClickEvent(new ClickEvent.SuggestCommand(PREFIX + request))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hint))));
    }

    boolean click(Minecraft client, ChatScreen chat, Style style) {
        if (style == null || !(style.getClickEvent() instanceof ClickEvent.SuggestCommand event)
                || !event.command().startsWith(PREFIX)) return false;
        String[] parts = event.command().substring(PREFIX.length()).split(" ", 2);
        if (parts.length != 2 || client.gui.screen() != chat || !SolitudeModeration.inGame()) return true;
        Proposal p = proposals.get(parts[1]);
        if (parts[0].equals("more") && p != null && connection == client.getConnection()) {
            showPage(client, parts[1]);
            return true;
        }
        if (p != null && p.observed != null && connection == client.getConnection() && SolitudeServer.isCurrent(client)) {
            status(client, "Уже выдано: " + p.name + " · " + p.observed.label + ". Команда не отправлена.");
            return true;
        }
        if (p == null || !p.shown || p.resolved || SolitudeModeration.isStaff(p.name)
                || client.player == null
                || connection != client.getConnection() || !SolitudeServer.isCurrent(client)) {
            status(client, "Предложение уже закрыто или устарело.");
            return true;
        }
        if (parts[0].equals("context") && p.chat != null) {
            var detail = Component.literal("[Мод] Контекст · " + p.name).withStyle(ChatFormatting.AQUA);
            for (var line : p.chat.lines()) {
                boolean hit = line == p.chat.current();
                var color = hit ? ChatFormatting.RED : line.author().equals(p.target) ? ChatFormatting.YELLOW : ChatFormatting.GRAY;
                detail.append(Component.literal((hit ? "\n▸ " : "\n  ") + line.name() + ": " + plain(line.text(), 180)).withStyle(color));
            }
            client.gui.hud.getChat().addClientSystemMessage(detail.append(actions(p, parts[1])));
            return true;
        }
        if (p.check != null && parts[0].matches("(?:history|reports)[0-9]{1,2}")) {
            boolean reports = parts[0].startsWith("reports");
            int offset = Integer.parseInt(parts[0].substring(7));
            var rows = reports ? p.check.result.reports() : p.check.result.penalties();
            if (rows == null || offset > rows.size()) return true;
            var detail = Component.literal("[Мод] " + (reports ? "Жалобы (стр. 1)" : "История") + " · " + p.name).withStyle(ChatFormatting.AQUA);
            if (rows.isEmpty()) detail.append(" · Нет записей");
            int end = Math.min(rows.size(), offset + 4);
            for (var row : rows.subList(offset, end)) detail.append(Component.literal("\n" + row.details()).withStyle(ChatFormatting.GRAY));
            if (end < rows.size()) detail.append(" ").append(button("Ещё", ChatFormatting.AQUA, (reports ? "reports" : "history") + end + " " + parts[1], "Следующие записи"));
            client.gui.hud.getChat().addClientSystemMessage(detail.append(actions(p, parts[1])));
            return true;
        }
        if (parts[0].equals("no")) {
            p.close();
            p.declined = true;
            memory.decide(p.target, p.rule, p.step, p.key, null, false);
            status(client, "Отклонено: " + p.name + " · " + p.rule.name());
            return true;
        }
        var info = connection.getPlayerInfo(p.target);
        if (info == null || !info.getProfile().name().equals(p.name) || p.target.equals(client.player.getUUID())) {
            status(client, "Игрок «" + p.name + "» больше не в сети. Команда не отправлена.");
            return true;
        }
        if (parts[0].equals("edit")) {
            editing = p;
            editor = chat;
            chat.insertText(SolitudeModeration.detectionCommandFor(p.name, p.penalty, p.rule), true);
        } else if (parts[0].equals("yes")) {
            // Only dispatch the local penalty shown in the tooltip, never chat text or an editable template.
            String command = p.penalty.command(p.name);
            confirming = p;
            try {
                connection.sendCommand(command);
                if (confirming != null) status(client, "Отправка отменена или команда изменена: /" + command);
            } finally {
                confirming = null;
            }
        }
        return true;
    }

    void commandSent(Minecraft client, String command) {
        checks.commandSent(command);
        if (confirming != null) {
            Proposal sent = confirming;
            if (!sent.penalty.command(sent.name).equals(command)) return;
            confirming = null;
            sent.close();
            memory.decide(sent.target, sent.rule, sent.step, sent.key, sent.penalty, false);
            if (sent.afkStart != 0) SolitudeModeration.afkAccepted(sent.target, sent.afkStart, sent.step, sent.rule.plan());
            status(client, "Отправлено: /" + command);
            return;
        }
        Proposal p = editing;
        if (p == null || p.resolved || connection != client.getConnection() || client.gui.screen() != editor
                || !SolitudeServer.isCurrent(client)) return;
        var match = EDIT.matcher(command.strip());
        if (!match.matches() || !match.group(1).equalsIgnoreCase(p.name)) return;
        editing = null;
        editor = null;
        var info = connection.getPlayerInfo(p.target);
        if (info == null || !info.getProfile().name().equals(p.name)) return;
        Action action = match.group(2) != null ? Action.WARN : match.group(3).equalsIgnoreCase("ban") ? Action.BAN : Action.MUTE;
        String duration = action == Action.WARN ? "" : match.group(4).toLowerCase(java.util.Locale.ROOT);
        Penalty sent = new Penalty(action, duration, match.group(5).strip());
        if (!sent.valid()) return;
        p.close();
        p.expectedReason = sent.reason();
        memory.decide(p.target, p.rule, p.step, p.key, sent, !sent.equals(p.penalty));
        if (p.afkStart != 0 && sent.action() == p.penalty.action()) SolitudeModeration.afkAccepted(p.target, p.afkStart, p.step, p.rule.plan());
    }

    private static void status(Minecraft client, String message) {
        client.gui.hud.getChat().addClientSystemMessage(Component.literal("[Мод] " + message).withStyle(ChatFormatting.AQUA));
    }

    private static final class Proposal {
        final UUID target;
        final String name;
        final PenaltyRule rule;
        Penalty penalty;
        PlayerChecks.Request check;
        ClickEvent.SuggestCommand originalLink;
        final String key;
        int step;
        final String evidence;
        final ChatContext.Excerpt chat;
        final long created;
        boolean shown, resolved, declined, firstCheck, finalCheck, repeated, adjusted;
        String expectedReason;
        Action observed, recorded;
        long closed, afkStart;

        final boolean card;

        Proposal(UUID target, String name, PenaltyRule rule, Penalty penalty, String key, int step, String evidence,
                 ChatContext.Excerpt chat, long created, boolean card) {
            this.target = target;
            this.name = name;
            this.rule = rule;
            this.penalty = penalty;
            this.expectedReason = penalty.reason();
            this.key = key;
            this.step = step;
            this.evidence = evidence;
            this.chat = chat;
            this.created = created;
            this.card = card;
        }

        void close() {
            resolved = true;
            closed = System.nanoTime();
        }
    }
}
