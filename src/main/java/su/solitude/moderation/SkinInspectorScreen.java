package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;

final class SkinInspectorScreen extends ModerationSettingsScreen {
    private static final double MAX_ZOOM = 8;
    private final PlayerInfo player;
    private PlayerSkinWidget model;
    private TextureView texture;
    private Button mode, name;
    private Button allow, block;
    private boolean showTexture;
    private boolean online;
    private java.util.concurrent.CompletableFuture<?> skinLoad;
    private double zoom = 1;

    SkinInspectorScreen(SkinScreen parent, ModerationConfig draft, PlayerInfo player) {
        super(parent, draft, Component.literal("Осмотр скина"));
        this.player = player;
    }

    @Override
    protected void initSettings() {
        int viewWidth = Math.min(width - 16, 420);
        int left = (width - viewWidth) / 2;
        int viewTop = 54;
        int viewHeight = Math.max(12, height - viewTop - 43);
        int footer = height - 26;
        int center = width / 2;
        int buttonY = theme().dungeons() ? 24 : 21;
        int buttonHeight = theme().dungeons() ? 16 : 18;

        name = addRenderableWidget(Button.builder(Component.literal(player.getProfile().name()), button -> openChat())
                .bounds(center - 59, buttonY, 118, buttonHeight).build());
        int side = Math.min(115, center - 67);
        allow = addRenderableWidget(Button.builder(Component.literal("В белый список"), button -> mark(false))
                .bounds(center - 63 - side, buttonY, side, buttonHeight).build());
        block = addRenderableWidget(Button.builder(Component.literal("В чёрный список"), button -> mark(true))
                .bounds(center + 63, buttonY, side, buttonHeight).build());
        allow.setTooltip(tip("Разрешить эту текстуру. Обучение учитывает близкие варианты."));
        block.setTooltip(tip("Указать часть скина и причину отметки."));
        model = addRenderableWidget(new PlayerSkinWidget(viewWidth, viewHeight, minecraft.getEntityModels(), this::skin) {
            private double pressX;
            private double pressY;
            private boolean moved;

            @Override
            public void onClick(MouseButtonEvent event, boolean doubleClick) {
                pressX = event.x();
                pressY = event.y();
                moved = false;
            }

            @Override
            protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
                if (Math.hypot(event.x() - pressX, event.y() - pressY) >= 3) moved = true;
                if (moved) super.onDrag(event, deltaX, deltaY);
            }

            @Override
            public void onRelease(MouseButtonEvent event) {
                if (!moved && Math.hypot(event.x() - pressX, event.y() - pressY) < 3) SolitudeModeration.openSkinChat(minecraft, player);
            }
        });
        model.setPosition(left, viewTop);
        texture = addRenderableWidget(new TextureView(left, viewTop, viewWidth, viewHeight));

