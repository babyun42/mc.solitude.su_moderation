package su.solitude.moderation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class ChatRules {
    enum TextMatch { NONE, COMPLIMENT, MENTION, INSULT }

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern PUBLIC_CHECK = Pattern.compile("(?:[a-z0-9_]{1,16}[, ]+)?(?:вызываю (?:тебя|[a-z0-9_]{1,16})|иди|го|пошли) на проверку (?:на )?чит(?:ы|ов)[.!]*");
    private static final Pattern CONTACT = Pattern.compile("(?:мой|моя|добавь(?:те)? меня в)\\h+(?:дискорд|дс|вк|тг|телеграм|discord|telegram|vk)(?:\\h*[:=—-]\\h*|\\h+)@?[a-z0-9_.]{3,32}[!]*"
            + "|(?:мой |моя )?(?:https?://)?(?:vk\\.com|t\\.me|discord\\.com/users)/[a-z0-9_.]{3,64}");
    private static final Pattern PHONE = Pattern.compile("(?<![\\p{L}\\d_.])(?:\\+\\h*)?\\d(?:[\\h()–—-]{0,4}\\d){6,14}(?![\\p{L}\\d_]|\\.\\d)");
    private static final Pattern PHONE_HINT = Pattern.compile("(?U)\\b(?:номер(?:а|ок)?|тел(?:ефон\\w*)?|мобил\\w*|(?:по)?звон\\w*|ватсап\\w*|whatsapp|phone|call)\\b");
    private static final Pattern RU_PHONE = Pattern.compile("(?:[78][3489]\\d{9}|9\\d{9})");
    private static final Pattern PHONE_GROUPS = Pattern.compile("(?:[78][ –—-]?)?\\(?\\d{3}\\)?[ –—-]?\\d{3}[ –—-]?\\d{2}[ –—-]?\\d{2}");
    private static final Pattern GAME_NUMBER = Pattern.compile("(?U)\\b(?:id|ид|сид|seed|коорд\\w*|баланс|заказ\\w*|заявк\\w*|жалоб\\w*)[ :=#№-]*$");
    private static final Pattern CARD_NUMBER = Pattern.compile("\\d(?:[\\h‐‑–—-]*+\\d){14,}+");
    private static final Pattern CARD_GROUPS = Pattern.compile("\\d{4}(?:[\\h‐‑–—-]+\\d{4}){3}(?:[\\h‐‑–—-]+\\d{2,3})?");
    private static final Pattern CARD_HINT = Pattern.compile("(?U)\\b(?:карт(?:а|ы|у|е|очка|очки|очку)|банк\\w*|перевод\\w*|сбер\\w*|альфа|тинькофф|visa|mastercard|card)\\b");
    private static final Pattern GAME_CARD = Pattern.compile("(?U)\\b(?:сид|seed|id|ид|коорд\\w*|баланс|заказ\\w*|заявк\\w*|жалоб\\w*|код|номер сервера)(?: (?:мира|карты|игрока|сервера))?[ :=#№_-]*$");
    private static final Pattern GAME_GREETING = Pattern.compile("(?:гг|gg|ггвп|ggwp)[ ,!]+(?:тебе|вам)[ ,]+[\\p{L}\\d_]{1,16}[.!]*");
    private static final Pattern DIRECT_INSULT = Pattern.compile("(?:ты (?:просто |полный )?(?:идиот|дебил|урод|тварь|мразь|дурак|долбоеб|придурок)|you(?: are|'re) (?:an? )?(?:idiot|moron|asshole))[.!]*");
    private static final String REPORT_VERB = "(?:(?:(?:на)?писал|сказал|говорил|назвал|обозвал)[аи]?|пишет|пишешь|пишут|говорит|говоришь|говорят|называет|называют)";
    private static final Pattern REPORT = Pattern.compile("(?U)\\b(?:цитирую|цитата|"
            + "(?:ты|он|она|они|игрок|мне|меня)\\s+(?:(?:мне|меня|в войсе|в чате)\\s+)?" + REPORT_VERB
            + "|(?:ты|он|она|они)\\s+решил[аи]?\\s+(?:мне\\s+)?(?:написать|писать|сказать)"
            + "|" + REPORT_VERB + "\\s+(?:мне|меня)|(?:мне|тебе|ему|ей)\\s+(?:написать|сказать|писать))\\b");
    private static final Pattern REPORT_TAIL = Pattern.compile("(?:[ ,:]+(?:мне|меня|что|я|в войсе|в чате)){0,4}[ :«\"—-]*");
    private static final Pattern QUOTE = Pattern.compile("«[^»]+»|\"[^\"]+\"|“[^”]+”|„[^“]+“");
    private static final Pattern RESUME = Pattern.compile("(?U)[.!?;…\\r\\n]|,\\s*(?:а|но|зато)\\b|\\b(?:а|но) я (?:скажу|говорю|считаю)\\b");

    record DirectMatch(Violation kind, boolean card) {
        static final DirectMatch NONE = new DirectMatch(null, false);
    }

    static Violation directViolation(String message) {
        return directMatch(message).kind();
    }

    static DirectMatch directMatch(String message) {
        String text = normalize(message).strip();
        if (PUBLIC_CHECK.matcher(text).matches()) return new DirectMatch(Violation.CHECK, false);
        if (publishesCard(text)) return new DirectMatch(Violation.CONTACTS, true);
        if (CONTACT.matcher(text).matches() || publishesPhone(text)) return new DirectMatch(Violation.CONTACTS, false);
        if (DIRECT_INSULT.matcher(text).matches()) return new DirectMatch(Violation.INSULT, false);
        return DirectMatch.NONE;
    }

    // Detect a publication by its format; a typo in a digit must not defeat the warning.
    private static boolean publishesCard(String text) {
        if (text.length() < 15) return false;
        var matches = CARD_NUMBER.matcher(text);
        while (matches.find()) {
            int start = matches.start(), end = matches.end();
            if (start > 0 && (Character.isLetter(text.charAt(start - 1)) || text.charAt(start - 1) == '_')
                    || end < text.length() && (Character.isLetter(text.charAt(end)) || text.charAt(end) == '_')
                    || GAME_CARD.matcher(text).region(0, start).find()) continue;
            String number = matches.group();
            String digits = number.replaceAll("\\D", "");
            int size = digits.length();
            if (size > 19 || digits.chars().allMatch(c -> c == digits.charAt(0))) continue;
            if (CARD_HINT.matcher(text).find() || CARD_GROUPS.matcher(number).matches()) return true;
            if (size == 15 && (digits.startsWith("34") || digits.startsWith("37"))) return true;
            if (number.length() == size && "234569".indexOf(digits.charAt(0)) >= 0
                    && (size == 16 || size >= 18 && validCardChecksum(digits))) return true;
        }
        return false;
    }

    // Bare 18–19 digit numbers are often game seeds or IDs. Require a Luhn check there.
    private static boolean validCardChecksum(String digits) {
        int sum = 0;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if ((digits.length() - i) % 2 == 0) digit *= 2;
            sum += digit > 9 ? digit - 9 : digit;
        }
        return sum % 10 == 0;
    }

    private static boolean publishesPhone(String text) {
        var matches = PHONE.matcher(text);
        while (matches.find()) {
            String number = matches.group();
            String digits = number.replaceAll("\\D", "");
            // Don't treat arbitrary IDs, coordinates or a request for a number as a contact.
            if (digits.chars().allMatch(c -> c == digits.charAt(0)) || GAME_NUMBER.matcher(text).region(0, matches.start()).find()) continue;
            if (PHONE_HINT.matcher(text).find() || number.startsWith("+") && digits.length() >= 10) return true;
            if (RU_PHONE.matcher(digits).matches() && PHONE_GROUPS.matcher(number).matches()) return true;
        }
        return false;
    }

    static boolean gameGreeting(String text) {
        return GAME_GREETING.matcher(normalize(text).strip()).matches();
    }

    private static final Pattern CLAUSE_END = Pattern.compile("[.!?;…\\r\\n]+");
    private static final Pattern INNER_DOT = Pattern.compile("(?<=\\p{L})[.·]+(?=\\p{L})");
    private static final Pattern DECORATED = Pattern.compile("[\\p{L}\\p{N}]+(?:[.*·_@-]+[\\p{L}\\p{N}]+)+");
    private static final Pattern SEPARATORS = Pattern.compile("[.·_-]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final int MAX_JOINED = 40;
    private static final Pattern IGNORED = Pattern.compile("(?i)§[0-9a-fk-orx]|\\p{Cf}");
    private static final Pattern ADMISSION = Pattern.compile("(?:(?:да|признаюсь)[,:]?\\h+)?я\\h+"
            + "(?:играю\\h+с\\h+(?:читами|читом|киллаурой)|(?:использую|юзаю)\\h+читы)[.!]*");
    private static final Set<String> VOICE_LINKS = Set.of("это", "просто", "реально", "вообще", "такая", "такой",
            "полный", "полная", "настоящий", "настоящая", "очень", "твоя", "твой", "его", "ее", "ваша", "ваш",
            "твою", "твоей", "твоего", "вашу", "вашей", "вашего", "этого", "этой", "модератора", "модера",
            "админа", "администратора", "читера", "игрока", "у", "тебя", "него", "нее", "вас", "она", "он",
            "настоящее", "такие", "твои", "твоих", "твоим", "ваши", "ваших", "же", "прям", "прямо",
            "your", "ur", "yo", "his", "her", "their", "is", "s", "was", "are", "a", "an", "such", "so", "very", "really", "fucking");
    private static final Set<String> NEGATIONS = Set.of("не", "not", "never", "dont", "don't", "isn't", "isnt", "no");
    private static final Pattern PRAISE = Pattern.compile("(?:хорош|добр|красив|прекрасн|замечательн|отличн|великолепн|"
            + "лучш|умн|мил|крут|классн|чудесн|прелестн|заботлив|любим|славн|потрясающ|восхитительн|красивейш)"
            + "(?:ая|яя|ое|ее|ые|ие|ой|ый|ий|ей|ую|юю|ого|его|ому|ему|ым|им|ых|их|ыми|ими|а|ы|и)?"
            + "|красав(?:иц[аыеу]|чик[аи]?)|умниц[аы]|молод(?:ец|цы)|люблю|любим|обожаю|уважаю|горжусь|спасибо|респект"
            + "|nice|kind|beautiful|lovely|great|good|best|amazing|awesome|wonderful|love|respect");
    private static final Set<String> PRAISE_LINKS = Set.of("самая", "самый", "самые", "самой", "самого", "самых", "самую",
            "так", "оч", "безумно", "невероятно", "меня", "моя", "мой", "мои", "мою", "моей", "моего", "моих",
            "свою", "своего", "своих", "своей", "своим", "своими", "и", "both", "and", "my", "the");
    private static final Pattern CENSORED = Pattern.compile("(?<=[a-z])[*·_]+(?=[a-z])");
    private static final Pattern MASKED_FUCK = Pattern.compile("\\bf\\*+c?k\\b");
    private static final Pattern MASKED_BITCH = Pattern.compile("\\bb\\*+tch\\b");
    private static final Set<String> INTERJECTIONS = Set.of("сука", "блядь", "блять");
    private static final List<Rule> CHAT_TAUNTS = rules("в гробу видал\nв гробу видел\nна хую вертел\nна члене вертел\nотымел*\nпереебал*");
    private static final Set<String> DIRECTED = Set.of("твою", "твоего", "твоих", "вашу", "вашего", "ваших");
    private static final Set<String> SUBJECT = Set.of("твоя", "твой", "твои", "ваша", "ваш", "ваши");
    private static final Set<String> OTHER_TARGETS = Set.of("твоей", "вашей", "your", "ur", "yo", "модератора", "админа", "читера", "игрока");
    private static final Set<String> QUESTION_WORDS = Set.of("где", "куда", "когда", "откуда", "почему", "зачем", "как", "where", "when", "why", "how");
    private static final Set<String> SELF = Set.of("мой", "моя", "мое", "мои", "мою", "моей", "моего", "моих", "моему",
            "моим", "моими", "моем", "моею", "наш", "наша", "наше", "наши", "нашу", "наших", "нашей", "нашего",
            "нашим", "нашими", "нашему", "нашем", "my", "our");
    private static final Set<String> FAMILY_MODIFIERS = Set.of("родной", "родная", "родные", "старший", "старшая", "младший",
            "младшая", "тоже", "вообще", "же", "просто", "такая", "такой", "очень");
    private static final Set<String> REFLEXIVE = Set.of("свой", "своя", "свои", "своего", "свою", "своей", "своих", "своим", "своими");
    private static final Pattern TAUNT_END = Pattern.compile("(?:на (?:шашлык|мясо|помойку|свалку)|в утиль)(?: (?:пущу|пустим|отправлю|отправим|пустил))?");
    private static final Set<String> TAUNT_START = Set.of("а", "да", "я", "мы", "го", "давай", "лучше", "пущу", "пустим", "отправлю", "отправим");
    private final List<Rule> relatives;
    private final List<Rule> insults;
    private final List<Rule> phrases;
    private final List<Rule> voicePhrases;
    private final Map<String, List<String>> joinedPhrases;
    private final Set<String> russian = new HashSet<>();
    private final Set<String> stems = new HashSet<>();
    private final Map<String, String> english = new HashMap<>();
    private final Map<String, List<String>> spellings = new HashMap<>();
    private record Custom(PenaltyRule rule, List<Rule> phrases) {}
    private final List<Custom> custom;

    ChatRules(String relatives, String insults, String phrases) {
        this(relatives, insults, phrases, List.of());
    }

    ChatRules(String relatives, String insults, String phrases, List<PenaltyRule> penalties) {
        custom = penalties.stream().filter(r -> r.trigger() == Violation.CUSTOM && r.enabled())
                .map(r -> new Custom(r, customPhrases(r.phrases()))).toList();
        // Old configurations use a prefix that also matches «материал» and «материк».
        this.relatives = rules(relatives.lines().map(line -> normalize(line.strip()).equals("матер*")
                ? "матерь\nматери\nматерью\nматерей\nматерям\nматерями\nматерях" : line).collect(Collectors.joining("\n")));
        this.insults = rules(insults);
        this.phrases = rules(phrases);
        for (var links : List.of(VOICE_LINKS, SELF, NEGATIONS, REFLEXIVE)) russian.addAll(links);
        for (var dictionary : List.of(this.relatives, this.insults, this.phrases)) {
            for (var rule : dictionary) for (String word : rule.terms) {
                if (word.matches("[a-z]{3,}")) english.putIfAbsent(englishKey(word), word);
                if (word.matches("[а-я]{3,24}")) {
                    russian.add(word);
                    if (rule.lastTermIsPrefix && word.equals(rule.terms.getLast())) stems.add(word);
                }
                if (word.matches("[а-я]{4,24}")) {
                    var candidates = spellings.computeIfAbsent(word.substring(0, 2), ignored -> new ArrayList<>());
                    if (!candidates.contains(word)) candidates.add(word);
                }
            }
        }
        voicePhrases = this.phrases.stream().filter(rule -> rule.terms.size() > 1).toList();
        joinedPhrases = voicePhrases.stream().map(rule -> fold(String.join("", rule.terms)))
                .filter(key -> key.length() >= 5 && key.length() <= MAX_JOINED).distinct()
                .collect(Collectors.groupingBy(key -> key.substring(0, 2)));
    }

    private static List<Rule> customPhrases(String text) {
        return rules(text.replace(',', '\n').replace(';', '\n'));
    }

    static boolean hasPhrases(String text) { return !customPhrases(text).isEmpty(); }

    PenaltyRule customRule(String text) {
        if (custom.isEmpty()) return null;
        List<String> words = tokens(normalize(text));
        for (Custom entry : custom) {
            for (int i = 0; i < words.size(); i++) {
                if (matchesAt(entry.phrases, words, i)) return entry.rule;
            }
        }
        return null;
    }

    // Chat only: recover disguised phrases without changing the displayed evidence or the voice dictionary.
    TextMatch checkText(String message) {
        TextMatch result = classifyText(message, false);
        return result == TextMatch.COMPLIMENT ? TextMatch.NONE : result;
    }

    TextMatch classifyText(String message, boolean learned) {
        return classifyText(message, learned, false);
    }

    boolean fragmentInsult(String combined) {
        return classifyText(combined, false, true) == TextMatch.INSULT;
    }

    private TextMatch classifyText(String message, boolean learned, boolean fragments) {
        TextMatch match = TextMatch.NONE;
        String original = MARKS.matcher(normalize(message)).replaceAll("");
        String text = ownWords(original);
        boolean learnedMatch = learned && text.equals(original);
        text = MASKED_FUCK.matcher(text).replaceAll("fuck");
        text = MASKED_BITCH.matcher(text).replaceAll("bitch");
        text = DECORATED.matcher(text).replaceAll(m -> restoreDecorated(m.group()));
        text = CENSORED.matcher(text).replaceAll("");
        for (String clause : CLAUSE_END.split(INNER_DOT.matcher(text).replaceAll(" "))) {
            List<String> originalWords = tokens(clause);
            List<String> words = originalWords.stream().map(this::chatWord).toList();
            var filtered = withoutOwnFamily(words, originalWords);
            if (filtered != words) {
                learnedMatch = false;
                var literal = new ArrayList<>(originalWords);
                for (int i = 0; i < filtered.size(); i++) if (filtered.get(i).equals("#")) literal.set(i, "#");
                originalWords = literal;
                words = filtered;
            }
            if (matchesWords(words)) {
                if (matchesTextInsult(words, fragments)) return TextMatch.INSULT;
                // A fuzzy spelling on its own is too weak to flag a name or an ordinary word.
                if (matchesWords(originalWords) && match != TextMatch.MENTION) {
                    match = praisesFamily(originalWords) ? TextMatch.COMPLIMENT : TextMatch.MENTION;
                }
            }
            List<String> folded = words.stream().map(ChatRules::fold).toList();
            for (int i = 0; i < folded.size(); i++) {
                if (!joinedInsult(folded, i)) continue;
                if (!negated(words, i)) return TextMatch.INSULT;
                match = TextMatch.MENTION;
            }
        }
        // Feedback keys discard punctuation and spaces. Don't let an old decision
        // override a neutral mention, a denial or praise in the current sentence.
        return learnedMatch && match == TextMatch.NONE ? TextMatch.INSULT : match;
    }

    // Keep a barrier in place of each first-person reference. Another target in the same
    // sentence still matters, and words on opposite sides must never form a new phrase.
    private List<String> withoutOwnFamily(List<String> words, List<String> literal) {
        ArrayList<String> filtered = null;
        for (int i = 0; i < words.size(); i++) {
            boolean shared = filtered != null && i >= 2 && filtered.get(i - 2).equals("#")
                    && (literal.get(i - 1).equals("и") || literal.get(i - 1).equals("and"));
            if (!shared && !ownReference(literal, i) && (words == literal || !ownReference(words, i))) continue;
            String word = words.get(i);
            if (!matchesAt(relatives, words, i) && !(word.length() >= 6 && joinedInsult(List.of(fold(word)), 0))) continue;
            if (filtered == null) filtered = new ArrayList<>(words);
            filtered.set(i, "#");
        }
        return filtered == null ? words : filtered;
    }

    private boolean ownReference(List<String> words, int i) {
        int j = i - 1;
        while (j >= 0 && i - j <= 3 && (FAMILY_MODIFIERS.contains(words.get(j)) || matchesAt(insults, words, j))) j--;
        if (j >= 0 && (SELF.contains(words.get(j)) || firstPersonAt(words, j - 1))) return true;
        if (j >= 1 && REFLEXIVE.contains(words.get(j))) {
            for (int k = j - 1; k >= 0 && j - k <= 3; k--) {
                String subject = words.get(k);
                if (subject.equals("я") || subject.equals("мы")) return true;
                if (subject.equals("ты") || subject.equals("вы") || subject.equals("он") || subject.equals("она")) return false;
            }
        }
        if (j >= 0 && (SUBJECT.contains(words.get(j)) || DIRECTED.contains(words.get(j)))) return false;
        return firstPersonAt(words, i + 1) || i + 1 < words.size() && SELF.contains(words.get(i + 1))
                && !matchesAt(relatives, words, i + 2);
    }

    private static boolean firstPersonAt(List<String> words, int i) {
        return i >= 0 && i + 1 < words.size() && words.get(i).equals("у")
                && (words.get(i + 1).equals("меня") || words.get(i + 1).equals("нас"));
    }

    // Every relative in the clause must be part of the compliment. Check the original spelling,
    // so typo correction cannot turn an unrelated word into praise.
    private boolean praisesFamily(List<String> words) {
        boolean praised = false;
        for (int i = 0; i < words.size(); i++) {
            if (NEGATIONS.contains(words.get(i)) || matchesAt(insults, words, i) || matchesAt(CHAT_TAUNTS, words, i)) return false;
            if (!matchesAt(relatives, words, i)) continue;
            if (!nearPraise(words, i, -1) && !nearPraise(words, i, 1)) return false;
            praised = true;
        }
        return praised;
    }

    private boolean nearPraise(List<String> words, int relative, int direction) {
        for (int distance = 1; distance <= 5; distance++) {
            int i = relative + distance * direction;
            if (i < 0 || i >= words.size()) break;
            String word = words.get(i);
            if (PRAISE.matcher(word).matches()) return true;
            if (!PRAISE_LINKS.contains(word) && !VOICE_LINKS.contains(word) && !matchesAt(relatives, words, i)) break;
        }
        return false;
    }

    private static String englishKey(String word) {
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            int index = "0134578авсенкмортхуі".indexOf(c);
            if (index >= 0) c = "oieastbabcehkmoptxyi".charAt(index);
            if (key.isEmpty() || key.charAt(key.length() - 1) != c) key.append(c);
        }
        return key.toString();
    }

    private boolean knownRussian(String word) {
        if (russian.contains(word)) return true;
        for (int end = word.length() - 1; end >= Math.max(3, word.length() - 4); end--) {
            if (stems.contains(word.substring(0, end))) return true;
        }
        return false;
    }

    // Rejoin a decorated word only if the dictionary supports it. Keep punctuation between words.
    private String restoreDecorated(String raw) {
        if (raw.length() > MAX_JOINED) return raw;
        // A wildcard stem must not swallow a separate denial (e.g. «мамка-не»).
        for (String part : SEPARATORS.split(raw)) {
            if (NEGATIONS.contains(part) || NEGATIONS.contains(visualRussian(part))) return raw;
        }
        String key = visualRussian(SEPARATORS.matcher(raw).replaceAll("").replace('@', 'а'));
        int star = key.indexOf('*');
        if (star < 0) return knownRussian(key) ? key : raw;
        String left = key.substring(0, star), right = key.substring(star + 1);
        if (knownRussian(left + right)) return left + right;
        if (key.length() < 3 || right.contains("*")) return raw;
        for (char c = 'а'; c <= 'я'; c++) {
            String candidate = left + c + right;
            if (knownRussian(candidate)) return candidate;
        }
        return raw;
    }

    private String visualRussian(String word) {
        String mapped = word.replace("bl", "ы").replace("bi", "ы").replace("ьl", "ы").replace("ьi", "ы").replace("ьı", "ы")
                .replace("10", "ю").replace('0', 'о').replace('3', 'з').replace('6', 'б')
                .replace('8', 'в').replace('9', 'я').replace('і', 'и').replace('є', 'е').replace('ӏ', 'л')
                .replace('α', 'а').replace('ο', 'о').replace('ρ', 'р').replace('χ', 'х');
        // Ambiguous substitutions only count for a complete dictionary word.
        if (mapped.endsWith("b") || mapped.indexOf('4') >= 0) {
            String alternate = mapped.endsWith("b") ? mapped.substring(0, mapped.length() - 1) + "ь" : mapped;
            alternate = fold(alternate.replace('4', 'а'));
            if (russian.contains(alternate)) return alternate;
        }
        return fold(mapped.replace('4', 'ч'));
    }

    private String chatWord(String word) {
        if (word.length() < 2) return word;
        boolean cyrillic = word.chars().anyMatch(c -> c >= 'а' && c <= 'я');
        if (!cyrillic) {
            String en = english.get(englishKey(word));
            if (en != null) return en;
        }
        String key = visualRussian(word);
        if (knownRussian(key)) return key;
        if (word.length() <= 25 && word.chars().anyMatch(c -> c >= 'a' && c <= 'z')) {
            String phonetic = visualRussian(word.replace("sh", "ш").replace("ya", "я").replace("yu", "ю")
                    .replace("ju", "ю").replace("lu", "лю").replace("лu", "лю").replace('b', 'б').replace('d', 'д')
                    .replace('l', 'л').replace('n', 'н').replace('i', 'и').replace('y', 'ы').replace('u', 'у')
                    .replace('v', 'в').replace('s', 'с').replace('h', 'х').replace('r', 'р'));
            if (knownRussian(phonetic)) return phonetic;
        }
        if (!cyrillic) return word;
        if (key.startsWith("материк") || key.startsWith("материал")) return key;
        if (key.length() < 4 || key.length() > 25) return key;
        var candidates = spellings.get(key.substring(0, 2));
        if (candidates == null || candidates.contains(key)) return key;
        if (key.equals("шлюшки") && candidates.contains("шлюхи")) return "шлюхи";
        for (String expected : candidates) {
            if (oneTypo(key, expected)) return expected;
        }
        return key;
    }

    private static boolean negated(List<String> words, int start) {
        if (start == 0) return false;
        String prev = words.get(start - 1);
        return NEGATIONS.contains(prev) || start >= 2 && (prev.equals("t") && words.get(start - 2).equals("don")
                || (prev.equals("a") || prev.equals("an")) && NEGATIONS.contains(words.get(start - 2)));
    }

    private static String fold(String token) {
        StringBuilder result = new StringBuilder(token.length());
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            int lookalike = "abcehkmoptxy".indexOf(c);
            if (lookalike >= 0) c = "авсенкмортху".charAt(lookalike);
            if (result.isEmpty() || result.charAt(result.length() - 1) != c) result.append(c);
        }
        return result.toString();
    }

    // Remove quoted/reported speech before matching. The current author must not be sanctioned
    // for repeating an insult that another player wrote or said.
    private static String ownWords(String text) {
        String quoted = QUOTE.matcher(text).replaceAll(";");
        var report = REPORT.matcher(quoted);
        if (!report.find()) return quoted;
        var boundary = RESUME.matcher(quoted);
        StringBuilder result = new StringBuilder(quoted.length());
        int cursor = 0;
        do {
            result.append(quoted, cursor, report.start()).append(';');
            if (!boundary.find(report.end())) return result.toString();
            cursor = boundary.end();
        } while (report.find(cursor));
        return result.append(quoted, cursor, quoted.length()).toString();
    }

    static boolean introducesQuote(String message) {
        String text = normalize(message);
        var report = REPORT.matcher(text);
        while (report.find()) if (REPORT_TAIL.matcher(text).region(report.end(), text.length()).matches()) return true;
        return false;
    }

    private boolean joinedInsult(List<String> words, int start) {
        String token = words.get(start);
        if (token.length() > MAX_JOINED) return false;
        // Match whole runs only. Never search arbitrary substrings of longer words or join across sentences.
        StringBuilder key = new StringBuilder();
        List<String> candidates = null;
        for (int j = start; j < words.size() && key.length() + words.get(j).length() <= MAX_JOINED; j++) {
            if (words.get(j).equals("#")) break;
            key.append(words.get(j));
            if (key.length() < 2) continue;
            if (candidates == null) candidates = joinedPhrases.get(key.substring(0, 2));
            if (candidates == null) break;
            if (key.length() < 5) continue;
            String actual = key.toString();
            // Separate words have already gone through spelling checks. Correcting them again
            // as one long word would bypass the short-word guard («матч» vs «мать»).
            for (String expected : candidates) {
                if (actual.equals(expected) || j == start && oneTypo(actual, expected)) return true;
            }
        }
        // Also recognize a fused relative + insult even without a separate entry in the phrase list.
        if (token.length() < 6) return false;
        for (Rule relative : relatives) {
            if (relative.terms.size() != 1) continue;
            String family = relative.terms.getFirst();
            if (token.startsWith(family) && matchesAt(insults, List.of(chatWord(token.substring(family.length()))), 0)) return true;
            if (token.endsWith(family) && matchesAt(insults, List.of(chatWord(token.substring(0, token.length() - family.length()))), 0)) return true;
        }
        return false;
    }

    static boolean admitsCheating(String message) {
        return ADMISSION.matcher(normalize(message).strip()).matches();
    }

    // Chat additionally has directed retorts and references to other players by name.
    private boolean matchesTextInsult(List<String> words, boolean fragments) {
        // Adjacency alone is weak across messages (e.g. «дед» followed by «идиот»).
        // Require a target or an actual phrase, including split and disguised phrases.
        if (matchesInsult(words, fragments)) return true;
        for (int i = 0; i < words.size(); i++) {
            if (negated(words, i)) continue;
            if (matchesAt(phrases, words, i)) return true;
            if (linked(words, i, relatives, CHAT_TAUNTS) || linked(words, i, CHAT_TAUNTS, relatives)) return true;
            // In chat the possessive between the relative and the insult can be a player's nick.
            if (i + 2 < words.size() && Character.UnicodeScript.of(words.get(i).codePointAt(0)) == Character.UnicodeScript.CYRILLIC
                    && matchesAt(relatives, words, i)
                    && !negated(words, i + 2) && SolitudeModeration.validUsername(words.get(i + 1))
                    && matchesAt(insults, words, i + 2)) return true;
        }
        // A directed taunt, not an invitation such as «позвал твою маму на шашлык».
        for (int i = 0; i + 3 < words.size(); i++) {
            if (directedFamily(words.subList(i, i + 2), DIRECTED)
                    && TAUNT_END.matcher(String.join(" ", words.subList(i + 2, words.size()))).matches()) return true;
            String word = words.get(i);
            if (!TAUNT_START.contains(word) && !(i == 0 && !NEGATIONS.contains(word) && SolitudeModeration.validUsername(word))) break;
        }
        return false;
    }

    private boolean directedFamily(List<String> words, Set<String> possessives) {
        return words.size() == 2 && (possessives.contains(words.getFirst()) && matchesAt(relatives, words, 1)
                || possessives.contains(words.getLast()) && matchesAt(relatives, words, 0));
    }

    boolean tauntingReply(String question, String reply) {
        if (!question.endsWith("?") || reply.contains("?")) return false;
        List<String> q = tokens(normalize(question));
        if (q.size() < 2) return false;
        List<String> answer = tokens(ownWords(normalize(reply))).stream().map(this::chatWord).toList();
        if (q.getFirst().equals("кого")) {
            var tail = q.subList(1, q.size());
            return answer.size() >= 2 && directedFamily(answer.subList(0, 2), DIRECTED)
                    && (answer.size() == 2 || answer.subList(2, answer.size()).equals(tail))
                    && TAUNT_END.matcher(String.join(" ", tail)).matches();
        }
        if (!q.getFirst().equals("кто") || !directedFamily(answer, SUBJECT)) return false;
        int start = q.get(1).equals("тут") || q.get(1).equals("здесь") ? 2 : 1;
        return start + 1 == q.size() && matchesAt(insults, q, start);
    }

    boolean matchesVoiceInsult(List<String> recognizedWords) {
        // Preserve empty recognition slots as barriers between uncertain words.
        String transcript = normalize(String.join(" ", recognizedWords)).replace("'s", " s");
        for (String part : ownWords(transcript).split(";")) {
            var words = List.of(part.split(" "));
            if (matchesInsult(withoutOwnFamily(words, words), false)) return true;
        }
        return false;
    }

    private boolean matchesInsult(List<String> words, boolean fragments) {
        for (int i = 0; i < words.size(); i++) {
            if (negated(words, i)) continue;
            if (matchesAt(voicePhrases, words, i)) return true;
            int end = linkedEnd(words, i, relatives, insults);
            if (end < 0 && !INTERJECTIONS.contains(words.get(i))) end = linkedEnd(words, i, insults, relatives);
            if (end < 0) continue;
            if (!fragments) return true;
            int start = Math.max(0, i-2);
            if (words.subList(start, i).stream().anyMatch(QUESTION_WORDS::contains)) continue;
            for (int j = start; j < end; j++) {
                String word = words.get(j);
                if (SUBJECT.contains(word) || DIRECTED.contains(word) || OTHER_TARGETS.contains(word)
                        || j > 0 && words.get(j-1).equals("у") && (word.equals("тебя") || word.equals("вас"))) return true;
            }
        }
        return false;
    }

    boolean mentionsFamily(List<String> words) {
        return mentionsFamily(words, 0);
    }

    boolean mentionsFamily(List<String> words, int start) {
        words = withoutOwnFamily(words, words);
        for (int i = start; i < words.size(); i++) {
            if (matchesAt(relatives, words, i)) return true;
        }
        return false;
    }

    static boolean voiceLink(String word) {
        return VOICE_LINKS.contains(word) || SELF.contains(word) || word.equals("меня") || word.equals("нас");
    }

    private static boolean linked(List<String> words, int start, List<Rule> first, List<Rule> second) {
        return linkedEnd(words, start, first, second) >= 0;
    }

    private static int linkedEnd(List<String> words, int start, List<Rule> first, List<Rule> second) {
        for (Rule rule : first) {
            if (!rule.matches(words, start)) continue;
            int end = start + rule.terms.size();
            // Only join nearby words connected by common modifiers, never across an uncertain word or pause.
            int limit = Character.UnicodeScript.of(words.get(start).codePointAt(0)) == Character.UnicodeScript.LATIN ? 4 : 2;
            for (int next = end; next < words.size() && next <= end + limit; next++) {
                if (matchesAt(second, words, next)) return next;
                if (!VOICE_LINKS.contains(words.get(next))) break;
            }
        }
        return -1;
    }

    private boolean matchesWords(List<String> words) {
        for (int i = 0; i < words.size(); i++) {
            if (matchesAt(relatives, words, i) || matchesAt(phrases, words, i)) return true;
        }
        return false;
    }

    private static String normalize(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return IGNORED.matcher(normalized).replaceAll("").replace('ё', 'е');
    }

    private static List<String> tokens(String text) {
        return WORD.matcher(text).results().map(MatchResult::group).toList();
    }

    private static List<Rule> rules(String text) {
        List<Rule> result = new ArrayList<>();
        text.lines().map(String::strip).distinct().forEach(line -> {
            List<String> words = tokens(normalize(line));
            if (!words.isEmpty()) {
                result.add(new Rule(words, line.endsWith("*")));
            }
        });
        return result;
    }

    private static boolean matchesAt(List<Rule> rules, List<String> words, int start) {
        for (Rule rule : rules) {
            if (rule.matches(words, start)) {
                return true;
            }
        }
        return false;
    }

    // The first two letters already match. Avoid turning short words like «матч» into «мать».
    private static boolean oneTypo(String actual, String expected) {
        int a = actual.length(), b = expected.length();
        if (Math.abs(a - b) > 1 || a < 5 || b < 5 || actual.charAt(0) != expected.charAt(0)
                || actual.charAt(1) != expected.charAt(1)) return false;
        int i = 2, j = 2, errors = 0;
        while (i < a && j < b) {
            if (actual.charAt(i) == expected.charAt(j)) {
                i++;
                j++;
            } else if (++errors > 1) return false;
            else if (a > b) i++;
            else if (b > a) j++;
            else if (i + 1 < a && actual.charAt(i) == expected.charAt(j + 1)
                    && actual.charAt(i + 1) == expected.charAt(j)) {
                i += 2;
                j += 2;
            }
            else {
                i++;
                j++;
            }
        }
        return errors + (a - i) + (b - j) <= 1;
    }

    private record Rule(List<String> terms, boolean lastTermIsPrefix) {
        boolean matches(List<String> words, int start) {
            if (start + terms.size() > words.size()) {
                return false;
            }
            for (int i = 0; i < terms.size(); i++) {
                String actual = words.get(start + i);
                String expected = terms.get(i);
                boolean prefix = lastTermIsPrefix && i == terms.size() - 1;
                if (prefix ? !actual.startsWith(expected) : !actual.equals(expected)) {
                    return false;
                }
            }
            return true;
        }

    }
}
