package su.solitude.moderation;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SolitudeModeration implements ClientModInitializer {
    static final Logger LOGGER = LoggerFactory.getLogger("Solitude Moderation");
    private static volatile ModerationConfig config;
    private static volatile String game = "";
    private static KeyMapping toggleKey;
    private static ChatRules chatRules;
    private static SkinScreen.BrowseState skinBrowse = new SkinScreen.BrowseState();
    private static final AfkDetector AFK = new AfkDetector();
    private static final SkinWatch SKINS = new SkinWatch();
    private static final VoiceModeration VOICE = new VoiceModeration();
    private static final ChatAbuseDetector CHAT_ABUSE = new ChatAbuseDetector();
    private static final ChatContext CHAT_CONTEXT = new ChatContext();
    private static final ModerationProposals PROPOSALS = new ModerationProposals();
    private static final ModFunctions FUNCTIONS = new ModFunctions();
    private static boolean vanishActionbarVisible;
    private static final TextColor RED = TextColor.fromLegacyFormat(ChatFormatting.RED);
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern SERVER_CHAT = Pattern.compile("^([^▸\\r\\n]+)▸\\s*(.*)$", Pattern.DOTALL);
    private static final Pattern HEADER_NAME = Pattern.compile("(?<![A-Za-z0-9_])[A-Za-z0-9_]{1,16}(?![A-Za-z0-9_])");
    private static final Pattern HEADER_DECORATION = Pattern.compile("(?i)§[0-9a-fk-orx]|\\[[^\\]\\r\\n]{1,32}]");
    private static final Pattern REPORT = Pattern.compile("^\\s*(?:\\[?\\d{1,2}:\\d{2}:\\d{2}\\]?\\h*\\|?\\h*)?"
            + "(?:⚑\\h*)?Новая\\h+жалоба\\h+#\\d+\\h+на\\h+(?<target>(?:\uFFFC\\h*)?(?<nick>[A-Za-z0-9_]{1,16}))(?=\\s|$)");

    @Override
    public void onInitializeClient() {
        GlassSurface.register();
        MaterialSurface.register();
        apply(ModerationConfig.load());
        PROPOSALS.memory.load();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> registerToggle(dispatcher));
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            if (!config.toggleCommand.equalsIgnoreCase("/" + command.strip())) return true;
            toggle(Minecraft.getInstance());
            return false;
        });
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (!inGame()) {
                PROPOSALS.checks.allowManualMenu(command);
                return;
            }
            FUNCTIONS.commandSent(command, config);
            PROPOSALS.commandSent(Minecraft.getInstance(), command);
        });
        // Read live replies before HUD filtering, timestamping and repeat folding. This also covers the action bar.
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (gameActive()) PROPOSALS.checks.message(message.getString());
            if (FUNCTIONS.listening() && inGame()) {
                FUNCTIONS.message(displayText(message), config);
            }
            return true;
        });
        AFK.history.load();

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("solitude_moderation", "controls"));
        KeyMapping openSettings = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.solitude_moderation.settings", InputConstants.Type.KEYBOARD, InputConstants.KEY_M, category));
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.solitude_moderation.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_U, category));

        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            VOICE.prepareModels(config);
            if (enabled()) SolitudeServer.pin(client);
            if (FabricLoader.getInstance().isModLoaded("plasmovoice")) {
                try {
                    PlasmoVoiceHook.register();
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.warn("Could not register the Plasmo Voice integration", e);
                }
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (client.gui.screen() instanceof ModerationSettingsScreen settings) settings.autosave(true);
            PROPOSALS.disconnect(config);
            AFK.reset();
            VOICE.stop();
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> leaveGame());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            PROPOSALS.disconnect(config);
            PROPOSALS.checks.resetMenus();
            StaffRoster.clear();
            skinBrowse = new SkinScreen.BrowseState();
            HighlightSound.stopSkin(client);
            SKINS.reset();
            SimpleVoiceReception.disconnect();
            leaveGame();
        });
        GlassUi hudUi = new GlassUi();
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("solitude_moderation", "moderation"), (graphics, delta) -> {
                    Minecraft client = Minecraft.getInstance();
                    if (!gameActive() || client.gui.screen() instanceof ModerationSettingsScreen) return;
                    boolean chatOpen = client.gui.screen() instanceof ChatScreen;
                    double mouseX = chatOpen ? client.mouseHandler.getScaledXPos(client.getWindow()) : -1;
                    double mouseY = chatOpen ? client.mouseHandler.getScaledYPos(client.getWindow()) : -1;
                    UiTheme theme = config.themes.current();
                    boolean styled = theme.styledControls();
                    if (styled) hudUi.begin(graphics, theme, false, false, 1);
                    try {
                        var afk = AFK.render(graphics, config.afkHud, false, mouseX, mouseY);
                        var voice = VOICE.render(client, graphics, config, false, mouseX, mouseY);
                        var vanish = renderVanish(client, graphics, config.vanishHud);
                        var loader = GlassUi.loader(graphics);
                        if (theme.loadingIndicatorEnabled() && loader != null && client.gui.screen() == null && (checkingPlayer() || loadingVoice()))
                            loader.loadingHud(graphics,afk,voice,vanish);
                    } finally {
                        if (styled) hudUi.end(graphics);
                    }
                });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.gui.screen() instanceof ModerationSettingsScreen settings) settings.autosave(false);
            if (toggleKey.consumeClick() && client.gui.screen() == null && client.player != null) toggle(client);
            if (openSettings.consumeClick() && client.gui.screen() == null && client.player != null) {
                client.gui.setScreen(settingsScreen(null));
            }
            if (!enabled()) return;
            if (VoiceModels.failed()) VOICE.prepareModels(config);
            updateGame(client);
            SKINS.tick(client, config);
            if (game.isEmpty()) return;
            FUNCTIONS.tick(client, config);
            AFK.tick(client, config);
            CHAT_CONTEXT.expire(System.nanoTime());
            VOICE.tick(client, config, chatRules, PROPOSALS);
            PROPOSALS.tick(client);
        });
    }

    static boolean enabled() {
        return config != null && config.enabled;
    }

    static ModerationConfig settings() { return config; }

    public static boolean openCheckMenu(ClientPacketListener source, ClientboundOpenScreenPacket packet) {
        return PROPOSALS.checks.open(source, packet);
    }

    public static boolean closeCheckMenu(ClientPacketListener source, int id) {
        return PROPOSALS.checks.closed(source, id);
    }

    // Voice callbacks run off-thread. Only the client thread reads the scoreboard and TAB.
    static boolean gameActive() {
        return enabled() && !game.isEmpty();
    }

    static boolean inGame() {
        return enabled() && updateGame(Minecraft.getInstance());
    }

    private static boolean updateGame(Minecraft client) {
        String next = SolitudeServer.game(client);
        if (!next.equals(game)) {
            if (!game.isEmpty()) leaveGame();
            game = next;
            if (!next.isEmpty()) PROPOSALS.resume(next, client);
        }
        return !next.isEmpty();
    }

    static String toggleKeyName() {
        return toggleKey.getTranslatedKeyMessage().getString();
    }

    private static void registerToggle(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        String alias = config.toggleCommand;
        String name = alias.substring(1);
        if (dispatcher.getRoot().getChild(name) != null) return;
        // Fabric filters unavailable literals when rebuilding Minecraft's suggestion tree.
        dispatcher.register(ClientCommands.literal(name).requires(source -> alias.equals(config.toggleCommand))
                .executes(context -> {
                    toggle(Minecraft.getInstance());
                    return 1;
                }));
    }

    private static void toggle(Minecraft client) {
        config.enabled = !config.enabled;
        try {
            config.save();
        } catch (IOException e) {
            config.enabled = !config.enabled;
            LOGGER.error("Could not save moderation state", e);
            client.gui.hud.getChat().addClientSystemMessage(Component.literal("[Solitude] Не удалось сохранить настройки.").withStyle(ChatFormatting.RED));
            return;
        }
        if (!enabled()) deactivate();
        else VOICE.prepareModels(config);
        client.gui.hud.getChat().addClientSystemMessage(Component.literal("[Solitude] Мод " + (enabled() ? "включён" : "выключен"))
                .withStyle(enabled() ? ChatFormatting.GREEN : ChatFormatting.GOLD));
    }

    private static void deactivate() {
        HighlightSound.stopSkin(Minecraft.getInstance());
        SKINS.reset();
        leaveGame();
    }

    private static void leaveGame() {
        clearVanishActionbar(Minecraft.getInstance());
        PROPOSALS.pause(game);
        game = "";
        HighlightSound.stopModeration(Minecraft.getInstance());
        FUNCTIONS.reset();
        CHAT_ABUSE.clear();
        CHAT_CONTEXT.clear();
        AFK.reset();
        VOICE.stop();
    }

    static String skinWarning(PlayerSkin skin, ModerationConfig draft) {
        return enabled() ? SKINS.warning(skin, draft) : null;
    }

    static Screen settingsScreen(Screen parent) {
        return new ModerationScreen(parent, config, skinBrowse);
    }

    static List<AfkHistory.Entry> afkHistory() {
        return AFK.history.entries().stream().filter(entry -> !config.isStaff(entry.name())).toList();
    }

    static void clearAfkHistory() {
        AFK.history.clear();
    }

    static void openModerationChat(Minecraft client, String nick) {
        if (!inGame() || !validUsername(nick) || config.isStaff(nick)) return;
        String command = config.commandFor(nick);
        ChatScreen chat = new ChatScreen(command, false);
        client.gui.setScreen(chat);
        chat.insertText(command, true);
    }

    static void openSkinChat(Minecraft client, net.minecraft.client.multiplayer.PlayerInfo player) {
        PROPOSALS.openSkin(client, player, config);
    }

    static HudPanel.Bounds previewAfk(GuiGraphicsExtractor graphics, HudPanel.Placement placement) {
        return AFK.render(graphics, placement, true, -1, -1);
    }

    static HudPanel.Bounds previewVoice(GuiGraphicsExtractor graphics, ModerationConfig draft) {
        return VOICE.render(Minecraft.getInstance(), graphics, draft, true, -1, -1);
    }

    static HudPanel.Bounds previewVanish(GuiGraphicsExtractor graphics, HudPanel.Placement placement) {
        if (placement == null) return null;
        return drawVanish(graphics, placement, "Ваниш: включён");
    }

    static boolean voiceFrame(UUID player, String name, int sampleRate, int channels, short[] samples) {
        return gameActive() && VOICE.accept(player, name, sampleRate, channels, samples);
    }

    static void save(ModerationConfig settings) throws IOException {
        settings.save();
        if (settings.resetLearning) {
            PROPOSALS.clear();
            PROPOSALS.memory.resetLearning();
            settings.resetLearning = false;
        }
        if (settings.afkEnabled != config.afkEnabled || settings.afkRadius != config.afkRadius
                || settings.afkSeconds != config.afkSeconds || settings.afkExitDistance != config.afkExitDistance) {
            AFK.reset();
        }
        apply(settings);
        VOICE.prepareModels(settings);
    }

    private static void apply(ModerationConfig settings) {
        boolean renamed = config != null && !settings.toggleCommand.equals(config.toggleCommand);
        boolean staffChanged = config != null && !settings.staffNames().equals(config.staffNames());
        if (config != null && (config.proposalsEnabled && !settings.proposalsEnabled || settings.learningEnabled != config.learningEnabled)) PROPOSALS.clear();
        else if (config != null && !settings.rules.equals(config.rules)) PROPOSALS.rulesChanged(settings);
        if (!settings.chatEnabled || !settings.spamEnabled) CHAT_ABUSE.clear();
        if (!settings.chatEnabled || !settings.proposalsEnabled) CHAT_CONTEXT.clear();
        if (chatRules == null || !settings.relatives.equals(config.relatives) || !settings.insults.equals(config.insults)
                || !settings.phrases.equals(config.phrases) || !settings.rules.equals(config.rules)) {
            CHAT_CONTEXT.clear();
            chatRules = new ChatRules(settings.relatives, settings.insults, settings.phrases, settings.rules);
        }
        config = settings;
        if (staffChanged) excludeStaff();
        if (renamed && Minecraft.getInstance().getConnection() != null && ClientCommands.getActiveDispatcher() != null) {
            registerToggle(ClientCommands.getActiveDispatcher());
            try {
                ClientCommands.refreshCommandCompletions();
            } catch (IllegalStateException pending) {
                LOGGER.debug("Waiting for the initial server command tree", pending);
            }
        }
        if (!settings.enabled) deactivate();
        AFK.setWhitelist(settings.afkWhitelist);
        AFK.history.setRetentionDays(settings.afkHistoryDays);
    }

    static boolean validUsername(String name) {
        return name != null && USERNAME.matcher(name).matches();
    }

    static void excludeStaff() {
        PROPOSALS.excludeStaff(config);
        AFK.excludeStaff(config);
        VOICE.excludeStaff(config);
        CHAT_ABUSE.excludeStaff(config);
        CHAT_CONTEXT.clear();
    }

    static boolean isStaff(String name) {
        return config != null && config.isStaff(name);
    }

    static String featureStatus(ModFunctions.Feature feature) {
        return FUNCTIONS.status(feature);
    }

    static String modeStatus() { return FUNCTIONS.modeStatus(); }
    static boolean waitingForMode() { return FUNCTIONS.waitingForMode(); }
    static boolean waitingForFlight() { return FUNCTIONS.waitingForFlight(); }
    static boolean waitingFor(ModFunctions.Feature feature) { return FUNCTIONS.waitingFor(feature); }
    static boolean loadingVoice() { return VOICE.loading(); }
    static String flightStatus() { return FUNCTIONS.flightStatus(Minecraft.getInstance()); }
    static boolean canCheckPlayers() { return FUNCTIONS.canCheck(config); }
    static boolean canLoadStaff() { return FUNCTIONS.canLoadStaff(config); }
    static boolean canRefreshStaff() { return PROPOSALS.checks.canRefreshStaff(); }
    static boolean loadingStaff() { return PROPOSALS.checks.loadingStaff(); }
    static String staffStatus() { return PROPOSALS.checks.staffStatus(); }
    static void refreshStaff() { PROPOSALS.checks.refreshStaff(); }
    static int pendingCount() { return PROPOSALS.pendingCount(); }
    static void showPending() { PROPOSALS.showPending(Minecraft.getInstance()); }
    static boolean checkingPlayer() { return PROPOSALS.checks.busy(); }

    public static boolean hideVanishBossBar() {
        return gameActive() && config.vanishDisplay != ModFunctions.VanishDisplay.BOSS_BAR;
    }

    public static boolean isVanishBossBar(Component name) {
        String text = name == null ? "" : name.getString().toLowerCase(java.util.Locale.ROOT);
        return text.contains("ваниш") || text.contains("невидим") || text.contains("vanish");
    }

    private static HudPanel.Bounds renderVanish(Minecraft client, GuiGraphicsExtractor graphics,
                                                 HudPanel.Placement placement) {
        // A disabled vanish must not leave its last HUD or actionbar state behind.
        if (!FUNCTIONS.vanishEnabled() || config.vanishDisplay == ModFunctions.VanishDisplay.OFF) {
            clearVanishActionbar(client);
            return null;
        }
        String text = FUNCTIONS.vanishDisplayText();
        if (config.vanishDisplay == ModFunctions.VanishDisplay.ACTIONBAR) {
            client.gui.hud.setOverlayMessage(Component.literal(text), false);
            vanishActionbarVisible = true;
            return null;
        }
        clearVanishActionbar(client);
        if (config.vanishDisplay != ModFunctions.VanishDisplay.HUD) return null;
        return drawVanish(graphics, placement, text);
    }

    private static void clearVanishActionbar(Minecraft client) {
        if (!vanishActionbarVisible) return;
        client.gui.hud.setOverlayMessage(Component.empty(), false);
        vanishActionbarVisible = false;
    }

    private static HudPanel.Bounds drawVanish(GuiGraphicsExtractor graphics, HudPanel.Placement placement,
                                              String text) {
        Minecraft client = Minecraft.getInstance();
        int textWidth = HudPanel.measure(graphics, client.font, text);
        int defaultTop = client.gui.screen() instanceof ModFunctionsScreen ? 6 : 12;
        HudPanel.Bounds box = HudPanel.drawBackground(graphics, textWidth, 12, placement, defaultTop, 1);
        HudPanel.text(graphics, client.font, text, box.left() + (box.width() - textWidth) / 2, box.top() + 4, 0xFF75D9FF);
        return box;
    }

    static boolean suggest(String name, PenaltyRule rule) {
        Minecraft client = Minecraft.getInstance();
        if (PROPOSALS.offer(client, config, null, name, rule, null) == null) return false;
        PROPOSALS.tick(client);
        client.gui.setScreen(new ChatScreen("", false));
        return true;
    }

    static int afkStep(UUID target, PenaltyRule rule) { return PROPOSALS.memory.step(target, rule); }

    static void checkDetection(Minecraft client, UUID target, String name) {
        PROPOSALS.detect(client, config, target, name);
    }

    static boolean offerAfk(Minecraft client, ModerationConfig settings, UUID target, String name, long start) {
        return PROPOSALS.offerAfk(client, settings, target, name, start);
    }

    static boolean afkReady(UUID target, long start, int minutes) { return AFK.ready(target, start, minutes); }
    static void afkAccepted(UUID target, long start, int step, PenaltyPlan plan) { AFK.accepted(target, start, step, plan); }

    public static boolean fillHudCommand(ChatScreen chat, double x, double y) {
        if (!inGame()) return false;
        String player = VOICE.nicknameAt(chat, x, y, config.voiceVolumeMode);
        if (player == null) player = AFK.nicknameAt(chat, x, y);
        if (!validUsername(player) || config.isStaff(player)) return false;
        chat.insertText(config.commandFor(player), true);
        return true;
    }

    public static boolean isModerationChatActive() {
        return inGame() && config.chatEnabled;
    }

    private static final String CHECK_HINT = "Вставить команду в чат. После проверки она учитывает историю игрока.";

    public static boolean fillChatCommand(ChatScreen chat, Style style) {
        if (!inGame()) return false;
        if (PROPOSALS.click(Minecraft.getInstance(), chat, style)) return true;
        if (style != null && config.isStaff(style.getInsertion()) && style.getClickEvent() instanceof ClickEvent.SuggestCommand) return true;
        if (style != null && style.getClickEvent() instanceof ClickEvent.SuggestCommand link
                && style.getHoverEvent() instanceof HoverEvent.ShowText hint
                && (hint.value().getString().equals("Вставить в чат: " + link.command())
                    || hint.value().getString().equals(CHECK_HINT))) {
            PROPOSALS.insertChecked(chat, link, hint.value().getString().equals(CHECK_HINT));
            return true;
        }
        if (style != null && validUsername(style.getInsertion()) && config != null && SolitudeServer.isCurrent(Minecraft.getInstance())
                && style.getClickEvent() instanceof ClickEvent.SuggestCommand link
                && link.command().equals(config.commandFor(style.getInsertion()))) {
            chat.insertText(link.command(), true);
            return true;
        }
        if (!isModerationChatActive()) return false;
        if (style != null && style.getClickEvent() instanceof ClickEvent.SuggestCommand suggestion && RED.equals(style.getColor())) {
            String[] parts = config.playerCommand.split("\\{nick}", -1);
            String command = suggestion.command();
            int end = command.length() - parts[1].length();
            if (end > parts[0].length() && command.startsWith(parts[0]) && command.endsWith(parts[1])
                    && validUsername(command.substring(parts[0].length(), end))) {
                chat.insertText(command, true);
                return true;
            }
        }
        return false;
    }

    public static Component serverMessage(Component message) {
        Minecraft client = Minecraft.getInstance();
        if (!inGame()) return message;
        String text = displayText(message);
        var notice = ServerPenalty.parse(text);
        if (notice != null) {
            PROPOSALS.serverPenalty(client, notice);
            return message;
        }
        return highlightFormatted(message, null, text);
    }

    static Style nickLink(Style style, String name) {
        String command = config.commandFor(name);
        return style.withInsertion(name).withClickEvent(new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Вставить в чат: " + command)));
    }

    static String detectionCommandFor(String name, Violation.Penalty penalty, PenaltyRule rule) {
        return config.detectionCommandFor(name, penalty, rule);
    }

    static Style detectionLink(Style style, String name, Violation.Penalty penalty, PenaltyRule rule) {
        String command = detectionCommandFor(name, penalty, rule);
        return style.withInsertion(name).withClickEvent(new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Вставить в чат: " + command)));
    }

    // The unstyled visitor substitutes a whole fallback phrase for a player head.
    // Use the rendered placeholder (U+FFFC) consistently for parsing and link offsets.
    private static String displayText(Component component) {
        StringBuilder text = new StringBuilder();
        component.visit((style, value) -> {
            text.append(value);
            return Optional.empty();
        }, Style.EMPTY);
        return text.toString();
    }

    // Split only the target's text. Keep the report's other styles, links and player sprites intact.
    private static Component linkReport(Component part, int start, int end, String nick) {
        if (end <= 0 || start >= displayText(part).length()) return part;
        String own = displayText(part.plainCopy());
        MutableComponent result;
        if (start < own.length() && part.getContents() instanceof ObjectContents) {
            result = Component.empty().setStyle(part.getStyle()).append(part.plainCopy().setStyle(nickLink(Style.EMPTY, nick)));
        } else if (start < own.length() && !own.isEmpty()) {
            int a = Math.max(0, start), b = Math.min(end, own.length());
            result = Component.literal(own.substring(0, a)).setStyle(part.getStyle())
                    .append(Component.literal(own.substring(a, b)).setStyle(nickLink(Style.EMPTY, nick)))
                    .append(own.substring(b));
        } else {
            result = part.plainCopy().setStyle(part.getStyle());
        }
        int offset = own.length();
        for (Component sibling : part.getSiblings()) {
            result.append(linkReport(sibling, start - offset, end - offset, nick));
            offset += displayText(sibling).length();
        }
        return result;
    }

    public static Component highlight(Component message, String sender) {
        if (!inGame()) return message;
        return highlightFormatted(message, sender, displayText(message));
    }

    private static Component highlightFormatted(Component message, String sender, String text) {
        if (sender == null && text.contains("Новая")) {
            Matcher report = REPORT.matcher(text);
            if (report.find()) {
                if (config.isStaff(report.group("nick"))) return message;
                return linkReport(message, report.start("target"), report.end("target"), report.group("nick"));
            }
        }
        if (!config.chatEnabled) return message;
        Matcher formattedChat = SERVER_CHAT.matcher(text);
        boolean publicChat = false;
        boolean formatted = formattedChat.matches();
        if (formatted) {
            String header = formattedChat.group(1);
            publicChat = publicHeader(header);
            if (sender == null) {
                // Skip bracketed ranks, but never substitute a title or a private recipient for the author.
                String author = header.substring(header.lastIndexOf('|') + 1);
                Matcher name = HEADER_NAME.matcher(HEADER_DECORATION.matcher(author).replaceAll(""));
                if (name.find()) sender = name.group();
            }
            text = formattedChat.group(2);
        } else if (sender != null && text.startsWith("<" + sender + ">")) {
            publicChat = true;
            text = text.substring(sender.length() + 2).stripLeading();
        }
        return detect(message, sender, text, publicChat, publicChat || sender != null && !formatted);
    }

    public static Component highlight(Component message, String sender, String text) {
        if (!isModerationChatActive()) return message;
        String display = displayText(message);
        var formatted = SERVER_CHAT.matcher(display);
        boolean publicChat = display.startsWith("<" + sender + ">") || formatted.matches() && publicHeader(formatted.group(1));
        return detect(message, sender, text, publicChat, true);
    }

    private static boolean publicHeader(String header) {
        return header.contains("|") && !header.contains("→") && !header.contains("->") && !header.contains("»") && !header.contains("➦")
                && !header.toLowerCase(java.util.Locale.ROOT).contains("лс");
    }

    private static Component detect(Component message, String sender, String text, boolean publicChat, boolean playerChat) {
        if (config.isStaff(sender)) return message;
        Minecraft client = Minecraft.getInstance();
        long now = System.nanoTime();
        var match = validUsername(sender) ? ChatRules.directMatch(text) : ChatRules.DirectMatch.NONE;
        Violation direct = match.kind();
        boolean card = match.card();
        // Keep the original chat component, but never copy the number into context or proposals.
        if (card) {
            var rule = config.rule(Violation.CONTACTS);
            if (!publicChat || rule == null || !rule.enabled()) return message;
            text = "";
        }
        // A private contact is allowed by 3.8; do not reclassify its URL as advertising.
        var abuse = CHAT_ABUSE.check(sender, text, config.spamEnabled, config.adsEnabled && direct != Violation.CONTACTS, now);
        if (!publicChat && (direct == Violation.CONTACTS || direct == Violation.CHECK)) direct = null;
        if (direct != null && (config.rule(direct) == null || !config.rule(direct).enabled())) direct = null;
        boolean admission = validUsername(sender) && ChatRules.admitsCheating(text);
        boolean greeting = ChatRules.gameGreeting(text);
        boolean learned = !greeting && config.proposalsEnabled && config.learningEnabled && validUsername(sender)
                && config.rule(Violation.RELATIVES) != null && PROPOSALS.memory.learnedInsult(text);
        PenaltyRule custom = validUsername(sender) ? chatRules.customRule(text) : null;
        String reason = admission ? Violation.ADMISSION.label : abuse == null ? null : abuse.label;
        var family = chatRules.classifyText(text, learned);
        ChatContext.Excerpt excerpt = null;
        var familyRule = config.rule(Violation.RELATIVES);
        if (!greeting && playerChat && validUsername(sender) && familyRule != null && familyRule.enabled()
                && !text.isBlank() && text.length() <= 512 && client.getConnection() != null) {
            var info = ModerationProposals.online(client.getConnection(), sender);
            if (info != null) {
                var profile = info.getProfile();
                var analysis = CHAT_CONTEXT.analyze(chatRules, profile.id(), profile.name(), text.strip(), family, now);
                excerpt = analysis.excerpt();
                if (analysis.reportedSpeech()) family = ChatRules.TextMatch.NONE;
                if (excerpt != null) family = ChatRules.TextMatch.INSULT;
            }
        }
        if (direct != null) reason = card ? "Личные данные · номер карты" : direct.label;
        if (custom != null) reason = custom.name();
        // A family word can complete a later taunt, but on its own it must leave the
        // original component (including its click, hover and colours) untouched.
        if (reason == null && family != ChatRules.TextMatch.INSULT) return message;

        Violation kind = abuse == null ? null : abuse.violation;
        if (admission) kind = Violation.ADMISSION;
        else if (direct != null) kind = direct;
        else if (kind != Violation.ADVERTISING && family == ChatRules.TextMatch.INSULT) kind = Violation.RELATIVES;
        String evidence = abuse == ChatAbuseDetector.Detection.TWITCH && kind == Violation.SPAM
                ? "3 сообщения Twitch подряд: " + text : text;
        Violation.Penalty suggested = null;
        if (card) suggested = PROPOSALS.offerCard(client, config, sender);
        else if (custom != null) suggested = PROPOSALS.offer(client, config, null, sender, custom, text);
        else if (kind == Violation.RELATIVES && excerpt != null) {
            suggested = PROPOSALS.offer(client, config, null, sender, familyRule, excerpt.evidence(), excerpt);
        } else if (kind != null) suggested = PROPOSALS.offer(client, config, null, sender, kind, evidence);
        if (config.chatSoundEnabled) {
            String id = custom != null ? custom.id() : kind != null ? kind.name() : "SPAM";
            if (custom == null && kind == Violation.SPAM && abuse == ChatAbuseDetector.Detection.TWITCH) id = "TWITCH";
            HighlightSound.chat(Minecraft.getInstance(), config, id);
        }
        ClickEvent.SuggestCommand click = null;
        HoverEvent hover = null;
        if (validUsername(sender)) {
            Violation detected = kind != null ? kind : Violation.SPAM;
            var rule = custom != null ? custom : config.rule(detected);
            if (rule != null && rule.enabled() && (custom != null || kind != null)) {
                click = PROPOSALS.chatLink(sender, rule, suggested, card, false);
            } else {
                // A second similar post is a hint only. No proposal or escalation.
                if (rule == null) rule = new PenaltyRule(null, detected.label, detected, "", PenaltyRule.defaults(detected, detected.label));
                var warning = rule.plan().steps().stream().filter(p -> p.action() == Violation.Action.WARN).findFirst()
                        .orElse(new Violation.Penalty(Violation.Action.WARN, "", detected.instruction));
                click = PROPOSALS.chatLink(sender, rule, warning, false, true);
            }
            hover = new HoverEvent.ShowText(Component.literal(PROPOSALS.historyLink(click)
                    ? CHECK_HINT : "Вставить в чат: " + click.command()));
        }
        var highlighted = recolor(message, click, hover);
        if (click != null) highlighted.setStyle(highlighted.getStyle().withInsertion(sender));
        if (reason != null) highlighted.append(Component.literal(" [" + reason + "]").withStyle(ChatFormatting.BOLD));
        return highlighted;
    }

    private static MutableComponent recolor(Component message, ClickEvent click, HoverEvent hover) {
        ComponentContents contents = message.getContents();
        if (contents instanceof TranslatableContents translation) {
            Object[] args = translation.getArgs().clone();
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Component argument) {
                    args[i] = recolor(argument, click, hover);
                }
            }
            contents = new TranslatableContents(translation.getKey(), translation.getFallback(), args);
        }

        Style style = message.getStyle().withColor(ChatFormatting.RED);
        if (click != null) {
            style = style.withClickEvent(click);
        }
        if (hover != null) {
            style = style.withHoverEvent(hover);
        }
        MutableComponent highlighted = MutableComponent.create(contents).setStyle(style);
        for (Component sibling : message.getSiblings()) {
            highlighted.append(recolor(sibling, click, hover));
        }
        return highlighted;
    }
}
