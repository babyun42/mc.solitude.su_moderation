package su.solitude.moderation;

import su.solitude.moderation.Violation.Penalty;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A row in the penalty menu. Built-in IDs also identify feedback saved before 0.3.5. */
record PenaltyRule(String id, String name, Violation trigger, String phrases, PenaltyPlan plan) {
    static final int LIMIT = 65; // Preserve all 64 legacy rows when adding the AFK rule.

    PenaltyRule {
        if (trigger != Violation.CUSTOM && trigger != null) id = trigger.name();
        else if (id == null || !id.matches("[0-9a-f-]{36}")) id = UUID.randomUUID().toString();
        name = name == null ? "" : name.strip();
        phrases = trigger == Violation.CUSTOM && phrases != null ? phrases.strip() : "";
    }

    PenaltyRule withPlan(PenaltyPlan value) {
        return new PenaltyRule(id, name, trigger, phrases, value);
    }

    boolean enabled() { return plan.enabled() && !plan.steps().isEmpty(); }

    static PenaltyPlan defaults(Violation trigger, String name) {
        return PenaltyPlan.defaults(trigger, trigger == Violation.CUSTOM
                ? new Penalty(trigger.preset.action(), trigger.preset.duration(), name) : null);
    }

    static List<PenaltyRule> migrate(Map<Violation, PenaltyPlan> plans, Map<Violation, Penalty> legacy) {
        var result = new ArrayList<PenaltyRule>();
        for (Violation kind : Violation.values()) {
            if (kind == Violation.CUSTOM) continue;
            PenaltyPlan plan = plans == null ? null : plans.get(kind);
            if (plan == null) plan = PenaltyPlan.defaults(kind, legacy == null ? null : legacy.get(kind));
            result.add(new PenaltyRule(null, kind.label, kind, "", plan));
        }
        return List.copyOf(result);
    }

    static List<PenaltyRule> validate(List<PenaltyRule> rules) {
        var ids = new HashSet<String>();
        return rules.stream().filter(r -> r != null && r.trigger != null && r.plan != null
                && !r.name.isEmpty() && r.name.length() <= 32 && r.phrases.length() <= 512
                && (r.trigger != Violation.CUSTOM || ChatRules.hasPhrases(r.phrases)) && ids.add(r.id))
                .limit(LIMIT).toList();
    }

    // Only replace the exact, unedited 0.3.8 presets. A missing old ID was deliberately deleted.
    static List<PenaltyRule> upgrade(List<PenaltyRule> saved) {
        var result = new ArrayList<PenaltyRule>();
        var old = java.util.EnumSet.of(Violation.SPAM, Violation.ADVERTISING, Violation.RELATIVES,
                Violation.LOUD, Violation.MUSIC, Violation.ADMISSION);
        for (var rule : saved) {
            Violation kind = rule.trigger;
            if (old.contains(kind) && rule.name.equals(kind.label)) {
                String reason = kind == Violation.MUSIC ? "Воспроизведение музыки в голосовом чате"
                        : kind.preset.reason().replaceFirst("^\\d+\\.\\d+ — ", "");
                var warning = new Penalty(Violation.Action.WARN, "", reason);
                var end = new Penalty(kind.preset.action(), kind.preset.duration(), reason);
                if (rule.plan.equals(new PenaltyPlan(true, 24, false, List.of(warning, warning, end)))) {
                    rule = rule.withPlan(defaults(kind, rule.name));
                }
            }
            result.add(rule);
        }
        for (var rule : migrate(null, null)) {
            if (result.size() >= LIMIT) break;
            if (!old.contains(rule.trigger) && result.stream().noneMatch(r -> r.trigger == rule.trigger)) result.add(rule);
        }
        return List.copyOf(result);
    }
}
