package su.solitude.moderation;

import su.solitude.moderation.Violation.Action;
import su.solitude.moderation.Violation.Penalty;

import java.util.List;

record PenaltyPlan(boolean enabled, int hours, boolean repeatLast, List<Penalty> steps) {
    static final int LIMIT = 16;
    static final List<Integer> HOURS = List.of(1, 3, 6, 12, 24, 48, 72, 168, 720);

    PenaltyPlan {
        steps = steps == null ? List.of() : steps.stream().limit(LIMIT)
                .filter(p -> p != null && p.valid() && p.action() != Action.OFF).toList();
        if (!HOURS.contains(hours)) hours = 24;
    }

    static PenaltyPlan defaults(Violation kind, Penalty legacy) {
        Penalty end = legacy != null && legacy.valid() ? legacy : kind.preset;
        boolean enabled = end.action() != Action.OFF;
        if (!enabled) end = kind.preset;
        if (end.reason().matches("[0-9. ]+")) end = new Penalty(end.action(), end.duration(), kind.preset.reason());
        int count = legacy != null && kind != Violation.CUSTOM ? 2 : kind.warnings;
        Penalty warning = new Penalty(Action.WARN, "", kind.warning(end.reason()));
        if (!warning.valid()) warning = new Penalty(Action.WARN, "", end.reason());
        var steps = new java.util.ArrayList<>(java.util.Collections.nCopies(count, warning));
        if (end.action() != Action.WARN) steps.add(end);
        return new PenaltyPlan(enabled, 24, false, steps);
    }

    String actionLabel(int index, Penalty suggested) {
        if (suggested.action() != Action.WARN) return suggested.label();
        int start = index, end = index + 1;
        while (start > 0 && steps.get(start - 1).action() == Action.WARN) start--;
        while (end < steps.size() && steps.get(end).action() == Action.WARN) end++;
        return end - start == 1 ? "Варн" : "Варн " + (index - start + 1) + "/" + (end - start);
    }
}
