package su.solitude.moderation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

abstract class ModerationSettingsScreen extends Screen {
    private enum Panel { AFK, VOICE, VANISH }

    protected final ModerationConfig draft;
    private final Screen parent;
    private final List<AbstractWidget> disabledWidgets = new ArrayList<>();
    private HudPanel.Bounds afkBounds;
    private HudPanel.Bounds voiceBounds;
    private HudPanel.Bounds vanishBounds;
    private Panel front = Panel.VOICE;
    private Panel held;
    private HudPanel.Bounds dragBounds;
    private double pressX;
    private double pressY;
    private boolean moved;
    private float controlsAlpha = 1;
    private long lastFrame;
    private AbstractSliderButton shadeSlider;
    private HighlightSound previewSound;
    private final GlassUi glassUi = new GlassUi();
    private final GlassUi.ScreenFont screenFont;

    ModerationSettingsScreen(Screen parent, ModerationConfig draft, Component title) {
        this(parent, draft, title, new GlassUi.ScreenFont());
    }

    private ModerationSettingsScreen(Screen parent, ModerationConfig draft, Component title, GlassUi.ScreenFont screenFont) {
        super(net.minecraft.client.Minecraft.getInstance(), new net.minecraft.client.gui.Font(screenFont),title);
        this.screenFont = screenFont;
        this.parent = parent;
        this.draft = draft;
    }

    @Override
    protected final void init() {
        resetInteraction();
        screenFont.body = theme().dungeons() ? DungeonsUi.BODY : styledControls() ? GlassUi.FONT : FontDescription.DEFAULT;
        initSettings();
    }

    protected abstract void initSettings();

    UiTheme theme() { return draft.themes.current(); }
    final boolean styledControls() { return theme().styledControls(); }

