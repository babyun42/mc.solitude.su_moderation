package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

final class ModerationScreen extends ModerationSettingsScreen {
    private final SkinScreen.BrowseState skinBrowse;
    private int top, row, column, left, hint;
    private int bannerY, bannerHeight, toggleY, buttonHeight;

    ModerationScreen(Screen parent, ModerationConfig config, SkinScreen.BrowseState skinBrowse) {
        super(parent, config.copy(), Component.literal("Solitude · Настройки модерации"));
        this.skinBrowse = skinBrowse;
    }

    @Override
    protected void initSettings() {
        column = Math.min(154, (width - 30) / 2);
        int w = column * 2 + 6;
        left = (width - w) / 2;
        row = Math.clamp((height - 62) / 7, 22, 32);
        top = Math.max(24, (height - 7 * row - 22) / 2 + 15);
        int toggleX = left, toggleWidth = w;
        toggleY = top;
        buttonHeight = Math.min(26, row - 4);
        if (theme().dungeons()) {
            // Keep the entire grid accessible down to the minimum 320 × 240 GUI.
            column = Math.min((width-30)/2,Math.clamp(height*3/5+40,180,244));
            left = (width-2*column-6)/2;
            int gap = Math.clamp(height/34,7,14);
            row = Math.clamp((height-51)/9,21,34);
            buttonHeight = row-Math.clamp(row/5,4,7);
            int free = height-28-2*gap-6*row-14;
            bannerHeight = Math.clamp(free,42,Math.round((column*2+6)*.27f));
            bannerY = 28+gap+Math.max(0,free-bannerHeight)/2;
            top = bannerY + bannerHeight + gap;
            toggleWidth = 136;
            toggleX = left + (column*2+6)/22;
            toggleY = bannerY+bannerHeight-buttonHeight-Math.max(6,bannerHeight/7);
        }
        addRenderableWidget(CycleButton.onOffBuilder(draft.enabled).create(toggleX, toggleY, toggleWidth, buttonHeight,
                Component.literal("Solitude Moderation"), (button, value) -> { draft.enabled = value; changed(); autosave(true); }));
        addSection("Мод чата", 0, () -> new ChatSettingsScreen(this, draft));
        addSection("Мод войс-чата", 1, () -> new VoiceSettingsScreen(this, draft));
        addSection("Мод скинов", 2, () -> new SkinScreen(this, draft, skinBrowse));
        addSection("Мод AFK", 3, () -> new AfkSettingsScreen(this, draft));
        addSection("Наказание", 4, () -> new PenaltySettingsScreen(this, draft));
        addSection("Проверка игрока", 5, () -> new PlayerCheckScreen(this, draft));
        addSection("Мод функции", 6, () -> new ModFunctionsScreen(this, draft));
        addSection("Персонал", 7, () -> new StaffScreen(this, draft));
        addSection("Звуки мода", 8, () -> new SoundSettingsScreen(this, draft));
        addSection("Настройки мода", 9, () -> new GeneralSettingsScreen(this, draft));
        hint = top + row * 6 + 1;
        addSection("Темы", 10, () -> new ThemeScreen(this, draft));
        addRenderableWidget(Button.builder(Component.literal("Готово"), button -> onClose())
                .bounds(left + column + 6, sectionY(11), column, buttonHeight).build());
    }

    private int sectionY(int index) {
        if (theme().dungeons()) return top + row * (index/2);
        return index >= 10 ? hint + 16 : top + row * (1 + index/2);
    }

    private void addSection(String name, int index, Supplier<Screen> screen) {
        int x = left + (index % 2) * (column + 6);
        addRenderableWidget(new Section(x, sectionY(index), column, buttonHeight, name, index,
                button -> minecraft.gui.setScreen(screen.get())));
    }

    static final class Section extends Button.Plain {
        final int index;

        Section(int x, int y, int width, int height, String name, int index, OnPress action) {
            super(x, y, width, height, Component.literal(name), action, DEFAULT_NARRATION);
            this.index = index;
        }

        @Override protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            super.extractContents(g, mouseX, mouseY, delta);
            arrow(g, getAlpha());
        }

        void arrow(GuiGraphicsExtractor g, float alpha) {
            // Centre the actual chevron, independent of the font's baseline and side bearings.
            int color = net.minecraft.util.ARGB.white(.85f * alpha);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(getRight() - 10 + 1.5f, getY() + getHeight() * .5f);
            pose.rotate((float) (Math.PI / 4));
            pose.scale(.70710677f);
            g.fill(-6, -1, 1, 1, color);
            g.fill(-1, 1, 1, 6, color);
            pose.popMatrix();
        }
    }

    @Override protected void dungeonsHeader(GuiGraphicsExtractor g, float alpha) {
        DungeonsUi.masthead(g,28,true,alpha);
        int w = column*2+6, x = left + w/22;
        DungeonsUi.banner(g,left,bannerY,w,bannerHeight,alpha);
        int room = toggleY-bannerY;
        if (room >= 49) {
            int size = Math.min(23,(room-10)/3);
            int start = bannerY+(room-2*size-size/5)/2;
            DungeonsUi.heading(g,"Настройки",x,start,column,size,false,alpha);
            DungeonsUi.heading(g,"модерации",x,start+size+size/5,column,size,false,alpha);
        } else {
            int size = Math.min(15,room/3+1);
            DungeonsUi.heading(g,"Настройки модерации",x,bannerY+(room-size)/2,w*55/100,size,false,alpha);
        }
    }

    @Override protected void drawTitle(GuiGraphicsExtractor graphics) {
        if (theme().dungeons()) return;
        if (!styledControls()) {
            graphics.centeredText(font,title,width / 2,top - 16,faded(0xFFFFFF));
            return;
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(width * .5f,top - 21).scale(1.45f);
        graphics.centeredText(font,"Настройки модерации",0,0,faded(0xFFFFFF));
        graphics.pose().popMatrix();
    }

    @Override protected void dungeonsContent(GuiGraphicsExtractor graphics, DungeonsUi ui, float alpha) {
        // The home screen's sections are individual cards below the banner.
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.centeredText(font, draft.enabled && SolitudeServer.isCurrent(minecraft) && !SolitudeModeration.gameActive()
                        ? "До входа в игровой режим работают только скины." : "HUD: перетаскивание — позиция, клик — фон.",
                width / 2, hint, faded(0xE2E9F5));
    }
}
