package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;

interface LoadingIndicator {
    void indicator(GuiGraphicsExtractor g, float cx, float cy, float size, float alpha);
    void badge(GuiGraphicsExtractor g, int cx, int cy);

    default void loadingHud(GuiGraphicsExtractor g, HudPanel.Bounds afk, HudPanel.Bounds voice, HudPanel.Bounds vanish) {
        int cx = g.guiWidth()/2;
        int cy = 15;
        while (cy < g.guiHeight()/2-15) {
            if (overlaps(afk,cx,cy)) cy = afk.bottom()+11;
            else if (overlaps(voice,cx,cy)) cy = voice.bottom()+11;
            else if (overlaps(vanish,cx,cy)) cy = vanish.bottom()+11;
            else {
                badge(g,cx,cy);
                indicator(g,cx,cy,13,1);
                if (VoiceModels.downloading()) {
                    var font = net.minecraft.client.Minecraft.getInstance().font;
                    g.centeredText(font, VoiceModels.progress() + "%", cx, cy + 11, 0xFFFFFFFF);
                }
                return;
            }
        }
    }

    private static boolean overlaps(HudPanel.Bounds b,int x,int y) {
        return b != null && b.left()<x+10 && b.right()>x-10 && b.top()<y+10 && b.bottom()>y-10;
    }
}
