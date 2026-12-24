package su.solitude.moderation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.JsonArray;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ModerationConfig implements Cloneable {
    static final int MAX_DICTIONARY_LENGTH = 16_384;
    static final double DEFAULT_AFK_EXIT_DISTANCE = 20;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("solitude-moderation.json");
    private static final String NEW_RELATIVES = "сын\nсына\nсынок\nдочь\nдочк*\nпапк*";
    private static final String NEW_INSULTS = """
            дура
            дуры
            дуру
            дурак*
            бляд*
            ебанат*
            аборт*
            оборт*
            давалк*
            давалок
            ебанут*
            ебнут*
            придур*
            дебил*
            идиот*
            урод*
            уродин*
            чмош*
            гнид*
            пидор*
            пидар*
            кончен*
            проститу*
            шалав*
            потаскух*
            выбляд*
            """.strip();
    private static final String NEW_PHRASES = """
            сын дуры
            сын бляди
            сын ебаната
            сын оборта
            сын аборта
            мать давалка
            сын шалавы
            сын проститутки
            """.strip();
    private static final String INSULT_FORMS = "дуре\nдурой\nтупую\nтупым\nтупые\nтупого\nтупому";
    private static final String FAMILY_VERBS = "ебал*\nебу\nвыеб*\nтрахал*\nтрахну*\nхуйни\nшлюш*\nпроститутк*";
    private static final String FAMILY_FORMS = "мамаш*\nотцом\nбатей\nродител*\nсестр*\nбрат\nбрата";
    private static final String MORE_FAMILY = "мам\nмамочк*\nмамул*\nпап\nпапочк*\nбати\nбате\nбатюшк*\n"
            + "отце\nотцы\nбабул*\nдедом\nдеды\nбрату\nбратом\nбратья\nбратьев\nсестер\nродня\nродню\nродне\nродней\nпредки\nпредков";
    private static final String EN_FAMILY = "mom\nmum\nmommy\nmummy\nmama\nmomma\nmother\ndad\ndaddy\nfather\npapa\n"
            + "parents\nparent\nsister\nbrother\ngrandma\ngrandmother\ngrandpa\ngrandfather\naunt\nuncle\nson\ndaughter\nfamily";
    private static final String EN_INSULTS = "bitch\nbitches\nwhore\nslut\nhoe\nhooker\nprostitute\nidiot\nidiots\nstupid\ndumb\n"
            + "moron\nloser\ntrash\ngarbage\nretard\nretarded\nasshole\nugly\nscum\nclown\nbastard\npiece of shit\n"
            + "sucks\nfuck\nfucked\nfck\nscrew\nscrewed\nbanged\nshagged";
    private static final String EN_PHRASES = "son of a bitch\nson of bitch\nson of a whore\nson of a slut\ndaughter of a bitch\n"
            + "fuck your mom\nfuck ur mom\nfuck your mum\nfuck your mother\nfuck your dad\nfuck your father\nfuck your family\n"
            + "your mom is a bitch\nyour mother is a whore\nyour mom is a whore\nyour mom is stupid\nyour mom sucks";
    private static final int DICTIONARY_VERSION = 5;

    static final String DEFAULT_TOGGLE = "/smtoggle";
    static final String DEFAULT_DETECTION_COMMAND = "/mod {nick} {action} {time} {reason}";
    private static final Pattern DETECTION_PLACEHOLDER = Pattern.compile(
            "\\{(nick|action|time|duration|reason|rule|point|how|label|command)}");
    volatile boolean enabled = true;
    UiTheme.Library themes = new UiTheme.Library();
    String toggleCommand = DEFAULT_TOGGLE;
    boolean chatEnabled = true;
    boolean proposalsEnabled = true;
    boolean learningEnabled = true;
    transient boolean resetLearning;
    transient int saveTicks;
    String playerCommand = "/mod {nick}";
    String detectionCommand = DEFAULT_DETECTION_COMMAND;
    private String staffNames = "";
    private transient Set<String> staff = Set.of();
    ModFunctions.Preference moderator = ModFunctions.Preference.KEEP;
    ModFunctions.Preference vanish = ModFunctions.Preference.KEEP;
    ModFunctions.VanishDisplay vanishDisplay = ModFunctions.VanishDisplay.BOSS_BAR;
    ModFunctions.Preference anticheat = ModFunctions.Preference.KEEP;
    ModFunctions.Preference spy = ModFunctions.Preference.KEEP;
    ModFunctions.Preference flight = ModFunctions.Preference.KEEP;
    int flightSpeed = 1;
    boolean playerChecks = true;
    boolean checkSummary = true;
    boolean useServerHistory = true;
    static final List<Integer> CHECK_CACHE = List.of(0, 15, 30, 60, 120, 300);
    int checkCacheSeconds = 30;
    int serverUtcOffset = 3;
    private Map<Violation, Violation.Penalty> penalties; // beta.12 and earlier
    private Map<Violation, PenaltyPlan> plans; // 0.3.1–0.3.4
    List<PenaltyRule> rules = PenaltyRule.migrate(null, null);
    private int ruleVersion;

    boolean spamEnabled = true;
    boolean adsEnabled = true;
    boolean chatSoundEnabled = true;
    int chatSoundPercent = 67;
    boolean afkEnabled = true;
    int afkSeconds = 120;
    double afkRadius = 3;
    double afkExitDistance = DEFAULT_AFK_EXIT_DISTANCE;
    String afkWhitelist = "";
    int afkHistoryDays = 7;
    boolean voiceEnabled = true;
    boolean voicePlaybackMuted;
    boolean voiceSoundEnabled = true;
    int voiceSoundPercent = 67;
    boolean voiceIcons;
    boolean voiceMusicEnabled = true;
    enum VolumeMode {
        BARS("Полоска"), WAVE("Волна"), PERCENT("Проценты"), OFF("Выкл.");

        final String label;
        VolumeMode(String label) { this.label = label; }
    }

    VolumeMode voiceVolumeMode = VolumeMode.OFF;
    int voiceVolumeHoldMillis = 1500;
    int voiceLoudPercent = 43;
    int voiceLoudMillis = 160;
    HudPanel.Placement afkHud = HudPanel.AFK_DEFAULT;
    HudPanel.Placement voiceHud = HudPanel.VOICE_DEFAULT;
    HudPanel.Placement vanishHud = HudPanel.VANISH_DEFAULT;
    String relatives = """
            мать
            матер*
            мама
            маму
            маме
            мамы
            мамой
            мамк*
            батя
            батю
            батин*
            батек
            отец
            отца
            отцу
            папа
            папу
            папе
            папы
            папой
            папаш*
            бабк*
            бабушк*
            дед
            деда
            деду
            дедушк*
            родственник*
            """.strip() + "\n" + NEW_RELATIVES + "\n" + FAMILY_FORMS + "\n" + MORE_FAMILY + "\n" + EN_FAMILY;
    String insults = """
            сук*
            шлюх*
            даун*
            шаболд*
            твар*
            мраз*
            уеб*
            долбоеб*
            еблан*
            дрян*
            тупая
            тупой
            """.strip() + "\n" + NEW_INSULTS + "\n" + INSULT_FORMS + "\n" + FAMILY_VERBS + "\n" + EN_INSULTS;
    String phrases = "сын шлюхи\nдочь шлюхи\n" + NEW_PHRASES + "\n" + EN_PHRASES;
    private Set<String> markedSkins; // 0.3.6 and earlier
    SkinLibrary skins = new SkinLibrary();
    boolean skinMessages = true;
    boolean skinSoundEnabled = true;
    int skinSoundPercent = 67;
    private String skinTone; // 0.3.7–0.3.8
    private Map<String, String> sounds = new java.util.LinkedHashMap<>();
    private int dictionaryVersion;

    String sound(String detector) {
        return sounds.getOrDefault(detector, detector.equals("skin") ? HighlightSound.BELL : HighlightSound.DEFAULT);
    }

    private void migrateAfk(com.google.gson.JsonObject json) {
        // Before rule version 3 AFK was a separate switch and a single configurable ban.
        var old = GSON.fromJson(json, LegacyAfk.class);
        var preset = Violation.AFK.preset;
        String time = old.afkPenaltyDuration;
        String reason = old.afkPenaltyReason == null ? "" : old.afkPenaltyReason.strip();
        if (!new Violation.Penalty(Violation.Action.BAN, time, preset.reason()).valid()) time = preset.duration();
        if (!new Violation.Penalty(Violation.Action.BAN, time, reason).valid()) reason = preset.reason();
        var plan = new PenaltyPlan(!Boolean.FALSE.equals(old.afkPenaltyEnabled), 24, false,
                List.of(new Violation.Penalty(Violation.Action.BAN, time, reason)));
        var rows = new java.util.ArrayList<>(rules);
        rows.removeIf(r -> r.trigger() == Violation.AFK);
        int index = rows.indexOf(rule(Violation.SPAM)) + 1;
        rows.add(index, new PenaltyRule(null, Violation.AFK.label, Violation.AFK, "", plan));
        rules = List.copyOf(rows);
    }

    private record LegacyAfk(Boolean afkPenaltyEnabled, String afkPenaltyDuration, String afkPenaltyReason) {}

    void setSound(String detector, String id) {
        if (id == null) sounds.remove(detector);
        else sounds.put(detector, id);
    }

    ModerationConfig copy() {
        try {
            ModerationConfig copy = (ModerationConfig) super.clone();
            copy.themes = themes.copy();
            // Rules and HUD placements are immutable; the texture library is editable.
            copy.skins = skins.copy();
            copy.sounds = new java.util.LinkedHashMap<>(sounds);
            copy.saveTicks = 0;
            return copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }

    PenaltyRule rule(Violation trigger) {
        for (PenaltyRule rule : rules) if (rule.trigger() == trigger) return rule;
        return null;
    }

    String staffNames() { return staffNames; }

    void setStaffNames(String names) {
        staffNames = limit(names);
        var parsed = new LinkedHashSet<String>();
        for (String nick : staffNames.split("[\\s,;]+")) {
            if (SolitudeModeration.validUsername(nick)) parsed.add(nick.toLowerCase(Locale.ROOT));
        }
        staff = Set.copyOf(parsed);
    }

    boolean isStaff(String nick) {
        if (nick == null) return false;
        String lower = nick.toLowerCase(Locale.ROOT);
        return staff.contains(lower) || StaffRoster.contains(lower);
    }

    static String bundled(String name) throws IOException {
        try (var in = ModerationConfig.class.getResourceAsStream("/solitude_moderation/" + name + ".json")) {
            if (in == null) throw new IOException("Missing bundled " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static ModerationConfig load() {
        // Only a new installation opts into the bundled automatic moderator commands.
        return load(Files.notExists(FILE));
    }

    static PenaltyPlan defaultPlan(Violation trigger, String name) {
        var preset = trigger == Violation.CUSTOM ? null : load(true).rule(trigger);
        return preset != null ? preset.plan() : PenaltyRule.defaults(trigger, name);
    }

    private static ModerationConfig load(boolean useDefaults) {
        try {
            String raw = useDefaults ? bundled("defaults") : Files.readString(FILE);
            if (!raw.isBlank()) {
                // 0.3.9 briefly exposed four experimental manual sanctions. Remove only those
                // rows so the rest of an existing rules/config file remains intact.
                var json = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                JsonArray savedRules = json.getAsJsonArray("rules");
                if (savedRules != null) {
                    var filtered = new JsonArray();
                    for (var row : savedRules) {
                        if (!row.isJsonObject() || !Set.of("PROVOCATION", "DONATION", "OBSTRUCTION", "RECORDING")
                                .contains(row.getAsJsonObject().get("trigger") == null ? "" : row.getAsJsonObject().get("trigger").getAsString())) filtered.add(row);
                    }
                    json.add("rules", filtered);
                }
                for (String legacyKey : List.of("plans", "penalties")) {
                    var legacyMap = json.getAsJsonObject(legacyKey);
                    if (legacyMap != null) for (String removed : List.of("PROVOCATION", "DONATION", "OBSTRUCTION", "RECORDING")) legacyMap.remove(removed);
                }
                // A mistyped custom colour must not reset moderation rules or the staff list.
                var themes = json.remove("themes");
                ModerationConfig config = GSON.fromJson(json, ModerationConfig.class);
                if (config != null) {
                    if (themes != null && themes.isJsonObject()) {
                        try {
                            config.themes = GSON.fromJson(themes, UiTheme.Library.class);
                            config.themes.validate();
                        } catch (JsonParseException badTheme) {
                            SolitudeModeration.LOGGER.warn("Could not load UI themes", badTheme);
                            config.themes = new UiTheme.Library();
                        }
                    }
                    config.rules = config.plans != null || config.penalties != null || config.rules == null
                            ? PenaltyRule.migrate(config.plans, config.penalties) : PenaltyRule.validate(config.rules);
                    if (config.ruleVersion < 1) config.rules = PenaltyRule.upgrade(config.rules);
                    // Some older installations saved just the original five detectors as version 1.
                    if (config.ruleVersion == 1 && config.rules.size() == 5
                            && config.rules.stream().allMatch(r -> switch (r.trigger()) {
                                case SPAM, ADVERTISING, RELATIVES, LOUD, MUSIC -> true;
                                default -> false;
                            })) {
                        var rules = new java.util.ArrayList<>(config.rules);
                        var contacts = Violation.CONTACTS;
                        rules.add(new PenaltyRule(null, contacts.label, contacts, "", PenaltyRule.defaults(contacts, contacts.label)));
                        config.rules = List.copyOf(rules);
                    }
                    if (config.ruleVersion < 3) config.migrateAfk(json);
                    config.plans = null;
                    config.penalties = null;
                    if (!validPlayerCommand(config.playerCommand)) config.playerCommand = "/mod {nick}";
                    if (!validDetectionCommand(config.detectionCommand)) config.detectionCommand = DEFAULT_DETECTION_COMMAND;
                    if (!validToggleCommand(config.toggleCommand)) config.toggleCommand = DEFAULT_TOGGLE;
                    if (config.moderator == null) config.moderator = ModFunctions.Preference.KEEP;
                    if (config.vanish == null) config.vanish = ModFunctions.Preference.KEEP;
                    if (config.vanishDisplay == null) config.vanishDisplay = ModFunctions.VanishDisplay.BOSS_BAR;
                    if (config.anticheat == null) config.anticheat = ModFunctions.Preference.KEEP;
                    if (config.spy == null) config.spy = ModFunctions.Preference.KEEP;
                    if (config.flight == null) config.flight = ModFunctions.Preference.KEEP;
                    config.flightSpeed = Math.clamp(config.flightSpeed, 0, 10);
                    if (!CHECK_CACHE.contains(config.checkCacheSeconds)) config.checkCacheSeconds = 30;
                    config.serverUtcOffset = Math.clamp(config.serverUtcOffset, -12, 14);
                    config.chatSoundPercent = Math.clamp(config.chatSoundPercent, 0, 100);
                    config.afkSeconds = Math.clamp(config.afkSeconds, 5, 3600);
                    config.afkRadius = Double.isFinite(config.afkRadius) ? Math.clamp(config.afkRadius, 0.5, 32) : 3;
                    config.afkExitDistance = Double.isFinite(config.afkExitDistance)
                            ? Math.clamp(config.afkExitDistance, 1, 128) : DEFAULT_AFK_EXIT_DISTANCE;
                    config.relatives = limit(config.relatives);
                    config.insults = limit(config.insults);
                    config.phrases = limit(config.phrases);
                    config.afkWhitelist = limit(config.afkWhitelist);
                    config.setStaffNames(config.staffNames);
                    config.afkHistoryDays = Math.clamp(config.afkHistoryDays, 0, 365);
                    config.voiceLoudPercent = Math.clamp(config.voiceLoudPercent, 1, 100);
                    var oldVolume = json.get("voiceVolumeEnabled");
                    if (!json.has("voiceVolumeMode") && oldVolume != null && oldVolume.isJsonPrimitive() && oldVolume.getAsBoolean()) {
                        config.voiceVolumeMode = VolumeMode.BARS;
                    }
                    if (config.voiceVolumeMode == null) config.voiceVolumeMode = VolumeMode.OFF;
                    config.voiceVolumeHoldMillis = Math.clamp(config.voiceVolumeHoldMillis, 100, 10000);
                    config.voiceSoundPercent = Math.clamp(config.voiceSoundPercent, 0, 100);
                    config.voiceLoudMillis = Math.clamp(config.voiceLoudMillis, 20, 5000);
                    config.afkHud = HudPanel.Placement.validated(config.afkHud, HudPanel.AFK_DEFAULT);
                    config.voiceHud = HudPanel.Placement.validated(config.voiceHud, HudPanel.VOICE_DEFAULT);
                    config.vanishHud = HudPanel.Placement.validated(config.vanishHud, HudPanel.VANISH_DEFAULT);
                    config.updateDictionaries();
                    if (config.skins == null) config.skins = new SkinLibrary();
                    config.skins.migrate(config.markedSkins);
                    config.markedSkins = null;
                    config.skinSoundPercent = Math.clamp(config.skinSoundPercent, 0, 100);
                    if (config.sounds == null) config.sounds = new java.util.LinkedHashMap<>();
                    config.sounds.values().removeIf(id -> id == null || id.isBlank());
                    String mentionSound = config.sounds.remove("chat.MENTION");
                    if (mentionSound != null) config.sounds.putIfAbsent("chat.RELATIVES", mentionSound);
                    if (config.skinTone != null && config.skinTone.matches("PLING|BELL|CHIME|HARP")) {
                        config.sounds.putIfAbsent("skin", "minecraft:block.note_block." + config.skinTone.toLowerCase(java.util.Locale.ROOT));
                    }
                    config.skinTone = null;
                    return config;
                }
            }
        } catch (IOException | JsonParseException e) {
            SolitudeModeration.LOGGER.warn("Could not read {}. Using defaults.", FILE, e);
        }
        ModerationConfig config = new ModerationConfig();
        config.dictionaryVersion = DICTIONARY_VERSION;
        return config;
    }

    private void updateDictionaries() {
        if (dictionaryVersion >= DICTIONARY_VERSION) {
            return;
        }
        if (dictionaryVersion < 1) {
            relatives = addMissingRules(relatives, NEW_RELATIVES);
            insults = addMissingRules(insults, NEW_INSULTS);
            phrases = addMissingRules(phrases, NEW_PHRASES);
        }
        if (dictionaryVersion < 2) insults = addMissingRules(insults, INSULT_FORMS);
        if (dictionaryVersion < 3) {
            insults = addMissingRules(insults, FAMILY_VERBS);
            relatives = addMissingRules(relatives, FAMILY_FORMS);
        }
        if (dictionaryVersion < 4) relatives = addMissingRules(relatives, MORE_FAMILY);
        relatives = addMissingRules(relatives, EN_FAMILY);
        insults = addMissingRules(insults, EN_INSULTS);
        phrases = addMissingRules(phrases, EN_PHRASES);
        dictionaryVersion = DICTIONARY_VERSION;
    }

    private static String addMissingRules(String rules, String additions) {
        Set<String> existing = new LinkedHashSet<>(rules.lines().map(String::strip).toList());
        StringBuilder result = new StringBuilder(rules.stripTrailing());
        for (String rule : additions.lines().toList()) {
            if (existing.add(rule) && result.length() + rule.length() + 1 <= MAX_DICTIONARY_LENGTH) {
                if (!result.isEmpty()) {
                    result.append('\n');
                }
                result.append(rule);
            }
        }
        return result.toString();
    }

    static boolean validToggleCommand(String command) {
        return command != null && command.matches("/[\\p{L}0-9_-]{1,32}")
                && !command.equalsIgnoreCase("/mod") && !command.equalsIgnoreCase("/solitude-review")
                && !command.equalsIgnoreCase("/fly") && !command.equalsIgnoreCase("/flyspeed");
    }

    static boolean validDetectionCommand(String command) {
        return command != null && !command.isBlank() && command.length() <= 220
                && command.strip().equals(command) && (command.contains("{nick}") || command.contains("{command}"))
                && command.chars().noneMatch(c -> c < 32) && !command.contains("§");
    }

    static boolean validPlayerCommand(String command) {
        return command != null && command.length() <= 100 && command.matches("/[a-zA-Z0-9_:.-]+(?: [a-zA-Z0-9_.:-]+)* \\{nick}(?: [a-zA-Z0-9_.:-]+)*");
    }

    String commandFor(String name) {
        return playerCommand.replace("{nick}", name);
    }

    String detectionCommandFor(String name, Violation.Penalty penalty, PenaltyRule rule) {
        String template = validDetectionCommand(detectionCommand) ? detectionCommand : DEFAULT_DETECTION_COMMAND;
        Violation kind = rule == null ? null : rule.trigger();
        boolean warn = penalty.action() == Violation.Action.WARN;
        String time = warn || penalty.duration() == null ? "" : penalty.duration();
        String reason = kind == null ? penalty.reason() : kind.draftReason(penalty);
        String how = warn && kind != null ? kind.instruction : "";
        if (warn && kind == Violation.CONTACTS && reason.equals(Violation.CARD_WARNING)) how = Violation.CARD_INSTRUCTION;
        if (!how.isEmpty() && template.contains("{how}") && (template.contains("{reason}") || template.contains("{command}"))) {
            String suffix = ". " + how;
            if (reason.endsWith(suffix)) reason = reason.substring(0, reason.length() - suffix.length());
            else if (reason.equals(how)) how = "";
        }
        Matcher matcher = DETECTION_PLACEHOLDER.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String value = switch (matcher.group(1)) {
                case "nick" -> name;
                case "action" -> penalty.action().command;
                case "time", "duration" -> time;
                case "reason" -> reason;
                case "rule", "point" -> kind == null ? "" : kind.point;
                case "how" -> how;
                case "label" -> rule == null ? "" : rule.name();
                case "command" -> new Violation.Penalty(penalty.action(), time, reason).command(name);
                default -> matcher.group();
            };
            matcher.appendReplacement(result, Matcher.quoteReplacement(value == null ? "" : value.replaceAll("§.", "")));
        }
        matcher.appendTail(result);
        String command = result.toString().replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").strip();
        return command.length() <= 256 ? command : command.substring(0, 256);
    }

    private static String limit(String value) {
        return value == null ? "" : value.substring(0, Math.min(value.length(), MAX_DICTIONARY_LENGTH));
    }

    void save() throws IOException {
        ruleVersion = 3;
        dictionaryVersion = DICTIONARY_VERSION;
        Files.createDirectories(FILE.getParent());
        Path temporary = Files.createTempFile(FILE.getParent(), "solitude-moderation-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(this) + System.lineSeparator());
            try {
                Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
