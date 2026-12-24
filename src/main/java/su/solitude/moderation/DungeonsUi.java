package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/** The square frames, type and winter scene shared by the Solitude sites. */
final class DungeonsUi implements LoadingIndicator {
    static final FontDescription BODY = font("dungeons_body"), LABEL = font("dungeons_label");
    private static final FontDescription TITLE = font("dungeons_title");
    private static final Identifier WALL = image("wall"), BRAND = image("solitude"), BANNER = image("winter"),
            ICONS = image("icons"), STAGE = image("stage");
    private static final int RIM = 0xFF0B0D12, BORDER = 0xFF4D535F, WARM = 0xFFFFF7E6,
            TEXT = 0xFFEEEDF0, MUTED = 0xFFB7BAC2, BLUE = 0xFFBBD1E5;
    private final boolean motion;
    private final int panel, raised, deep, accent, ink, hoverGold, goldEdge;

    DungeonsUi(UiTheme theme) {
        motion = theme.motion();
        int tint = 0xFF000000 | theme.tint();
        float tone = (theme.density() - 50) / 100f;
        int base = ARGB.srgbLerp(Math.min(1, 66 / Math.max(1, brightness(tint))), 0xFF000000, tint);
        panel = tone < 0 ? ARGB.srgbLerp(-tone,base,0xFF000000) : ARGB.srgbLerp(tone*.3f,base,0xFFFFFFFF);
        raised = ARGB.color(255,Math.min(255,ARGB.red(panel)+13),Math.min(255,ARGB.green(panel)+14),Math.min(255,ARGB.blue(panel)+16));
        deep = panel == 0xFF1B1F26 ? 0xFF14171C : ARGB.srgbLerp(.26f,panel,0xFF000000);
        accent = 0xFF000000 | theme.accent();
        ink = brightness(accent) < 144 ? WARM : 0xFF251908;
        hoverGold = theme.accent() == UiTheme.DUNGEONS.accent() ? 0xFFFFCB76 : ARGB.srgbLerp(.14f,accent,0xFFFFFFFF);
        goldEdge = theme.accent() == UiTheme.DUNGEONS.accent() ? 0xFFFFC978 : ARGB.srgbLerp(.22f,accent,0xFFFFFFFF);
    }

    private static float brightness(int rgb) { return .213f*ARGB.red(rgb)+.715f*ARGB.green(rgb)+.072f*ARGB.blue(rgb); }
    int highlight() { return brightness(accent) < 125 ? ARGB.srgbLerp(.52f,accent,0xFFFFFFFF) : accent; }
    private static FontDescription font(String name) {
        return new FontDescription.Resource(Identifier.fromNamespaceAndPath("solitude_moderation",name));
    }
    private static Identifier image(String name) {
        return Identifier.fromNamespaceAndPath("solitude_moderation","textures/gui/dungeons/" + name + ".png");
    }

    private static void icon(GuiGraphicsExtractor g, int index, int x, int y, int size, int tint) {
        g.blit(RenderPipelines.GUI_TEXTURED,ICONS,x,y,12*index,0,size,size,12,12,180,12,tint);
    }

    static void background(GuiGraphicsExtractor g, UiTheme theme, float alpha) {
        int w = g.guiWidth(), h = Math.round(w * 960f / 1680);
        float opacity = theme.backgroundOpacityPercent() / 100f;
        float wallAlpha = alpha * opacity;
        g.blit(RenderPipelines.GUI_TEXTURED,WALL,0,0,0,0,w,h,1680,960,1680,960,ARGB.white(wallAlpha));
        if (h < g.guiHeight()) g.fill(0,h,w,g.guiHeight(),ARGB.multiplyAlpha(0xFF0F1115,alpha * Math.min(1, opacity + .08f)));
    }

    static void masthead(GuiGraphicsExtractor g, int height, boolean brand, float alpha) {
        g.fill(0,0,g.guiWidth(),height-1,ARGB.multiplyAlpha(0xFF15181E,alpha));
        g.fill(0,height-1,g.guiWidth(),height,ARGB.multiplyAlpha(BORDER,alpha));
        if (brand) {
            int h = Math.min(24,height-10), w = Math.round(h*386f/96);
            g.blit(RenderPipelines.GUI_TEXTURED,BRAND,(g.guiWidth()-w)/2,(height-h)/2,0,0,w,h,386,96,386,96,ARGB.white(alpha));
        }
    }

    static void banner(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
        g.fill(x-1,y-1,x+w+1,y+h+2,ARGB.multiplyAlpha(RIM,alpha));
        g.outline(x,y,w,h,ARGB.multiplyAlpha(0xFF525866,alpha));
        // background-position: right center; background-size: cover
        int sw = Math.min(1672,Math.round((w-2)*570f/(h-2)));
        int sh = Math.min(570,Math.round((h-2)*1672f/(w-2)));
        g.blit(RenderPipelines.GUI_TEXTURED,BANNER,x+1,y+1,1672-sw,(570-sh)/2f,w-2,h-2,sw,sh,1672,570,ARGB.white(alpha));
    }

