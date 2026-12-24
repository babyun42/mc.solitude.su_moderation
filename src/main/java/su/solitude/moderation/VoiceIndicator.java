package su.solitude.moderation;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import su.solitude.moderation.ModerationConfig.VolumeMode;

record VoiceIndicator(int level, boolean relatives, boolean mention, boolean music, int volumePercent, int minimum,
                      VolumeMode mode, Wave wave) {
    static final int MUSIC_COLOR = 0x62EDB7;
    private static final String MUSIC_LABEL = "Музыка?";

    // One immutable snapshot per player, shared by the audio and rendering threads.
    record Wave(int first, int second, int third, int latest, long elapsed) {
        static final Wave EMPTY = new Wave(0, 0, 0, 0, 0);
        private static final long COLUMN_NANOS = 60_000_000L;

        Wave append(int percent, long nanos) {
            if (elapsed >= COLUMN_NANOS) {
                return new Wave(second, third, latest, percent, elapsed - COLUMN_NANOS + nanos);
            }
            return new Wave(first, second, third, Math.max(latest, percent), elapsed + nanos);
        }
    }

    static int threshold(int minimum, int level) {
        return minimum + Math.ceilDiv((100 - minimum) * (level - 1), 3);
    }

    static int classify(int minimum, double power) {
        return barCount(minimum, percent(power));
    }

    private static int barCount(int minimum, int percent) {
        if (percent >= threshold(minimum, 3)) return 3;
        return percent >= threshold(minimum, 2) ? 2 : 1;
    }

    static int percent(double power) {
        return Math.clamp((int) Math.round(Math.sqrt(Math.max(0, power)) * 100 / 32768), 0, 100);
    }

    private void drawVolume(GuiGraphicsExtractor graphics, Font font, int x, int y, float alpha) {
        if (mode == VolumeMode.WAVE) {
            drawColumn(graphics, x, y, wave.first, alpha);
            drawColumn(graphics, x + 2, y, wave.second, alpha);
            drawColumn(graphics, x + 4, y, wave.third, alpha);
            drawColumn(graphics, x + 6, y, wave.latest, alpha);
            return;
        }
        int bars = barCount(minimum, volumePercent);
        int stage = volumePercent < minimum ? 0 : bars;
        float progress = progress(stage, volumePercent);
        int tint = ARGB.multiplyAlpha(volumeTint(stage, progress), alpha);
        if (mode == VolumeMode.PERCENT) {
            HudPanel.text(graphics, font, volumePercent + "%", x, y, tint);
            return;
        }
        // Quiet speech still has a visible meter below the first alert threshold.
        int height = stage == 0 ? 1 + Math.round(3 * progress)
                : 2 + 2 * bars + Math.round((stage == 3 ? 1 : 2) * progress);
        drawBars(graphics, x, y, bars, height, tint);
    }

    private void drawColumn(GuiGraphicsExtractor graphics, int x, int y, int percent, float alpha) {
        int stage = percent < minimum ? 0 : barCount(minimum, percent);
        int height = 2 + Math.round(6 * percent / 100f);
        mark(graphics, x, y + 8 - height, x + 1, y + 8, ARGB.multiplyAlpha(volumeTint(stage, progress(stage, percent)), alpha));
    }

    private float progress(int stage, int percent) {
        int start = stage == 0 ? 0 : threshold(minimum, stage);
        int end = stage == 3 ? 100 : threshold(minimum, stage + 1);
        return (float) (percent - start) / Math.max(1, end - start);
    }

    private static int volumeTint(int stage, float progress) {
        int from = stage == 0 ? 0x55ED75 : color(stage);
        int to = stage == 3 ? 0xFF2525 : color(stage + 1);
        return 0xFF000000 | ARGB.srgbLerp(progress, from, to);
    }

    static int color(int level) {
        return switch (level) {
            case 3 -> 0xFF5454;
            case 2 -> 0xFF9933;
            default -> 0xFFDB59;
        };
    }

    private String label() {
        return switch (level) {
            case 3 -> "III · критично";
            case 2 -> "II · очень громко";
            case 1 -> "I · громко";
            default -> "";
        };
    }

    private int loudWidth(GuiGraphicsExtractor graphics, Font font, boolean icons) {
        if (level == 0) return 0;
        return 6 + (icons ? 8 : HudPanel.measure(graphics, font, label()));
    }

    private int volumeWidth(GuiGraphicsExtractor graphics, Font font) {
        // Keep the alert icons stationary as the number of digits changes.
        return volumePercent < 0 ? 0 : 6 + (mode == VolumeMode.PERCENT ? HudPanel.measure(graphics, font, "100%") : 8);
    }

    private int relativeWidth(GuiGraphicsExtractor graphics, Font font, boolean icons) {
        return relatives || mention ? 6 + (icons ? 10 : HudPanel.measure(graphics, font, relativeLabel())) : 0;
    }

    private String relativeLabel() {
        return relatives ? "оск. родных" : "родные";
    }

    int width(GuiGraphicsExtractor graphics, Font font, boolean icons) {
        return volumeWidth(graphics, font) + loudWidth(graphics, font, icons) + relativeWidth(graphics, font, icons)
                + (music ? 6 + (icons ? 9 : HudPanel.measure(graphics, font, MUSIC_LABEL)) : 0);
    }

    void draw(GuiGraphicsExtractor graphics, Font font, int x, int y, boolean icons, float alpha) {
        int next = x;
        if (volumePercent >= 0) {
            drawVolume(graphics, font, next + 6, y, alpha);
            next += volumeWidth(graphics, font);
        }
        if (level > 0) {
            int tint = ARGB.multiplyAlpha(0xFF000000 | color(level), alpha);
            if (!icons) HudPanel.text(graphics, font, label(), next + 6, y, tint);
            else if (volumePercent < 0) drawBars(graphics, next + 6, y, level, tint);
            else {
                // Distinguish the saved loudness alert from the live meter.
                mark(graphics, next + 6, y, next + 8, y + 5, tint);
                mark(graphics, next + 6, y + 6, next + 8, y + 8, tint);
            }
            next += loudWidth(graphics, font, icons);
        }
        if (relatives || mention) {
            int tint = ARGB.multiplyAlpha(relatives ? 0xFFFF85BC : 0xFF75D9FF, alpha);
            if (icons) drawSpeech(graphics, next + 6, y, tint);
            else HudPanel.text(graphics, font, relativeLabel(), next + 6, y, tint);
            next += relativeWidth(graphics, font, icons);
        }
        if (music) {
            int tint = ARGB.multiplyAlpha(0xFF000000 | MUSIC_COLOR, alpha);
            if (icons) drawNote(graphics, next + 6, y, tint);
            else HudPanel.text(graphics, font, MUSIC_LABEL, next + 6, y, tint);
        }
    }

    static void drawNote(GuiGraphicsExtractor graphics, int x, int y, int tint) {
        if (GlassUi.get(graphics) != null) {
            GlassUi.text(graphics,net.minecraft.client.Minecraft.getInstance().font,"♫",x+5,y,tint,true);
            return;
        }
        graphics.fill(x + 2, y, x + 9, y + 2, tint);
        graphics.fill(x + 2, y + 2, x + 4, y + 7, tint);
        graphics.fill(x + 7, y + 2, x + 9, y + 6, tint);
        graphics.fill(x, y + 6, x + 4, y + 9, tint);
        graphics.fill(x + 5, y + 5, x + 9, y + 8, tint);
    }

    static void drawBars(GuiGraphicsExtractor graphics, int x, int y, int level, int tint) {
        drawBars(graphics, x, y, level, 2 + 2 * level, tint);
    }

    private static void drawBars(GuiGraphicsExtractor graphics, int x, int y, int level, int height, int tint) {
        for (int i = 0; i < level; i++) {
            int barHeight = height - 2 * (level - 1 - i);
            mark(graphics, x + 3 * i, y + 8 - barHeight, x + 3 * i + 2, y + 8, tint);
        }
    }

    static void drawSpeech(GuiGraphicsExtractor graphics, int x, int y, int tint) {
        mark(graphics, x, y, x + 10, y + 7, tint);
        graphics.fill(x + 2, y + 7, x + 4, y + 9, tint);
        int ink = (tint & 0xFF000000) | 0x321427;
        mark(graphics, x + 4, y + 1, x + 6, y + 4, ink);
        mark(graphics, x + 4, y + 5, x + 6, y + 6, ink);
    }

    private static void mark(GuiGraphicsExtractor g, int x, int y, int right, int bottom, int color) {
        var ui = GlassUi.get(g);
        if (ui == null) g.fill(x,y,right,bottom,color);
        else ui.ink(g,x,y,right-x,bottom-y,color);
    }
}
