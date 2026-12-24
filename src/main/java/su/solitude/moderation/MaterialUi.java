package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

import static su.solitude.moderation.MaterialSurface.box;

/** Dark Material 3 palette. Surfaces are tonal; only the scrim and HUD let the world show through. */
final class MaterialUi implements LoadingIndicator {
    private static final Identifier ICONS = Identifier.fromNamespaceAndPath("solitude_moderation", "textures/gui/material-icons.png");
    private static final int[] BADGES = {0x98E6CE,0xCCBCFF,0xF9B8D7,0xFFD59B,0xFFB4AB,0xA8DCFF,
            0xC6C4FF,0xA3E6CA,0xFFBED3,0xB6D7FF,0xE2C2FF};
    private final UiTheme theme;
    final int surface, primary, tonal, onPrimary;

    MaterialUi(UiTheme theme) {
        this.theme = theme;
        int accent = theme.accent() | 0xFF000000;
        primary = brightness(accent) < 155 ? ARGB.srgbLerp(.58f,accent,0xFFFFFFFF) : accent;
        onPrimary = ARGB.srgbLerp(.19f,0xFF000000,primary);
        surface = ARGB.srgbLerp(.06f + .00175f*theme.density(),background(theme),primary);
        tonal = ARGB.srgbLerp(.17f,surface,primary);
    }

    private static float brightness(int rgb) { return .213f*ARGB.red(rgb)+.715f*ARGB.green(rgb)+.072f*ARGB.blue(rgb); }
    static int background(UiTheme t) {
        int tint = t.tint() | 0xFF000000;
        return ARGB.srgbLerp(Math.min(.67f, 35 / Math.max(1,brightness(tint))),0xFF000000,tint);
    }
    private static int fade(int rgb, float alpha) { return ARGB.color(Math.round(255*alpha),rgb & 0xFFFFFF); }
    private float radius(float max) { return theme.roundness() * max / 100f; }

    int button(GuiGraphicsExtractor g, AbstractWidget widget, int section, boolean mainToggle,
               boolean action, boolean destructive, float hover, float press, float a) {
        int x=widget.getX(), y=widget.getY(), w=widget.getWidth(), h=widget.getHeight();
        boolean grouped = section >= 0 && section < 10;
        boolean selected = widget instanceof ThemeSwitch choice && choice.selected;
        int color = action ? primary : destructive ? 0xFF702F38 : mainToggle || section==10 || selected ? tonal : surface;
        color = ARGB.srgbLerp(.10f*hover + .09f*press,color,action ? onPrimary : primary);
        float amount = theme.motion() ? press : 0;
        float outer = radius((widget instanceof AbstractSliderButton || widget instanceof CycleButton<?> ? 7 : h*.5f)*(1-.55f*amount));
        float inner = radius(2 + 3*amount);
        float top = grouped && section >= 2 ? inner : outer;
        float bottom = grouped && section < 8 ? inner : outer;
        float pad = grouped ? 1 : 0;
        if (grouped || mainToggle) {
            float rounded = radius((h*.5f + pad) * (1-.55f*amount));
            top += (rounded-top)*hover;
            bottom += (rounded-bottom)*hover;
        }
        box(g,x+amount,y-pad+amount,w-2*amount,h+2*pad-2*amount,top,bottom,fade(color,a));
        return fade(action ? onPrimary : destructive ? 0xFFFFDAD6 : 0xFFF4EFFB,a);
    }

    void icon(GuiGraphicsExtractor g, int index, int x, int centerY, int size, float hover, float a) {
        float cx = x+size*.5f;
        float turn = theme.motion() ? hover*.35f : 0;
        int tint = fade(index == 10 ? primary : BADGES[index],a);
        if (index % 3 == 0) box(g,x,centerY-size*.5f,size,size,size*.5f,tint);
        else MaterialSurface.shape(g,cx,centerY,size+1,index%3 == 1 ? 1 : 5,turn,tint);
        g.blit(RenderPipelines.GUI_TEXTURED,ICONS,x+1,centerY-size/2+1,64*index,0,size-2,size-2,64,64,768,64,fade(0x231C33,a));
    }