        mode = addRenderableWidget(Button.builder(Component.empty(), button -> setTextureMode(!showTexture))
                .bounds(center - 124, footer, 103, 20).build());
        addRenderableWidget(Button.builder(Component.literal("−"), button -> changeZoom(1 / 1.5, center, viewTop + viewHeight / 2.0))
                .bounds(center - 17, footer, 24, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"), button -> changeZoom(1.5, center, viewTop + viewHeight / 2.0))
                .bounds(center + 11, footer, 24, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(center + 39, footer, 85, 20).build());
        tick();
    }

    private PlayerSkin skin() {
        return SkinScreen.skinFor(minecraft, player);
    }

    @Override
    protected boolean dimPlayerSkinPreview() {
        return false;
    }

    private void openChat() {
        SkinScreen.openModerationChat(minecraft, player);
    }

    private void mark(boolean blocked) {
        if (!online) return;
        SkinScreen.mark(minecraft, this, player, SkinWatch.textureKey(skin()), blocked);
        if (!blocked) tick();
    }

    @Override
    public void tick() {
        var connection = SkinScreen.connection(minecraft);
        online = connection != null && connection.getPlayerInfo(player.getProfile().id()) == player;
        name.active = online && SolitudeModeration.gameActive();
        String key = online ? SkinWatch.textureKey(skin()) : null;
        var entry = key == null ? null : draft.skins.get(key);
        allow.active = key != null && (entry == null || entry.blocked());
        block.active = key != null;
        block.setMessage(Component.literal(entry != null && entry.blocked() ? "Изменить" : "В чёрный список"));
        setTextureMode(showTexture);
    }

    private void setTextureMode(boolean enabled) {
        showTexture = enabled;
        texture.visible = online && showTexture;
        model.visible = online && !showTexture;
        mode.setMessage(Component.literal(showTexture ? "Модель 3D" : "Текстура / лупа"));
    }

    private void changeZoom(double factor, double x, double y) {
        if (!online) return;
        setTextureMode(true);
        texture.zoom(Math.clamp(zoom * factor, 1, MAX_ZOOM), x, y);
    }

    @Override
    protected boolean scrollSettings(double x, double y, double horizontal, double vertical) {
        if (!online || vertical == 0 || !texture.getRectangle().containsPoint((int) x, (int) y)) {
            return super.scrollSettings(x, y, horizontal, vertical);
        }
        changeZoom(Math.pow(1.5, vertical), x, y);
        return true;
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        String key = online ? SkinWatch.textureKey(skin()) : null;
        String warning = key == null ? null : SolitudeModeration.skinWarning(skin(), draft);
        if (warning != null) {
            String label = "Проверить: " + warning;
            if (font.width(label) > width - 16) {
                if (mouseY >= 40 && mouseY < 53) graphics.setTooltipForNextFrame(tip(label).toCharSequence(minecraft), mouseX, mouseY);
                label = font.plainSubstrByWidth(label, width - 25) + "…";
            }
            graphics.centeredText(font, label, width / 2, 42, faded(0xFF7777));
        } else if (key != null && draft.skins.get(key) != null) {
            graphics.centeredText(font, "Белый список", width / 2, 42, faded(0x83EA98));
        } else if (online && key == null) {
            if (GlassUi.loader(graphics) != null) {
                if (skinLoad == null) skinLoad = minecraft.getSkinManager().get(player.getProfile());
                boolean pending = !skinLoad.isDone();
                status(graphics,pending ? "Загрузка скина" : "Стандартный скин",42,0xD0D0D0,pending);
            } else graphics.centeredText(font, "Стандартный скин или идёт загрузка", width / 2, 42, faded(0xBBBBBB));
        }
        String hint;
        if (!online) hint = "Игрок вышел или недоступен.";
        else if (showTexture) hint = "Лупа ×" + Math.round(zoom * 10) / 10.0 + " · Колесо и перетаскивание";
        else hint = "Перетащите для поворота · Колесо открывает лупу";
        graphics.centeredText(font, hint, width / 2, height - 38, faded(0xD0D0D0));
    }

    private final class TextureView extends AbstractWidget {
        private double panX;
        private double panY;
        private boolean moved;

        TextureView(int x, int y, int width, int height) {
            super(x, y, width, height, Component.literal("Увеличенная текстура скина"));
        }

        private double size() {
            return Math.min(getWidth(), getHeight()) * zoom;
        }

        void zoom(double next, double x, double y) {
            double ratio = next / zoom;
            double offsetX = x - getX() - getWidth() / 2.0;
            double offsetY = y - getY() - getHeight() / 2.0;
            zoom = next;
            pan((panX - offsetX) * ratio + offsetX, (panY - offsetY) * ratio + offsetY);
        }

        private void pan(double x, double y) {
            double limitX = Math.max(0, (size() - getWidth()) / 2);
            double limitY = Math.max(0, (size() - getHeight()) / 2);
            panX = Math.clamp(x, -limitX, limitX);
            panY = Math.clamp(y, -limitY, limitY);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            moved = false;
        }

        @Override
        protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
            moved = true;
            pan(panX + deltaX, panY + deltaY);
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            if (!moved) SolitudeModeration.openSkinChat(minecraft, player);
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int size = (int) Math.round(size());
            int x = (int) Math.round(getX() + (getWidth() - size) / 2.0 + panX);
            int y = (int) Math.round(getY() + (getHeight() - size) / 2.0 + panY);
            if (styledControls()) GlassUi.get(graphics).card(graphics,this,false);
            else graphics.fill(getX(), getY(), getRight(), getBottom(), faded(0x242424));
            graphics.enableScissor(getX(), getY(), getRight(), getBottom());
            graphics.blit(RenderPipelines.GUI_TEXTURED, skin().body().texturePath(), x, y, 0, 0,
                    size, size, 64, 64, 64, 64, faded(0xFFFFFF));
            graphics.disableScissor();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
