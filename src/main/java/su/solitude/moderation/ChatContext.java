package su.solitude.moderation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Short-lived public chat only. A case keeps its own small excerpt for the review button. */
final class ChatContext {
    private static final long HISTORY = TimeUnit.SECONDS.toNanos(60);
    private static final long FRAGMENTS = TimeUnit.SECONDS.toNanos(20);
    private static final long REPLY = TimeUnit.SECONDS.toNanos(8);
    private static final Pattern ADDRESS = Pattern.compile("^@?([A-Za-z0-9_]{1,16})[,:]?\\h+(.+)$");
    private static final Pattern DENIAL = Pattern.compile("(?iu)(?:^|\\s)(?:не|not|never|don't|dont)$");
    private final ArrayDeque<Line> recent = new ArrayDeque<>();
    private final ArrayList<Excerpt> following = new ArrayList<>();

    record Line(UUID author, String name, String text, long at, boolean complete) {}
    record Check(Excerpt excerpt, boolean reportedSpeech) {}
    record Excerpt(String evidence, Line question, boolean replyOnly, Line current, List<Line> lines) {
        private boolean addFollowing(Line next) {
            int after = lines.size() - lines.indexOf(current) - 1;
            if (after < 3 || next.author.equals(current.author)) lines.add(next);
            return after >= 4;
        }
    }

    void clear() {
        recent.clear();
        following.clear();
    }

    void expire(long now) {
        while (!recent.isEmpty() && now - recent.getFirst().at > HISTORY) recent.removeFirst();
        following.removeIf(view -> now - view.current.at > FRAGMENTS);
    }

    Excerpt check(ChatRules rules, UUID author, String name, String text, boolean insult, long now) {
        return analyze(rules, author, name, text, insult ? ChatRules.TextMatch.INSULT : rules.classifyText(text, false), now).excerpt();
    }

    Check analyze(ChatRules rules, UUID author, String name, String text, ChatRules.TextMatch family, long now) {
        expire(now);
        boolean insult = family == ChatRules.TextMatch.INSULT;
        boolean compliment = family == ChatRules.TextMatch.COMPLIMENT;
        Line previousOwn = recent.reversed().stream().filter(line -> line.author.equals(author)).findFirst().orElse(null);
        boolean reported = insult && previousOwn != null && now - previousOwn.at <= FRAGMENTS
                && ChatRules.introducesQuote(previousOwn.text);
        String evidence = insult && !reported ? text : null;
        String combined = text;
        // Keep compliments visible in context, but never splice them into adjacent messages.
        int fragments = compliment ? 3 : 1;
        var address = ADDRESS.matcher(text);
        boolean addressed = address.matches();
        String reply = addressed ? address.group(2) : text;
        boolean checkReply = !reported && !compliment;
        Line question = null;
        for (Line previous : recent.reversed()) {
            if (previous.author.equals(author)) {
                // Never reuse a previous detection or skip an intervening sentence by this author.
                if (previous.complete || now - previous.at > FRAGMENTS || previous.text.length() > 96) fragments = 3;
                if (fragments < 3 && text.length() <= 96 && !insult) {
                    if (DENIAL.matcher(previous.text).find()) {
                        evidence = null;
                        fragments = 3;
                        continue;
                    }
                    combined = previous.text + " " + combined;
                    fragments++;
                    if (evidence == null && rules.fragmentInsult(combined)) evidence = combined;
                }
            } else if (checkReply && (addressed ? previous.name.equalsIgnoreCase(address.group(1))
                    : previous == recent.getLast() && now - previous.at <= REPLY)) {
                checkReply = false;
                if (rules.tauntingReply(previous.text, reply)) question = previous;
            }
        }
        // Only a directed answer to a specific question can use another player's words for inference.
        // Never concatenate speakers or teach the standalone reply as an insult.
        boolean replyOnly = !reported && evidence == null && question != null;
        if (replyOnly) evidence = text;
        Line line = new Line(author, name, text, now, evidence != null || compliment);
        following.removeIf(view -> view.addFollowing(line));
        Excerpt view = null;
        if (evidence != null) {
            List<Line> lines = new ArrayList<>();
            int own = 0;
            for (Line previous : recent.reversed()) {
                if (previous.author.equals(author)) own++;
                if (lines.size() < 3 || previous == question || previous.author.equals(author) && own <= 2) lines.add(previous);
            }
            Collections.reverse(lines);
            lines.add(line);
            view = new Excerpt(evidence, question, replyOnly, line, lines);
            following.add(view);
            if (following.size() > 64) following.removeFirst();
        }
        recent.addLast(line);
        if (recent.size() > 64) recent.removeFirst();
        return new Check(view, reported);
    }
}
