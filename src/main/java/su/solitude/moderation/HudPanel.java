package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ARGB;

import java.util.UUID;

final class HudPanel {
    static final int ROW_HEIGHT = 12;
    static final int FACE_SPACE = 11;
    private static final int MARGIN = 6;
    private static final int OUTLINE_DARK = 0xFF171717;
    private static final int[] LEGACY_OPACITIES = {0, 80, 160, 220};
    static final Placement AFK_DEFAULT = new Placement(0, -1, 160);
    static final Placement VOICE_DEFAULT = new Placement(1, -1, 160);
    static final Placement VANISH_DEFAULT = new Placement(.5, -1, 210);

    static UiTheme classicTheme() {
        var current = Minecraft.getInstance().gui.screen() instanceof ModerationSettingsScreen screen
                ? screen.theme() : SolitudeModeration.settings().themes.current();
        return current.classic() ? current : UiTheme.CLASSIC;
    }

    static int measure(GuiGraphicsExtractor graphics, Font font, String text) {
        var ui = GlassUi.get(graphics);
        return ui == null ? font.width(text) : font.width(ui.body(text));
    }

    static void text(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color) {
        var ui = GlassUi.get(g);
        if (ui == null) {
            if ((color & 0xFFFFFF) == 0x75D9FF) color = (color & 0xFF000000) | classicTheme().accent();
            g.text(font,text,x,y,color);
        }
        else {
            float alpha = (color >>> 24) / 255f;
            if ((color & 0xFFFFFF) == 0x75D9FF || ui.dungeons() != null && (color & 0xFFFFFF) == 0xFFB84D)
                color = ARGB.multiplyAlpha(ui.highlight(), alpha);
            var line = ui.body(text);
            g.text(font,line,x,y+1,ARGB.multiplyAlpha(0x88000918, alpha),false);
            g.text(font,line,x,y,color,false);
        }
    }

    static void drawFace(GuiGraphicsExtractor graphics, UUID id, int x, int y, float alpha) {
        var client = Minecraft.getInstance();
        var info = client.getConnection() == null ? null : client.getConnection().getPlayerInfo(id);
        var skin = info == null ? DefaultPlayerSkin.get(id) : SkinScreen.skinFor(client, info);
        PlayerFaceExtractor.extractRenderState(graphics, skin, x, y, 8, ARGB.white(alpha));
    }

    static Bounds drawBackground(GuiGraphicsExtractor graphics, int contentWidth, int contentHeight,
                                 Placement placement, int defaultTop, float alpha) {
        int width = Math.min(graphics.guiWidth() - 2 * MARGIN, contentWidth + 10);
        int height = 4 + contentHeight;
        int left = MARGIN + (int) Math.round(placement.x * travel(graphics.guiWidth(), width));
        int maxY = travel(graphics.guiHeight(), height);
        var ui = GlassUi.get(graphics);
        int top = placement.y < 0 ? Math.min(ui == null ? defaultTop : MARGIN, MARGIN + maxY) : MARGIN + (int) Math.round(placement.y * maxY);
        int opacity = Math.round(placement.opacity * alpha);
        Bounds box = new Bounds(left, top, width, height);
        if (ui != null) ui.hud(graphics,box,opacity);
        else if (opacity != 0) graphics.fill(left, top, left + width, top + height, opacity << 24 | classicTheme().tint());
        return box;
    }

    private static int travel(int screenSize, int panelSize) {
        return Math.max(0, screenSize - panelSize - 2 * MARGIN);
    }

    // Gson reads the old shade index; new settings only write the opacity.
    record Placement(double x, double y, Integer opacity, Integer shade) {
        Placement(double x, double y, int opacity) {
            this(x, y, opacity, null);
        }

        static Placement validated(Placement placement, Placement fallback) {
            if (placement == null || !Double.isFinite(placement.x) || !Double.isFinite(placement.y)) return fallback;
            int opacity = fallback.opacity;
            if (placement.opacity != null) opacity = Math.clamp(placement.opacity, 0, 255);
            else if (placement.shade != null) opacity = LEGACY_OPACITIES[Math.clamp(placement.shade, 0, LEGACY_OPACITIES.length - 1)];
            return new Placement(Math.clamp(placement.x, 0, 1), placement.y < 0 ? -1 : Math.clamp(placement.y, 0, 1), opacity);
        }

        Placement move(double left, double top, Bounds bounds, int screenWidth, int screenHeight) {
            int maxX = travel(screenWidth, bounds.width);
            int maxY = travel(screenHeight, bounds.height);
            double nextX = maxX == 0 ? x : Math.clamp((left - MARGIN) / maxX, 0, 1);
            double nextY = maxY == 0 ? y : Math.clamp((top - MARGIN) / maxY, 0, 1);
            return new Placement(nextX, nextY, opacity);
        }

        Placement withOpacity(int opacity) {
            return new Placement(x, y, opacity);
        }
    }

    record Bounds(int left, int top, int width, int height) {
        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }

        boolean contains(double x, double y) {
            return x >= left && x < right() && y >= top && y < bottom();
        }

        void drawOutline(GuiGraphicsExtractor graphics) {
            int horizontal = width + 1;
            int vertical = height + 1;
            int perimeter = 2 * (horizontal + vertical);
            double period = (double) perimeter / Math.max(1, Math.round(perimeter / 10.0F));
            double phase = period * ((System.nanoTime() % 450_000_000L) / 450_000_000.0);
            outlineEdge(graphics, left - 1, top - 1, 1, 0, horizontal, 0, phase, period);
            outlineEdge(graphics, right(), top - 1, 0, 1, vertical, horizontal, phase, period);
            outlineEdge(graphics, right(), bottom(), -1, 0, horizontal, horizontal + vertical, phase, period);
            outlineEdge(graphics, left - 1, bottom(), 0, -1, vertical, 2 * horizontal + vertical, phase, period);
        }
    }

    private static void outlineEdge(GuiGraphicsExtractor graphics, int x, int y, int dx, int dy, int length,
                                    int offset, double phase, double period) {
        double dash = phase - offset;
        dash += Math.floor(-dash / period) * period;
        for (; dash < length; dash += period) {
            int from = Math.max(0, (int) Math.round(dash));
            int to = Math.min(length, (int) Math.round(dash + period / 2));
            if (from < to) outlineSegment(graphics, x, y, dx, dy, from, to, OUTLINE_DARK);
        }
    }

    private static void outlineSegment(GuiGraphicsExtractor graphics, int x, int y, int dx, int dy,
                                       int from, int to, int color) {
        int x0 = x + from * dx;
        int y0 = y + from * dy;
        int x1 = x + (to - 1) * dx;
        int y1 = y + (to - 1) * dy;
        graphics.fill(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1) + 1, Math.max(y0, y1) + 1, color);
    }

    private HudPanel() {}
}
