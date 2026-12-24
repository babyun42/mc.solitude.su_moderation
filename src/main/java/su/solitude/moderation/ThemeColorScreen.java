package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

final class ThemeColorScreen extends ModerationSettingsScreen {
    private static final int[] PALETTE = {
            0xFF453A, 0xFF9F0A, 0xFFD60A, 0x34C759, 0x00C7BE, 0x32ADE6, 0x007AFF, 0x8855F6, 0xFF2D55, 0xFFFFFF,
            0x451626, 0x562C19, 0x443421, 0x143528, 0x003740, 0x243650, 0x10254B, 0x160F33, 0x331633, 0x090A0F
    };
    private static final String[] CHANNELS = {"Красный", "Зелёный", "Синий"};
    private final boolean accent;
    private final Consumer<String> apply;
    private UiTheme sample;
    private int y;

    ThemeColorScreen(ThemeScreen parent, ModerationConfig draft, UiTheme sample, boolean accent, Consumer<String> apply) {
        super(parent, draft, Component.literal(accent ? "Цвет акцента" : sample.style() == UiTheme.Style.GLASS ? "Цвет стекла" : "Цвет фона"));
        this.sample = sample;
        this.accent = accent;
        this.apply = apply;
    }

    @Override UiTheme theme() { return sample; }
    private int rgb() { return accent ? sample.accent() : sample.tint(); }
    private int channel(int index) { return rgb() >> (16 - 8*index) & 255; }
    private Component channelLabel(int index) { return Component.literal(CHANNELS[index] + ": " + channel(index)); }

    @Override protected void initSettings() {
        int w = Math.min(290,width-20), x = (width-w)/2, step = w/10;
        y = Math.max(29, (height-177)/2);
        for (int i=0; i<PALETTE.length; i++) {
            int color = PALETTE[i];
            int left = width/2 - 5*step + (i%10)*step + (step-21)/2;
            addRenderableWidget(new Swatch(this,left,y+16+i/10*24,21,UiTheme.hex(color),() -> color,() -> rgb()==color, () -> {
                sample = sample.withColor(accent,color);
                rebuildWidgets();
            }));
        }
        for (int i=0; i<3; i++) {
            int index = i, shift = 16 - i*8;
            addRenderableWidget(new AbstractSliderButton(x,y+70+25*i,w,20,channelLabel(i),channel(i)/255.0) {
                @Override protected void updateMessage() { setMessage(channelLabel(index)); }
                @Override protected void applyValue() {
                    int color = (rgb() & ~(255 << shift)) | (int)Math.round(value*255) << shift;
                    sample = sample.withColor(accent,color);
                }
            });
        }
        int half = (w-6)/2;
        addRenderableWidget(Button.builder(Component.literal("Отмена"), b -> onClose()).bounds(x,y+157,half,20).build());
        addRenderableWidget(Button.builder(Component.literal("Применить"), b -> {
            apply.accept(UiTheme.hex(rgb()));
            onClose();
        }).bounds(x+half+6,y+157,half,20).build());
    }

    @Override protected void dungeonsContent(GuiGraphicsExtractor g, DungeonsUi ui, float alpha) {
        int w = Math.min(290,width-20);
        ui.panel(g,(width-w)/2-6,y-6,w+12,189,alpha);
    }

    @Override protected void drawTitle(GuiGraphicsExtractor g) {
        if (theme().dungeons()) super.drawTitle(g);
        else g.centeredText(font,title,width/2,y-13,faded(0xFFFFFF));
        if (theme().dungeons()) {
            g.fill(width/2-34,y,width/2-24,y+10,net.minecraft.util.ARGB.color(faded(0)>>>24,rgb()));
            g.outline(width/2-35,y-1,12,12,faded(0xB7BAC2));
        } else if (styledControls()) GlassUi.get(g).ink(g,width/2-34,y,10,10,faded(rgb()));
        g.centeredText(font,UiTheme.hex(rgb()),width/2+5,y+1,faded(0xFFFFFF));
    }

    static final class Swatch extends AbstractButton {
        private final IntSupplier color;
        private final BooleanSupplier selected;
        private final Runnable action;

        Swatch(ModerationSettingsScreen screen, int x, int y, int size, String label, IntSupplier color, BooleanSupplier selected, Runnable action) {
            super(x,y,size,size,Component.literal(label));
            this.color = color;
            this.selected = selected;
            this.action = action;
            setTooltip(screen.tip(label));
        }

        @Override public void onPress(InputWithModifiers input) { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
        @Override protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            int rgb = color.getAsInt();
            var ui = GlassUi.get(g);
            if (ui != null) ui.swatch(g,this,rgb,selected.getAsBoolean());
            else {
                g.fill(getX(),getY(),getRight(),getBottom(),ARGB.color(Math.round(255*getAlpha()),rgb));
                if (selected.getAsBoolean() || isHoveredOrFocused()) g.outline(getX(),getY(),getWidth(),getHeight(),ARGB.white(getAlpha()));
            }
        }
    }
}
