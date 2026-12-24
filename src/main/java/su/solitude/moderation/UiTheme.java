package su.solitude.moderation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Values are immutable so the settings draft can preview a theme without editing the live HUD. */
record UiTheme(String id, String name, int tint, int accent, int density, int blur, int refraction,
               int roundness, int attraction, Integer backgroundOpacity, Boolean loadingIndicator,
               boolean motion, Style style) {
    enum Style { GLASS, MATERIAL, CLASSIC, DUNGEONS }
    static final UiTheme GLASS = new UiTheme("glass", "Жидкое стекло", 0x000000, 0xF1FFFF, 54, 0, 100, 100, 80, 100, true, true, Style.GLASS);
    static final UiTheme MATERIAL = new UiTheme("material", "Material 3 Expressive", 0x211D2B, 0xD1BCFF, 58, 0, 0, 100, 0, 100, true, true, Style.MATERIAL);
    static final UiTheme CLASSIC = new UiTheme("classic", "Классическая", 0, 0x75D9FF, 0, 0, 0, 0, 0, 100, true, false, Style.CLASSIC);
    static final UiTheme DUNGEONS = new UiTheme("dungeons", "Minecraft Dungeons 2", 0x1B1F26, 0xF3BA60, 50, 0, 0, 0, 0, 60, true, true, Style.DUNGEONS);
    static final List<UiTheme> PRESETS = List.of(GLASS, MATERIAL, CLASSIC, DUNGEONS);

    UiTheme {
        // All saved user themes before 0.3.20 were glass.
        if (style == null) style = Style.GLASS;
        name = name == null ? "" : name.strip().replaceAll("[\\p{Cntrl}§]", "");
        name = name.substring(0, name.offsetByCodePoints(0, Math.min(24, name.codePointCount(0, name.length()))));
        tint &= 0xFFFFFF;
        accent &= 0xFFFFFF;
        density = percent(density);
        blur = percent(blur);
        refraction = percent(refraction);
        roundness = percent(roundness);
        attraction = percent(attraction);
        if (backgroundOpacity == null) backgroundOpacity = style == Style.DUNGEONS ? DUNGEONS.backgroundOpacity : 100;
        backgroundOpacity = percent(backgroundOpacity);
        if (loadingIndicator == null) loadingIndicator = true;
    }

    private static int percent(int value) { return Math.clamp(value, 0, 100); }

    boolean material() { return style == Style.MATERIAL; }
    boolean dungeons() { return style == Style.DUNGEONS; }
    boolean classic() { return style == Style.CLASSIC; }
    boolean glass() { return style == Style.GLASS; }
    boolean styledControls() { return dungeons() || (material() ? MaterialSurface.available() : !classic() && GlassSurface.available()); }
    boolean custom() { return id != null && id.startsWith("user-"); }

    UiTheme duplicate(String label) {
        return new UiTheme("user-" + UUID.randomUUID(), label, tint, accent, density, blur, refraction, roundness,
                attraction, backgroundOpacity, loadingIndicator, motion, style);
    }

    UiTheme withColor(boolean changeAccent, int rgb) {
        return new UiTheme(id, name, changeAccent ? tint : rgb, changeAccent ? rgb : accent,
                density, blur, refraction, roundness, attraction, backgroundOpacity, loadingIndicator, motion, style);
    }

    int backgroundOpacityPercent() { return backgroundOpacity; }
    boolean loadingIndicatorEnabled() { return loadingIndicator; }

    static String hex(int rgb) { return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF); }

    static final class Library {
        private String selected = GLASS.id;
        private List<UiTheme> saved = List.of();
        private transient UiTheme active;

        Library copy() {
            var result = new Library();
            result.selected = selected;
            result.saved = saved;
            return result;
        }

        void validate() {
            var clean = new ArrayList<UiTheme>();
            if (saved != null) for (var item : saved) {
                if (item != null && item.custom() && !item.name.isBlank() && clean.stream().noneMatch(t -> t.id.equals(item.id))) clean.add(item);
            }
            saved = List.copyOf(clean);
            select(current());
        }

        List<UiTheme> all() {
            var list = new ArrayList<>(PRESETS);
            list.addAll(saved);
            return list;
        }

        UiTheme current() {
            if (active == null) active = all().stream().filter(t -> t.id.equals(selected)).findFirst().orElse(GLASS);
            return active;
        }

        void select(UiTheme theme) {
            selected = theme.id;
            active = theme;
        }

        void save(UiTheme theme) {
            if (!theme.custom() || theme.name.isBlank()) return;
            var list = new ArrayList<>(saved);
            int index = list.indexOf(current());
            if (index >= 0 && current().id.equals(theme.id)) list.set(index, theme);
            else list.add(theme);
            saved = List.copyOf(list);
            select(theme);
        }

        void delete() {
            if (!current().custom()) return;
            saved = saved.stream().filter(t -> !t.id.equals(selected)).toList();
            select(GLASS);
        }
    }
}
