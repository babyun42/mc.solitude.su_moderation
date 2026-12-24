package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import su.solitude.moderation.mixin.SliderAccessor;
import su.solitude.moderation.mixin.FontAccessor;

import java.util.ArrayList;
import java.util.WeakHashMap;

import static su.solitude.moderation.GlassSurface.Finish.*;

/** Installed on the extractor only for Solitude UI. Nothing here changes the input rectangles. */
public final class GlassUi {
    static final FontDescription FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("solitude_moderation", "ui"));
    private static final Identifier GLYPHS = Identifier.fromNamespaceAndPath("solitude_moderation", "textures/gui/sections.png");
    private static final class Motion {
        float hover, press, position = -1;
    }
    private final WeakHashMap<AbstractWidget, Motion> motions = new WeakHashMap<>();
    private final ArrayList<GlassSurface> controls = new ArrayList<>();
    private GlassSurface firstHud;
    private int hudMouseX, hudMouseY;
    private float ease;
    private UiTheme theme;
    private MaterialUi material;
    private DungeonsUi dungeons;
    private boolean home;
    private boolean editingHud;
    private boolean focusField;
    private float fieldHover;
    AbstractWidget pressed;

    // The editor must measure, wrap, select and draw the very same glyphs. The
    // provider delegates to Minecraft so texture reloads and fallback glyphs work.
    static final class ScreenFont implements Font.Provider {
        private final Font.Provider source = ((FontAccessor)Minecraft.getInstance().font).solitude$provider();
        FontDescription body = FontDescription.DEFAULT;

        @Override public GlyphSource glyphs(FontDescription desc) {
            return source.glyphs(FontDescription.DEFAULT.equals(desc) ? body : desc);
        }

        @Override public EffectGlyph effect() { return source.effect(); }
    }

    static GlassUi get(GuiGraphicsExtractor graphics) { return ((GuiOpacity) graphics).solitude$glass(); }
    static MaterialUi material(GuiGraphicsExtractor graphics) {
        var ui = get(graphics);
        return ui == null ? null : ui.material;
    }
    static LoadingIndicator loader(GuiGraphicsExtractor graphics) {
        var ui = get(graphics);
        return ui == null ? null : ui.dungeons != null ? ui.dungeons : ui.material;
    }
    DungeonsUi dungeons() { return dungeons; }
    boolean motion() { return theme.motion(); }
    static boolean compactPreview(GuiGraphicsExtractor graphics) {
        var ui = get(graphics);
        if (Minecraft.getInstance().gui.screen() instanceof ModFunctionsScreen) return true;
        if (ui == null) return graphics.guiWidth() < 392 && Minecraft.getInstance().gui.screen() instanceof ModerationScreen;
        return ui.editingHud && (ui.dungeons != null || graphics.guiWidth() < (ui.home ? 392 : 545));
    }
    int highlight() {
        if (dungeons != null) return dungeons.highlight();
        return material != null ? material.primary : ARGB.srgbLerp(.58f,0xFF000000 | theme.accent(),0xFFFFFFFF);
    }

    void begin(GuiGraphicsExtractor graphics, UiTheme theme, boolean home, boolean editingHud, float step) {
        if (this.theme != theme) {
            material = theme.material() ? new MaterialUi(theme) : null;
            dungeons = theme.dungeons() ? new DungeonsUi(theme) : null;
        }
        this.theme = theme;
        this.home = home;
        this.editingHud = editingHud;
        firstHud = null;
        hudMouseX = hudMouseY = -1;
        ease = !theme.motion() ? 1 : 1 - (float)Math.exp(-step * 2.85f);
        ((GuiOpacity) graphics).solitude$glass(this);
    }

    void end(GuiGraphicsExtractor graphics) {
        ((GuiOpacity) graphics).solitude$glass(null);
        controls.clear();
        firstHud = null;
    }

    static net.minecraft.network.chat.MutableComponent styled(String text, FontDescription face) {
        return Component.literal(text).withStyle(s -> s.withFont(face).withoutShadow());
    }

    Component body(String text) { return styled(text,dungeons != null ? DungeonsUi.BODY : FONT); }

    public static void text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color, boolean center) {
        var line = get(graphics).body(text);
        graphics.text(font, line, center ? x - font.width(line) / 2 : x, y, color, false);
    }

    private void label(GuiGraphicsExtractor g, String title, int left, int end, int y, int color, boolean center, boolean hover) {
        var font = Minecraft.getInstance().font;
        var face = dungeons != null ? DungeonsUi.LABEL : FONT;
        var line = styled(title,face);
        int width = font.width(line), room = Math.max(1, end - left);
        int x = left;
        if (width > room) {
            if (hover) {
                double phase = System.nanoTime() / 1e9 * 2 * Math.PI / Math.max(3, (width - room) / 14.0);
                x -= (int)Math.round((width - room) * (1 - Math.cos(phase)) * .5);
                g.enableScissor(left, y-2, end, y+12);
            } else {
                String head = font.getSplitter().plainHeadByWidth(title, Math.max(0,room-font.width(styled("…",face))),line.getStyle());
                line = styled(head + "…",face);
            }
        } else if (center) x += (room - width) / 2;
        g.text(font, line, x, y, color, false);
        if (hover && width > room) g.disableScissor();
    }

    void cardTitle(GuiGraphicsExtractor g, AbstractWidget card, int color) {
        label(g,card.getMessage().getString(),card.getX()+3,card.getRight()-3,card.getY()+4,color,true,highlighted(card));
    }

    public static boolean tooltip(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (!(Minecraft.getInstance().gui.screen() instanceof ModerationSettingsScreen screen) || !screen.styledControls()) return false;
        UiTheme t = screen.theme();
        if (t.dungeons()) new DungeonsUi(t).tooltip(g,x,y,w,h);
        else if (t.material()) MaterialSurface.box(g,x-6,y-5,w+12,h+10,6,new MaterialUi(t).surface);
        else new GlassSurface(g, t, x-6, y-5, w+12, h+10, 3 + t.roundness() * .05f, t.tint(), 1, TOOLTIP, 0);
        return true;
    }

    private float corner(float max) { return Math.min(max, 1.5f + max * theme.roundness() / 100f); }

    private GlassSurface surface(GuiGraphicsExtractor g, float x, float y, float w, float h, float r,
                                 int rgb, float alpha, GlassSurface.Finish finish, float touch) {
        return new GlassSurface(g, theme, x, y, w, h, r, rgb, alpha, finish, touch);
    }

    void ink(GuiGraphicsExtractor g, float x, float y, float w, float h, int color) {
        if (dungeons != null) g.fill(Math.round(x),Math.round(y),Math.round(x+w),Math.round(y+h),color);
        else if (material != null) MaterialSurface.box(g,x,y,w,h,Math.min(w,h)*.5f,color);
        else surface(g, x,y,w,h, Math.min(w,h)*.5f, color, (color >>> 24)/255f, INK, 0);
    }

    void swatch(GuiGraphicsExtractor g, AbstractWidget widget, int color, boolean selected) {
        Motion m = motion(widget);
        if (dungeons != null) {
            dungeons.swatch(g,widget,color,selected,m.hover);
            return;
        }
        float size = widget.getWidth(), x = widget.getX(), y = widget.getY(), alpha = widget.getAlpha();
        if (selected) ink(g,x-1,y-1,size+2,size+2,ARGB.white(alpha));
        float margin = selected ? 1.5f : 1 - (theme.motion() ? m.hover : 0);
        if (material != null) MaterialSurface.box(g,x+margin,y+margin,size-2*margin,size-2*margin,size/2,ARGB.color(Math.round(255*alpha),color));
        else controls.add(surface(g,x+margin,y+margin,size-2*margin,size-2*margin,size/2,color,alpha,TRACK,m.hover));
    }

    void hud(GuiGraphicsExtractor g, HudPanel.Bounds box, int opacity) {
        float a = opacity / 255f;
        if (a == 0 && !editingHud) return;
        if (dungeons != null) {
            dungeons.hud(g,box,a,editingHud);
            return;
        }
        if (material != null) {
            material.hud(g,box,a,editingHud);
            return;
        }
        var panel = surface(g, box.left(),box.top(),box.width(),box.height(),corner(9),theme.tint(),
                editingHud ? Math.max(.18f,a) : a, GLASS, editingHud ? .35f : 0);
        if (firstHud != null) firstHud.join(panel, 1.25f, hudMouseX, hudMouseY);
        else firstHud = panel;
        if (editingHud) ink(g, box.left() + box.width()*.5f-7,box.bottom()-2,14,1,0xA6FFFFFF);
    }

    void card(GuiGraphicsExtractor g, AbstractWidget widget, boolean warning) {
        float hover = motion(widget).hover;
        if (dungeons != null) {
            dungeons.card(g,widget,warning,hover);
            return;
        }
        if (material != null) {
            material.card(g,widget,warning,hover);
            return;
        }
        controls.add(surface(g, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight(), corner(10),
                warning ? 0x7F222E : theme.tint(), widget.getAlpha(), warning ? ALERT : GLASS, hover));
    }

    public boolean sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h, float alpha) {
        switch (id.getPath()) {
            case "widget/text_field", "widget/text_field_highlighted" -> {
                if (dungeons != null) {
                    // Field sprites are faded by the extractor's fill hook.
                    dungeons.field(g,x,y,w,h,focusField);
                    return true;
                }
                if (material != null) {
                    material.field(g,x,y,w,h,focusField,alpha);
                    return true;
                }
                if (focusField) surface(g, x-1,y-1,w+2,h+2,corner(7)+1,theme.accent(),alpha,INK,1);
                var input = surface(g, x, y, w, h, corner(7), theme.tint(), alpha, FIELD, fieldHover);
                controls.add(input);
            }
            case "widget/scroller_background" -> ink(g, x+1,y, w-2,h, ARGB.white(.12f * alpha));
            case "widget/scroller" -> ink(g, x+1,y,w-2,h, ARGB.white(.76f * alpha));
            default -> { return false; }
        }
        return true;
    }

    private static boolean highlighted(AbstractWidget widget) {
        return widget.active && (widget.isHovered() || widget.isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard());
    }

    private Motion motion(AbstractWidget widget) {
        Motion m = motions.computeIfAbsent(widget, ignored -> new Motion());
        m.hover += ((highlighted(widget) ? 1 : 0) - m.hover) * ease;
        m.press += ((pressed == widget ? 1 : 0) - m.press) * ease;
        return m;
    }

    public boolean widget(GuiGraphicsExtractor g, AbstractWidget widget, int mouseX, int mouseY) {
        if (widget instanceof PlayerSkinWidget) card(g,widget,false);
        if (widget instanceof EditBox || widget instanceof MultiLineEditBox) {
            focusField = widget.isFocused();
            fieldHover = motion(widget).hover;
            return false;
        }
        if (!(widget instanceof Button || widget instanceof CycleButton<?> || widget instanceof AbstractSliderButton)) return false;
        Motion m = motion(widget);
        boolean hover = highlighted(widget);
        int x = widget.getX(), y = widget.getY(), w = widget.getWidth(), h = widget.getHeight();
        float a = widget.getAlpha() * (widget.active ? 1 : .58f);
        String title = widget.getMessage().getString();
        boolean primary = title.equals("Готово") || title.equals("Сохранить") || title.equals("Применить");
        boolean destructive = title.equals("Удалить") || title.equals("Удалить тему") || title.startsWith("Сбросить обучение");
        int icon = widget instanceof ModerationScreen.Section section ? section.index : -1;
        int baseline = y + (h - 9) / 2;
        int foreground = ARGB.white(a);
        if (dungeons != null && widget instanceof ThemeSwitch choice) {
            foreground = dungeons.tab(g,choice,choice.position(ease),m.hover,a);
        } else if (dungeons != null) {
            foreground = dungeons.button(g,widget,title,primary || home && widget instanceof CycleButton<?>,destructive,m.hover,m.press,a);
        } else if (material != null) {
            foreground = material.button(g,widget,icon,home && widget instanceof CycleButton<?>,primary,destructive,m.hover,m.press,a);
        } else {
            int tint = primary ? theme.accent() : destructive ? 0x8B2736 : theme.tint();
            float grow = theme.motion() ? .65f*m.hover - 1.25f*m.press : 0;
            float dx = theme.motion() && widget.isHovered() ? Math.clamp((mouseX - x - w*.5f) * .03f,-.8f,.8f)*m.hover : 0;
            var button = surface(g,x-grow+dx,y-grow,w+2*grow,h+2*grow, corner(h*.5f), tint, a,
                    primary || destructive ? ACCENT : GLASS, m.hover);
            controls.add(button);
            if (primary && (ARGB.red(tint)*.2126 + ARGB.green(tint)*.7152 + ARGB.blue(tint)*.0722) > 168) foreground = ARGB.color(Math.round(255*a),0x071325);
        }
        if (widget instanceof ThemeSwitch && dungeons != null) {
            label(g,title,x+4,x+w-4,baseline,foreground,true,hover);
        } else if (widget instanceof ThemeSwitch choice) {
            float position = choice.position(ease);
            float scale = choice.compact ? .68f : material != null ? 1.35f : 1;
            int left = x + (choice.compact ? 5 : 8);
            toggle(g,left,y+h*.5f,position,scale,m,a);
            label(g,title,left+Math.round(25*scale)+(choice.compact ? 3 : 7),x+w-(choice.compact ? 4 : 8),baseline,
                    choice.selected ? ARGB.color(Math.round(255*a),highlight()) : foreground,choice.compact,hover);
        } else if (widget instanceof AbstractSliderButton slider) {
            slider(g, slider, m, a);
            label(g, title, x+6, x+w-6, y+2, foreground, true, hover);
        } else if (widget instanceof CycleButton<?> cycle && cycle.getValue() instanceof Boolean on
                && widget.getMessage().getContents() instanceof TranslatableContents translation
                && translation.getArgs().length == 2 && translation.getArgs()[0] instanceof Component name
                && (CommonComponents.OPTION_ON.equals(translation.getArgs()[1]) || CommonComponents.OPTION_OFF.equals(translation.getArgs()[1]))) {
            float target = on ? 1 : 0;
            if (m.position < 0) m.position = target;
            m.position += (target - m.position) * ease;
            if (dungeons != null) {
                label(g,name.getString(),x+7,x+w-21,baseline,foreground,false,hover);
                dungeons.check(g,x+w-16,y+h/2,m.position,home,a);
            } else {
                label(g,name.getString(),x+10,x+w-38,baseline,foreground,false,hover);
                toggle(g,x+w-32,y+h*.5f,m.position,1,m,a);
            }
        } else if (dungeons != null && widget instanceof ModerationScreen.Section section) {
            dungeons.section(g,section,m.hover,a);
            label(g,title,x+25,x+w-18,baseline,foreground,false,hover);
        } else if (widget instanceof ModerationScreen.Section section) {
            int size = Math.min(h-(material==null ? 6 : 4),18);
            if (material != null) material.icon(g,icon,x+5,y+h/2,size,m.hover,a);
            else g.blit(RenderPipelines.GUI_TEXTURED, GLYPHS, x+5, y+(h-size)/2, 64*icon, 0, size,size,64,64,768,64,ARGB.white(a));
            label(g,title,x+size+11,x+w-14,baseline,foreground,false,hover);
            section.arrow(g,a);
        } else {
            int margin = w < 32 ? 1 : w < 96 ? 4 : 6;
            label(g,title,x+margin,x+w-margin,baseline,foreground,true,hover);
        }
        return true;
    }

    private void toggle(GuiGraphicsExtractor g, float x, float y, float position, float scale, Motion m, float alpha) {
        float interaction = Math.min(1, Math.min(position,1-position)*3 + .35f*m.hover + m.press);
        if (material != null) {
            material.toggle(g,x,y,position,scale,interaction,alpha);
            return;
        }
        int color = ARGB.srgbLerp(position, 0xFF60636C, 0xFF34C759);
        surface(g,x,y-6.5f*scale,25*scale,13*scale,6.5f*scale,color,alpha,TRACK,0);
        float expand = theme.motion() ? interaction*1.6f : 0;
        surface(g,x+(1+10*position-expand)*scale,y-(5.5f+expand)*scale,(13+2*expand)*scale,(11+2*expand)*scale,8*scale,0xFFFFFF,alpha,THUMB,interaction);
    }

    private void slider(GuiGraphicsExtractor g, AbstractSliderButton widget, Motion m, float alpha) {
        float value = (float)((SliderAccessor)widget).solitude$value();
        if (dungeons != null) {
            dungeons.slider(g,widget,value,alpha);
            return;
        }
        if (material != null) {
            material.slider(g,widget,value,m.press,alpha);
            return;
        }
        float x = widget.getX()+4, y = widget.getBottom()-5;
        float w = widget.getWidth()-8, pos = x+w*value;
        ink(g,x,y-1,w,2,ARGB.white(.32f*alpha));
        if (value > .002) ink(g,x,y-1,w*value,2,ARGB.color(Math.round(alpha*255), theme.accent()));
        float drag = Math.min(1,m.press + .3f*m.hover);
        float expand = theme.motion() ? 1.5f*drag : 0;
        surface(g,pos-4-expand,y-2.8f-expand,8+2*expand,5.6f+2*expand,5,0xFFFFFF,alpha,THUMB,drag);
    }

    void connect(int mouseX, int mouseY, boolean overHud) {
        if (dungeons != null || material != null || !theme.motion() || theme.attraction() == 0) return;
        if (overHud) {
            hudMouseX = mouseX;
            hudMouseY = mouseY;
            return;
        }
        GlassSurface source = null, neighbor = null;
        float nearest = 5;
        for (var c : controls) {
            float distance = c.distanceTo(mouseX, mouseY);
            if (distance < nearest || distance == nearest && source != null && c.hover > source.hover) {
                nearest = distance;
                source = c;
            }
        }
        if (source == null) return;
        float best = 24;
        for (var c : controls) {
            if (c == source) continue;
            float gap = source.gap(c);
            if (gap < -2 || gap > 13) continue;
            float distance = c.distanceTo(mouseX, mouseY);
            if (distance < best) { best = distance; neighbor = c; }
        }
        if (neighbor == null) return;
        // Keep the neck intact while crossing the small gap between two controls.
        float amount = Math.max(source.hover, neighbor.hover);
        if (nearest > 0 && best <= 7) amount = 1;
        source.join(neighbor, amount * Math.clamp((24 - best)/16, 0, 1), mouseX, mouseY);
    }
}