    static void heading(GuiGraphicsExtractor g, String title, int x, int y, int room, float size, boolean center, float alpha) {
        var font = Minecraft.getInstance().font;
        var line = GlassUi.styled(title,TITLE);
        int width = font.width(line);
        float scale = Math.min(size/10f, room/(float)Math.max(1,width));
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(center ? Math.round(x-width*scale/2) : x, y + Math.round((size-10*scale)/2)).scale(scale);
        g.text(font,line,1,1,ARGB.multiplyAlpha(0xFF07080C,alpha),false);
        g.text(font,line,0,0,ARGB.multiplyAlpha(WARM,alpha),false);
        pose.popMatrix();
    }

    // Two pixel snowflake silhouettes with independent fall times and gentle drift.
    void snow(GuiGraphicsExtractor g, float alpha) {
        if (!motion) return;
        double now = System.nanoTime()/1e9;
        int count = Math.clamp(g.guiWidth()/23,12,36);
        for (int i=0;i<count;i++) {
            double phase = now/(34+i*7%19) + i*.618;
            float x = (float)((i+.5)*g.guiWidth()/count + 7*Math.sin(phase*13+i));
            float y = (float)((phase-Math.floor(phase))*(g.guiHeight()+12)-6);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(x,y).rotate((i*17%49-24)*.01745f).scale(.45f+.09f*(i%4));
            icon(g,13+i%2,-3,-3,6,ARGB.white(alpha*(i%3==0 ? .22f : i%4==0 ? .5f : .37f)));
            pose.popMatrix();
        }
    }