    void toggle(GuiGraphicsExtractor g, float x, float y, float position, float scale, float interaction, float alpha) {
        int track = ARGB.srgbLerp(position,0xFF968FA1,primary);
        box(g,x,y-7*scale,25*scale,14*scale,7*scale,fade(track,alpha));
        if (position < 1) box(g,x+scale,y-6*scale,23*scale,12*scale,6*scale,fade(surface,alpha*(1-position)));
        float r = (3.5f + 1.65f*position + (theme.motion() ? .85f*interaction : 0))*scale;
        int thumb = ARGB.srgbLerp(position,0xFFC9C2D3,onPrimary);
        box(g,x+(7+11*position)*scale-r,y-r,2*r,2*r,r,fade(thumb,alpha));
    }

    void slider(GuiGraphicsExtractor g, AbstractWidget widget, float value, float press, float alpha) {
        float left=widget.getX()+6, right=widget.getRight()-6, y=widget.getBottom()-5;
        float pos = left+(right-left)*value;
        box(g,left,y-1.6f,pos-left-2,3.2f,1.6f,fade(primary,alpha));
        box(g,pos+2,y-1.6f,right-pos-2,3.2f,1.6f,fade(tonal,alpha));
        if (right-pos > 5) box(g,right-2,y-.7f,1.4f,1.4f,1,fade(primary,alpha));
        float r = theme.motion() ? 1.1f-.4f*press : 1;
        box(g,pos-r,y-3.7f,2*r,7.4f,r,fade(primary,alpha));
    }

    void field(GuiGraphicsExtractor g, int x,int y,int w,int h,boolean focused,float alpha) {
        box(g,x,y,w,h,radius(4),0,fade(surface,alpha));
        float line = focused ? 1.5f : .65f;
        box(g,x,y+h-line,w,line,0,fade(focused ? primary : 0xBEB6CB,alpha));
    }

    void card(GuiGraphicsExtractor g, AbstractWidget widget, boolean warning, float hover) {
        int color = ARGB.srgbLerp(.1f*hover,warning ? 0xFF652D39 : surface,primary);
        box(g,widget.getX(),widget.getY(),widget.getWidth(),widget.getHeight(),radius(9),fade(color,widget.getAlpha()));
    }

    void hud(GuiGraphicsExtractor g, HudPanel.Bounds b, float alpha, boolean edit) {
        box(g,b.left(),b.top(),b.width(),b.height(),radius(6),fade(surface,edit ? Math.max(.18f,alpha) : alpha));
        if (edit) box(g,b.left()+b.width()*.5f-7,b.bottom()-2,14,1,1,fade(primary,.85f));
    }

    @Override public void badge(GuiGraphicsExtractor g, int cx, int cy) { box(g,cx-9,cy-9,18,18,9,surface); }

    // Seven shapes, quarter-turn per swap. After 28 swaps both cycles line up.
    private static float step(long time) { return Math.floorMod(time,18_200_000_000L)/650_000_000f; }

    void preview(GuiGraphicsExtractor g, int x, int y, int center, int rowY, float alpha) {
        long time = theme.motion() ? System.nanoTime() : 0;
        indicator(g,x,y,18,alpha,time);
        float current = step(time) % 7;
        for (int i=0; i<7; i++) {
            float delta = Math.abs(i-current);
            float weight = Math.max(0,1-Math.min(delta,7-delta));
            int tint = ARGB.srgbLerp(.28f+.72f*weight,tonal,primary);
            MaterialSurface.shape(g,center+22*(i-3),rowY,11+5*weight,i,0,fade(tint,alpha));
        }
    }

    @Override public void indicator(GuiGraphicsExtractor g, float cx, float cy, float size, float alpha) {
        indicator(g,cx,cy,size,alpha,theme.motion() ? System.nanoTime() : 0);
    }

    private void indicator(GuiGraphicsExtractor g, float cx, float cy, float size, float alpha, long time) {
        float rotation = Math.floorMod(time,4_666_000_000L)/4_666_000_000f;
        morph(g,cx,cy,size,step(time),rotation,alpha);
    }

    void morph(GuiGraphicsExtractor g, float cx, float cy, float size, float step, float rotation, float alpha) {
        int index = (int)step;
        float t = Math.min(1,(step-index)*1.6f);
        float progress = t*t*(3-2*t);
        float bounce = (float)Math.sin(t*Math.PI)*.085f;
        float angle = (float)(Math.PI*.5*(index+progress+4*rotation));
        MaterialSurface.shape(g,cx,cy,size*(1-bounce),index%7+progress,angle,fade(primary,alpha));
    }
}