    @Override
    public final void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (!styledControls()) {
            super.extractBackground(graphics, mouseX, mouseY, delta);
            return;
        }
        if (minecraft.level == null) extractPanorama(graphics, delta);
        if (theme().dungeons()) {
            DungeonsUi.background(graphics,theme(),controlsAlpha);
            dungeonsHeader(graphics,controlsAlpha);
            minecraft.gui.hud.extractDeferredSubtitles();
            return;
        }
        int tint = net.minecraft.util.ARGB.srgbLerp(.2f, 0xFF020712, 0xFF000000 | theme().tint()) & 0xFFFFFF;
        if (theme().material()) {
            int base = MaterialUi.background(theme());
            graphics.fill(0,0,width,height,Math.round(233 * controlsAlpha) << 24 | base & 0xFFFFFF);
        } else graphics.fillGradient(0,0,width,height,Math.round(126 * controlsAlpha) << 24 | tint, Math.round(177 * controlsAlpha) << 24 | tint);
        minecraft.gui.hud.extractDeferredSubtitles();
    }

    // All tabs share one editing session. Coalesce typing and dragging, flush on any screen change.
    protected final void changed() {
        draft.saveTicks = 8;
    }

    final void autosave(boolean flush) {
        if (draft.saveTicks == 0 || !flush && --draft.saveTicks > 0) return;
        try {
            SolitudeModeration.save(draft.copy());
            draft.resetLearning = false;
            draft.saveTicks = 0;
        } catch (IOException e) {
            draft.saveTicks = 100;
            SolitudeModeration.LOGGER.error("Could not save settings", e);
            minecraft.gui.hud.getChat().addClientSystemMessage(Component.literal("[Solitude] Не удалось записать настройки.")
                    .withStyle(net.minecraft.ChatFormatting.RED));
        }
    }

    protected final void addDoneButton() {
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> onClose())
                .bounds(width / 2 - 75, compactFooterY(), 150, 20).build());
    }

    protected final void addDoneButton(int contentBottom) {
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> onClose())
                .bounds(width / 2 - 75, Math.min(height - 26, contentBottom + 18), 150, 20).build());
    }

    protected final int compactFooterY() {
        int bottom = 0;
        for (var child : children()) {
            if (child instanceof AbstractWidget widget && widget.visible) bottom = Math.max(bottom, widget.getBottom());
        }
        return Math.min(height - 26, bottom == 0 ? height - 26 : bottom + 18);
    }

    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {}

    protected void dungeonsHeader(GuiGraphicsExtractor graphics, float alpha) {
        DungeonsUi.masthead(graphics,23,false,alpha);
    }

    protected void dungeonsContent(GuiGraphicsExtractor graphics, DungeonsUi ui, float alpha) {
        // Keep the frame clear of the HUD, which is positioned independently of the form.
        int left = width, top = height, bottom = 0;
        for (var child : children()) {
            if (child instanceof AbstractWidget widget && widget != shadeSlider && widget.visible) {
                left = Math.min(left,Math.min(widget.getX(),width-widget.getRight()));
                top = Math.min(top,widget.getY());
                bottom = Math.max(bottom,widget.getBottom());
            }
        }
        if (top < 24 || top == height || bottom <= top) return;
        int margin = Math.max(2,left-7);
        int panelTop = Math.clamp(top-3,23,26);
        ui.panel(graphics,margin,panelTop,width-2*margin,Math.min(height-2,bottom+8)-panelTop,alpha);
    }

    protected final void status(GuiGraphicsExtractor g, String text, int y, int color, boolean loading) {
        var loader = GlassUi.loader(g);
        int center = width/2;
        if (loading && theme().loadingIndicatorEnabled() && loader != null && font.width(text) <= width-30) {
            center += 7;
            loader.indicator(g,center-font.width(text)/2-9,y+4,11,controlsAlpha);
        }
        g.centeredText(font,text,center,y,faded(color));
    }

    protected boolean showHudPreview() { return true; }

    protected boolean showVanishPreview() { return false; }

    protected boolean dimPlayerSkinPreview() { return true; }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        long now = System.nanoTime();
        float step = lastFrame == 0 ? 1 : Math.clamp((now - lastFrame) / 180_000_000f, 0, 1);
        lastFrame = now;
        boolean draggingHud = held != null && moved;
        controlsAlpha = draggingHud ? Math.max(0.08f, controlsAlpha - step) : Math.min(1, controlsAlpha + step);
        fadeWidgets(controlsAlpha);

        boolean styled = styledControls();
        if (styled) glassUi.begin(graphics,theme(),this instanceof ModerationScreen,true,step);
        try {
            extractControls(graphics, mouseX, mouseY, delta, draggingHud, styled);
        } finally {
            if (styled) glassUi.end(graphics);
        }
    }

    private void extractControls(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, boolean draggingHud, boolean styled) {
        boolean onSlider = shadeSlider != null && shadeSlider.isMouseOver(mouseX,mouseY);
        int contentX = held == null && !onSlider && panelAt(mouseX, mouseY) == null ? mouseX : -1;
        if (theme().dungeons()) dungeonsContent(graphics,glassUi.dungeons(),controlsAlpha);
        super.extractRenderState(graphics, contentX, mouseY, delta);
        if (styled) glassUi.connect(mouseX, mouseY, contentX < 0);
        drawTitle(graphics);
        extractSettings(graphics, contentX, mouseY, delta);
        if (theme().dungeons()) glassUi.dungeons().snow(graphics,controlsAlpha);

        if (!showHudPreview() || SolitudeServer.isCurrent(minecraft) && !SolitudeModeration.gameActive()) {
            afkBounds = voiceBounds = vanishBounds = null;
            return;
        }

        graphics.nextStratum();
        if (dimPlayerSkinPreview()) dimSkinPreview(graphics);
        for (Panel panel : Panel.values()) {
            if (panel == front) continue;
            drawPanel(graphics, panel, !draggingHud);
            graphics.nextStratum();
        }
        drawPanel(graphics, front, !draggingHud);
        if (shadeSlider != null) {
            graphics.nextStratum();
            shadeSlider.extractRenderState(graphics, mouseX, mouseY, delta);
        }
    }

    protected void drawTitle(GuiGraphicsExtractor graphics) {
        if (theme().dungeons() || showVanishPreview()) headerTitle(graphics,title.getString());
        else graphics.centeredText(font, title, width / 2, 10, faded(0xFFFFFF));
    }

    protected final void headerTitle(GuiGraphicsExtractor graphics, String text) {
        // Use the widest free part of the header, even after the HUD panels trade places.
        HudPanel.Bounds[] panels = {afkBounds, voiceBounds, vanishBounds};
        int center = width/2, available = 0;
        for (int i = -1; i < panels.length; i++) {
            if (i >= 0 && (panels[i] == null || panels[i].top() >= 23)) continue;
            int left = i < 0 ? 5 : panels[i].right()+5;
            int right = width-5;
            for (var b : panels) {
                if (b != null && b.top() < 23 && b.right()+5 > left) right = Math.min(right,b.left()-5);
            }
            if (right-left > available) {
                available = right-left;
                center = (left+right)/2;
            }
        }
        if (available == 0) return;
        if (theme().dungeons()) {
            DungeonsUi.heading(graphics,text,center,6,available,10,true,controlsAlpha);
            return;
        }
        float scale = Math.min(1,available/(float)Math.max(1,font.width(text)));
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(center,14-Math.round(4*scale)).scale(scale);
        graphics.centeredText(font,text,0,0,faded(0xFFFFFF));
        pose.popMatrix();
    }

    protected final int faded(int rgb) {
        if (theme().dungeons()) {
            rgb = switch (rgb) {
                case 0x75D9FF -> glassUi.dungeons().highlight() & 0xFFFFFF;
                case 0xD0D0D0, 0xBBBBBB -> 0xB7BAC2;
                case 0xE2E9F5 -> 0xEEEDF0;
                case 0xFF7777, 0xFF9696 -> 0xFF9B8C;
                case 0x83EA98 -> 0x8BD5B9;
                default -> rgb;
            };
        } else if (styledControls() && rgb == 0x75D9FF) rgb = net.minecraft.util.ARGB.srgbLerp(.57f,0xFF000000 | theme().accent(),0xFFFFFFFF) & 0xFFFFFF;
        return (Math.round(controlsAlpha * 255) << 24) | rgb;
    }

    protected final void addSoundPicker(String section, int x, int y, int w) {
        addRenderableWidget(Button.builder(Component.literal(section.equals("skin") ? "Выбрать звук" : "Звуки детекторов"),
                button -> minecraft.gui.setScreen(new SoundPickerScreen(this, draft, section))).bounds(x, y, w, 20).build());
    }

    protected final void addSignalVolume(int left, int top, int width, IntSupplier volume, IntConsumer change, String detector) {
        int testWidth = 72;
        addRenderableWidget(new AbstractSliderButton(left, top, width - testWidth - 4, 20,
                volumeLabel(volume.getAsInt()), volume.getAsInt() / 100.0) {
            @Override
            protected void updateMessage() {
                setMessage(volumeLabel(volume.getAsInt()));
            }

            @Override
            protected void applyValue() {
                change.accept((int) Math.round(value * 100));
                changed();
            }
        });
        addRenderableWidget(Button.builder(Component.literal("Проверить"),
                button -> {
                    HighlightSound.stop(minecraft, previewSound);
                    previewSound = HighlightSound.play(minecraft, volume.getAsInt(), draft.sound(detector));
                })
                .bounds(left + width - testWidth, top, testWidth, 20).build());
    }

    private static Component volumeLabel(int percent) {
        return Component.literal("Громкость сигнала: " + percent + "%");
    }

    protected final <T extends AbstractWidget> T addTextInput(T widget) {
        if (styledControls() && widget instanceof net.minecraft.client.gui.components.EditBox input) {
            input.setTextShadow(false);
            input.setTextColor(theme().dungeons() ? 0xFFEEEDF0 : 0xFFFFFFFF);
        }
        addWidget(widget);
        addRenderableOnly((graphics, mouseX, mouseY, delta) -> {
            // Vanilla text fields ignore AbstractWidget's alpha for their sprites and text.
            GuiOpacity opacity = (GuiOpacity) graphics;
            float previous = opacity.solitude$setOpacity(controlsAlpha);
            try {
                widget.extractRenderState(graphics, mouseX, mouseY, delta);
            } finally {
                opacity.solitude$setOpacity(previous);
            }
        });
        return widget;
    }

    protected final Component inputHint(String text) {
        return styledControls() ? GlassUi.styled(text,screenFont.body).withColor(theme().dungeons() ? 0xB7BAC2 : 0xC2CEDF) : Component.literal(text);
    }

    // WidgetTooltipHolder wraps its text with the global font after this screen's pass.
    protected final Tooltip tip(String text) {
        return Tooltip.create(styledControls() ? GlassUi.styled(text,screenFont.body) : Component.literal(text));
    }

    private void dimSkinPreview(GuiGraphicsExtractor graphics) {
        if (controlsAlpha == 1) return;
        int tint = Math.round((1 - controlsAlpha) * 255) << 24;
        for (var child : children()) {
            if (child instanceof PlayerSkinWidget widget && widget.visible) {
                graphics.fill(widget.getX(), widget.getY(), widget.getRight(), widget.getBottom(), tint);
            }
        }
    }

    private void drawPanel(GuiGraphicsExtractor graphics, Panel panel, boolean outline) {
        HudPanel.Bounds bounds;
        if (panel == Panel.AFK) {
            afkBounds = bounds = SolitudeModeration.previewAfk(graphics, draft.afkHud);
        } else if (panel == Panel.VOICE) {
            voiceBounds = bounds = SolitudeModeration.previewVoice(graphics, draft);
        } else if (showVanishPreview() && draft.vanishDisplay == ModFunctions.VanishDisplay.HUD) {
            vanishBounds = bounds = SolitudeModeration.previewVanish(graphics, draft.vanishHud);
        } else {
            vanishBounds = null;
            return;
        }
        if (outline && !styledControls()) bounds.drawOutline(graphics);
    }

    private Panel panelAt(double x, double y) {
        boolean onAfk = afkBounds != null && afkBounds.contains(x, y);
        boolean onVoice = voiceBounds != null && voiceBounds.contains(x, y);
        boolean onVanish = vanishBounds != null && vanishBounds.contains(x, y);
        if (front == Panel.AFK && onAfk || front == Panel.VOICE && onVoice || front == Panel.VANISH && onVanish) return front;
        if (onAfk) return Panel.AFK;
        if (onVoice) return Panel.VOICE;
        return onVanish ? Panel.VANISH : null;
    }

    @Override
    public final boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (held != null) return true;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (shadeSlider != null && shadeSlider.mouseClicked(event, doubleClick)) {
                glassUi.pressed = shadeSlider;
                setFocused(shadeSlider);
                setDragging(true);
                return true;
            }
            closeShadeSlider();
            Panel panel = panelAt(event.x(), event.y());
            if (panel != null) {
                clearFocus();
                setDragging(false);
                if (event.hasShiftDown()) {
                    boolean[] hits = {
                            afkBounds != null && afkBounds.contains(event.x(), event.y()),
                            voiceBounds != null && voiceBounds.contains(event.x(), event.y()),
                            vanishBounds != null && vanishBounds.contains(event.x(), event.y())
                    };
                    for (int i = 1; i <= hits.length; i++) {
                        Panel candidate = Panel.values()[(panel.ordinal() + i) % Panel.values().length];
                        if (hits[candidate.ordinal()]) {
                            panel = candidate;
                            break;
                        }
                    }
                }
                held = front = panel;
                dragBounds = bounds(panel);
                pressX = event.x();
                pressY = event.y();
                return true;
            }
        }
        boolean clicked = super.mouseClicked(event, doubleClick);
        if (clicked && getFocused() instanceof AbstractWidget widget) glassUi.pressed = widget;
        return clicked;
    }

    @Override
    public final boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (held == null) return super.mouseDragged(event, deltaX, deltaY);
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) movePanel(event);
        return true;
    }

    @Override
    public final boolean mouseReleased(MouseButtonEvent event) {
        glassUi.pressed = null;
        if (held == null) return super.mouseReleased(event);
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return true;
        movePanel(event);
        if (!moved) openShadeSlider(held, dragBounds);
        finishDrag();
        return true;
    }

    private void movePanel(MouseButtonEvent event) {
        double dx = event.x() - pressX;
        double dy = event.y() - pressY;
        if (!moved) {
            if (dx * dx + dy * dy < 9) return;
            moved = true;
            for (var child : children()) {
                if (child instanceof AbstractWidget widget && widget.active) {
                    disabledWidgets.add(widget);
                    widget.active = false;
                }
            }
        }
        HudPanel.Placement placement = placement(held);
        setPlacement(held, placement.move(dragBounds.left() + dx, dragBounds.top() + dy, dragBounds, width, height));
    }

    private void finishDrag() {
        held = null;
        moved = false;
        for (AbstractWidget widget : disabledWidgets) widget.active = true;
        disabledWidgets.clear();
    }

    private HudPanel.Placement placement(Panel panel) {
        return switch (panel) {
            case AFK -> draft.afkHud;
            case VOICE -> draft.voiceHud;
            case VANISH -> draft.vanishHud;
        };
    }

    private void setPlacement(Panel panel, HudPanel.Placement placement) {
        switch (panel) {
            case AFK -> draft.afkHud = placement;
            case VOICE -> draft.voiceHud = placement;
            case VANISH -> draft.vanishHud = placement;
        }
        changed();
    }

    private HudPanel.Bounds bounds(Panel panel) {
        return switch (panel) {
            case AFK -> afkBounds;
            case VOICE -> voiceBounds;
            case VANISH -> vanishBounds;
        };
    }

    private void openShadeSlider(Panel panel, HudPanel.Bounds bounds) {
        int sliderWidth = Math.min(156, width - 12);
        int x = Math.clamp((bounds.left() + bounds.right() - sliderWidth) / 2, 6, width - 6 - sliderWidth);
        int y = bounds.bottom() + 4;
        if (y + 20 > height - 4) y = Math.max(4, bounds.top() - 24);
        String label = switch (panel) {
            case AFK -> "Фон AFK: ";
            case VOICE -> "Фон войса: ";
            case VANISH -> "Фон ваниша: ";
        };
        double initial = placement(panel).opacity() / 255.0;
        Component initialLabel = Component.literal(label + Math.round(initial * 100) + "%");
        shadeSlider = addWidget(new AbstractSliderButton(x, y, sliderWidth, 20, initialLabel, initial) {
            @Override
            protected void updateMessage() {
                setMessage(Component.literal(label + Math.round(value * 100) + "%"));
            }

            @Override
            protected void applyValue() {
                setPlacement(panel, placement(panel).withOpacity((int) Math.round(value * 255)));
            }
        });
        setFocused(shadeSlider);
    }

    private void closeShadeSlider() {
        if (shadeSlider == null) return;
        if (getFocused() == shadeSlider) clearFocus();
        removeWidget(shadeSlider);
        shadeSlider = null;
        setDragging(false);
    }

    @Override
    public final boolean keyPressed(KeyEvent event) {
        if (held != null) return true;
        if (shadeSlider != null && event.isEscape()) {
            closeShadeSlider();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public final boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return held != null || panelAt(x, y) != null || scrollSettings(x, y, horizontal, vertical);
    }

    protected boolean scrollSettings(double x, double y, double horizontal, double vertical) {
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private void resetInteraction() {
        glassUi.pressed = null;
        finishDrag();
        closeShadeSlider();
        afkBounds = voiceBounds = vanishBounds = null;
        controlsAlpha = 1;
        lastFrame = 0;
        setDragging(false);
    }

    @Override
    public void removed() {
        HighlightSound.stop(minecraft, previewSound);
        previewSound = null;
        autosave(true);
        resetInteraction();
        super.removed();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public final boolean isPauseScreen() {
        return false;
    }
}