    private static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int edge, float a) {
        g.fill(x+1,y+1,x+w-1,y+h-1,ARGB.multiplyAlpha(fill,a));
        g.outline(x,y,w,h,ARGB.multiplyAlpha(edge,a));
    }

    void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
        g.fill(x,y+h,x+w,y+h+1,ARGB.multiplyAlpha(RIM,alpha));
        frame(g,x,y,w,h,panel,BORDER,alpha);
        g.outline(x+1,y+1,w-2,h-2,ARGB.white(.075f*alpha));
    }

    void tooltip(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        panel(g,x-6,y-5,w+12,h+10,1);
        g.fill(x-6,y-5,x-4,y+h+5,highlight());
    }

    int tab(GuiGraphicsExtractor g, ThemeSwitch widget, float position, float hover, float a) {
        int x=widget.getX(), y=widget.getY(), w=widget.getWidth(), h=widget.getHeight();
        frame(g,x,y,w,h,ARGB.srgbLerp(Math.max(hover,position),panel,raised),BORDER,a);
        if (position>0) g.fill(x+1,y+h-3,x+w-1,y+h-1,ARGB.multiplyAlpha(accent,a*position));
        return ARGB.multiplyAlpha(ARGB.srgbLerp(Math.max(hover,position),MUTED,TEXT),a);
    }

    int button(GuiGraphicsExtractor g, AbstractWidget widget, String title, boolean action, boolean destructive,
               float hover, float press, float a) {
        int x=widget.getX(), y=widget.getY(), w=widget.getWidth(), h=widget.getHeight();
        int fill, edge, text;
        if (action) {
            fill = ARGB.srgbLerp(hover,accent,hoverGold);
            edge = ARGB.srgbLerp(hover,goldEdge,ARGB.srgbLerp(.33f,goldEdge,0xFFFFFFFF));
            text = ink;
        } else if (title.equals("В белый список") || title.equals("В белый")) {
            fill = ARGB.srgbLerp(hover,0xFF8BD5B9,0xFFA9E3CC);
            edge = 0xFFA4E7CD;
            text = 0xFF142D25;
        } else if (destructive || title.equals("В чёрный список") || title.equals("В чёрный")) {
            fill = ARGB.srgbLerp(hover,0xFF743E38,0xFF8D4941);
            edge = 0xFFA9675B;
            text = 0xFFFFF0EB;
        } else {
            fill = ARGB.srgbLerp(hover,widget instanceof ModerationScreen.Section ? panel : raised,deep);
            edge = ARGB.srgbLerp(hover,BORDER,highlight());
            text = TEXT;
        }
        frame(g,x,y,w,h,fill,edge,a);
        g.outline(x+1,y+1,w-2,h-2,ARGB.white(.075f*a*(1-press)));
        g.fill(x+1,y+h-2,x+w-1,y+h-1,ARGB.multiplyAlpha(0xFF000000,.2f*a*(1-press)));
        g.fill(x,y+h,x+w,y+h+1,ARGB.multiplyAlpha(RIM,a*(1-press)));
        if (press>0) g.fill(x+1,y+1,x+w-1,y+3,ARGB.multiplyAlpha(0xFF000000,.26f*a*press));
        return ARGB.multiplyAlpha(text,a);
    }

    void section(GuiGraphicsExtractor g, ModerationScreen.Section section, float hover, float alpha) {
        int cy = section.getY()+section.getHeight()/2;
        int size = Math.min(12,section.getHeight()-7);
        icon(g,section.index,section.getX()+7,cy-size/2,size,ARGB.multiplyAlpha(ARGB.srgbLerp(hover,BLUE,highlight()),alpha));
        icon(g,11,section.getRight()-14,cy-4,8,ARGB.multiplyAlpha(WARM,alpha*.8f));
    }

    void check(GuiGraphicsExtractor g, int x, int cy, float position, boolean gold, float a) {
        int fill = ARGB.srgbLerp(position,deep,gold ? ink : accent);
        int edge = ARGB.srgbLerp(position,gold ? ink : BORDER,gold ? ink : ARGB.srgbLerp(.26f,accent,0xFF000000));
        frame(g,x,cy-5,10,10,fill,edge,a);
        if (position>0) icon(g,12,x+1,cy-4,8,ARGB.multiplyAlpha(gold ? accent : ink,a*position));
    }

    void slider(GuiGraphicsExtractor g, AbstractWidget widget, float value, float alpha) {
        int from=widget.getX()+5, to=widget.getRight()-5, y=widget.getBottom()-5;
        int pos = from+Math.round((to-from)*value);
        g.fill(from,y-1,to,y+1,ARGB.multiplyAlpha(RIM,alpha));
        if (pos>from) g.fill(from,y-1,pos,y+1,ARGB.multiplyAlpha(accent,alpha));
        frame(g,pos-2,y-3,5,6,WARM,goldEdge,alpha);
    }

    void field(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean focus) {
        frame(g,x,y,w,h,deep,focus ? highlight() : BORDER,1);
        if (focus) g.fill(x+1,y+h-2,x+w-1,y+h-1,highlight());
    }

    void swatch(GuiGraphicsExtractor g, AbstractWidget widget, int color, boolean selected, float hover) {
        int x=widget.getX(), y=widget.getY(), size=widget.getWidth();
        frame(g,x,y,size,size,0xFF000000|color,selected ? WARM : ARGB.srgbLerp(hover,BORDER,highlight()),widget.getAlpha());
        if (selected) g.outline(x+1,y+1,size-2,size-2,ARGB.multiplyAlpha(RIM,widget.getAlpha()));
    }

    void card(GuiGraphicsExtractor g, AbstractWidget widget, boolean warning, float hover) {
        int x=widget.getX(), y=widget.getY(), w=widget.getWidth(), h=widget.getHeight();
        float a=widget.getAlpha();
        frame(g,x,y,w,h,warning ? 0xFF743E38 : panel,ARGB.srgbLerp(hover,warning ? 0xFFA9675B : BORDER,highlight()),a);
        int top=y+(widget instanceof PlayerSkinWidget ? 2 : 14), bottom=y+h-2;
        if (bottom<=top) return;
        g.blit(RenderPipelines.GUI_TEXTURED,STAGE,x+2,top,0,0,w-4,bottom-top,256,256,256,256,ARGB.white(a));
        int grid = ARGB.multiplyAlpha(0x10ADBACA,a);
        for (int i=x+14;i<x+w-2;i+=12) g.fill(i,top,i+1,bottom,grid);
        for (int j=top+12;j<bottom;j+=12) g.fill(x+2,j,x+w-2,j+1,grid);
    }

    void hud(GuiGraphicsExtractor g, HudPanel.Bounds b, float alpha, boolean edit) {
        panel(g,b.left(),b.top(),b.width(),b.height(),edit ? Math.max(.18f,alpha) : alpha);
        if (edit) g.fill(b.left()+b.width()/2-7,b.bottom()-2,b.left()+b.width()/2+7,b.bottom()-1,highlight());
    }

    @Override public void badge(GuiGraphicsExtractor g, int cx, int cy) { panel(g,cx-9,cy-9,18,18,1); }

    @Override public void indicator(GuiGraphicsExtractor g, float cx, float cy, float size, float alpha) {
        int current = motion ? (int)Math.floorMod(System.nanoTime()/240_000_000L,3) : 1;
        int s = Math.max(2,Math.round(size/4));
        for (int i=0;i<3;i++) {
            int x = Math.round(cx + (i-1)*1.5f*s-s*.5f), y = Math.round(cy-s*.5f);
            g.fill(x,y,x+s,y+s,ARGB.multiplyAlpha(i==current ? highlight() : MUTED,alpha));
        }
    }
}
