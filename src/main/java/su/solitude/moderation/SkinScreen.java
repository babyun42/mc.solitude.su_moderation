package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class SkinScreen extends ModerationSettingsScreen {
    private enum Mode { ONLINE, WHITE, BLACK }
    private static final int CARD_WIDTH = 106;
    private static final int CARD_HEIGHT = 85;
    private static final int GAP = 4;
    private static final Comparator<PlayerInfo> BY_NAME = Comparator.comparing(info -> info.getProfile().name(),
            String.CASE_INSENSITIVE_ORDER);

    private final BrowseState view;
    private final Mode mode;
    private final List<SkinCard> gallery = new ArrayList<>();
    private List<PlayerInfo> players = List.of();
    private List<String> saved = List.of();
    private Button previous;
    private Button next;
    private int pages;
    private int gridTop, formWidth, searchY;

    SkinScreen(Screen parent, ModerationConfig draft, BrowseState view) {
        this(parent, draft, view, Mode.ONLINE);
    }

    private SkinScreen(Screen parent, ModerationConfig draft, BrowseState view, Mode mode) {
        super(parent, draft, Component.literal(switch (mode) {
            case ONLINE -> "Мод скинов · Проверка скинов";
            case WHITE -> "Белый список · Разрешённые скины";
            case BLACK -> "Чёрный список · Запрещённые скины";
        }));
        this.view = view;
        this.mode = mode;
    }

    @Override
    protected void initSettings() {
        boolean winter = theme().dungeons();
        int columns = Math.clamp((width - 16 + GAP) / (CARD_WIDTH + GAP), 1, 8);
        int galleryWidth = columns * (CARD_WIDTH + GAP) - GAP;
        formWidth = Math.min(winter ? Math.max(414,galleryWidth) : 414, width - (winter ? 32 : 16));
        searchY = winter ? 35 + Math.clamp(height/4-10,46,Math.min(96,formWidth/4)) + 11 : 28;
        gridTop = searchY + (winter ? 30 : 25);
        int left = (width - formWidth) / 2;
        int fieldWidth = formWidth;
        if (mode == Mode.ONLINE) {
            fieldWidth -= 247;
            int x = left + fieldWidth + 4;
            addRenderableWidget(Button.builder(Component.literal("Белый список"), button -> openList(Mode.WHITE))
                    .bounds(x, searchY, 79, 20).build()).setTooltip(tip(
                            "Разрешённые текстуры. С включённым обучением мод учитывает и близкие варианты."));
            addRenderableWidget(Button.builder(Component.literal("Чёрный список"), button -> openList(Mode.BLACK))
                    .bounds(x + 82, searchY, 83, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Оповещения"), button -> minecraft.gui.setScreen(new SkinAlertsScreen(this, draft)))
                    .bounds(x + 168, searchY, 75, 20).build());
        }
        Component label = Component.literal("Начало ника");
        EditBox nameField = addTextInput(new EditBox(font, left, searchY, fieldWidth, 20, label));
        nameField.setHint(inputHint(fieldWidth < 74 ? "Ник" : label.getString()));
        nameField.setMaxLength(16);
        nameField.setValue(view.query);
        nameField.setResponder(value -> {
            if (value.equals(view.query)) return;
            view.query = value;
            view.searchPage = 0;
            updatePage();
        });

        releasePreviews();
        gallery.clear();
        int rows = Math.clamp((height - gridTop - 31) / ((winter ? 70 : CARD_HEIGHT) + GAP), 1, 4);
        int galleryLeft = (width - galleryWidth) / 2;
        int cardHeight = Math.clamp((height - gridTop - 34 - (rows-1)*GAP)/rows, 38, CARD_HEIGHT);
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                gallery.add(new SkinCard(galleryLeft + column * (CARD_WIDTH + GAP), gridTop + row * (cardHeight + GAP), cardHeight));
            }
        }

        previous = addRenderableWidget(Button.builder(Component.literal("‹"), button -> changePage(-1))
                .bounds(width / 2 - 107, height - 26, 22, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal("›"), button -> changePage(1))
                .bounds(width / 2 + 23, height - 26, 22, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(width / 2 + 49, height - 26, 58, 20).build());
        if (mode == Mode.ONLINE) players = onlinePlayers();
        else saved = draft.skins.keys(mode == Mode.BLACK);
        updatePage();
    }

    private void openList(Mode list) {
        minecraft.gui.setScreen(new SkinScreen(this, draft, new BrowseState(), list));
    }

    private void releasePreviews() {
        for (SkinCard card : gallery) card.release();
    }

    @Override
    public void removed() {
        releasePreviews();
        super.removed();
    }

    static ClientPacketListener connection(Minecraft client) {
        return SolitudeModeration.enabled() && client.level != null && client.getCurrentServer() != null ? client.getConnection() : null;
    }

    static PlayerSkin skinFor(Minecraft client, PlayerInfo player) {
        var entity = client.level == null ? null : client.level.getPlayerByUUID(player.getProfile().id());
        if (entity instanceof AbstractClientPlayer visiblePlayer) {
            PlayerSkin skin = visiblePlayer.getSkin();
            if (SkinWatch.textureKey(skin) != null) return skin;
        }
        return player.getSkin();
    }

    static void openModerationChat(Minecraft client, PlayerInfo player) {
        var connection = connection(client);
        String nick = player.getProfile().name();
        if (connection == null || connection.getPlayerInfo(player.getProfile().id()) != player
                || !SolitudeModeration.validUsername(nick)) return;
        SolitudeModeration.openModerationChat(client, nick);
    }

    static void mark(Minecraft client, ModerationSettingsScreen parent, PlayerInfo player, String id, boolean blocked) {
        var connection = connection(client);
        if (id == null || connection == null || connection.getPlayerInfo(player.getProfile().id()) != player) return;
        PlayerSkin skin = skinFor(client, player);
        if (!id.equals(SkinWatch.textureKey(skin))) return;
        int[] pixels = SkinWatch.pixels(client, skin.body().texturePath());
        if (pixels == null) return;
        var entry = SkinLibrary.capture(player.getProfile().name(), skin, pixels);
        if (blocked) {
            var old = parent.draft.skins.get(id);
            if (old != null && old.blocked()) entry = entry.decision(true, old.part(), old.reason());
            client.gui.setScreen(new SkinEntryScreen(parent, parent.draft, id, entry));
        } else {
            parent.draft.skins.set(id, entry);
            parent.changed();
            parent.autosave(true);
        }
    }

    @Override
    public void tick() {
        if (mode != Mode.ONLINE) return;
        List<PlayerInfo> online = onlinePlayers();
        if (!players.equals(online)) {
            players = online;
            updatePage();
        }
    }

    private List<PlayerInfo> onlinePlayers() {
        var connection = connection(minecraft);
        return connection == null ? List.of() : connection.getOnlinePlayers().stream()
                .filter(info -> SolitudeModeration.validUsername(info.getProfile().name()) && !draft.isStaff(info.getProfile().name()))
                .sorted(BY_NAME).toList();
    }

    private void updatePage() {
        String prefix = view.query.strip().toLowerCase(Locale.ROOT);
        List<PlayerInfo> matches = prefix.isEmpty() ? players : players.stream()
                .filter(info -> info.getProfile().name().toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        List<String> entries = prefix.isEmpty() ? saved : saved.stream()
                .filter(key -> draft.skins.get(key).name().toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        int pageSize = gallery.size();
        pages = Math.max(1, Math.ceilDiv(mode == Mode.ONLINE ? matches.size() : entries.size(), pageSize));
        int page = Math.clamp(view.page(), 0, pages - 1);
        view.setPage(page);
        int start = page * pageSize;
        for (int i = 0; i < pageSize; i++) {
            if (mode == Mode.ONLINE) gallery.get(i).bind(start + i < matches.size() ? matches.get(start + i) : null);
            else gallery.get(i).bindSaved(start + i < entries.size() ? entries.get(start + i) : null, i);
        }
        previous.visible = next.visible = pages > 1;
        previous.active = page > 0;
        next.active = page + 1 < pages;
    }

    private void changePage(int direction) {
        view.setPage(view.page() + direction);
        updatePage();
    }

    @Override
    protected boolean scrollSettings(double x, double y, double horizontal, double vertical) {
        if (pages <= 1 || vertical == 0) return super.scrollSettings(x, y, horizontal, vertical);
        changePage(vertical > 0 ? -1 : 1);
        return true;
    }

    @Override protected void dungeonsHeader(GuiGraphicsExtractor g, float alpha) {
        DungeonsUi.masthead(g,28,true,alpha);
        int w = formWidth+8, x = (width-w)/2, h = searchY-46;
        DungeonsUi.banner(g,x,35,w,h,alpha);
        int size = Math.min(22,h/3), top = 35+(h-size-16)/2;
        String heading = switch (mode) {
            case ONLINE -> "Скины";
            case WHITE -> "Белый список";
            case BLACK -> "Чёрный список";
        };
        String caption = switch (mode) {
            case ONLINE -> "Проверка скинов игроков онлайн";
            case WHITE -> "Разрешённые скины";
            case BLACK -> "Запрещённые скины";
        };
        DungeonsUi.heading(g,heading,x+w/22,top,w/2,size,false,alpha);
        g.text(font,caption,x+w/22,top+size+7,net.minecraft.util.ARGB.multiplyAlpha(0xFFE0E1E6,alpha),false);
    }

    @Override protected void dungeonsContent(GuiGraphicsExtractor g, DungeonsUi ui, float alpha) {
        ui.panel(g,(width-formWidth)/2-4,searchY-4,formWidth+8,28,alpha);
    }

    @Override protected void drawTitle(GuiGraphicsExtractor g) {
        if (!theme().dungeons()) super.drawTitle(g);
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        String status = null;
        if (mode != Mode.ONLINE) {
            if (saved.isEmpty()) status = "Список пуст. Добавьте скин через «Осмотреть».";
            else if (!gallery.getFirst().visible) status = "Скин не найден.";
        } else if (!SolitudeModeration.enabled()) status = "Мод выключен.";
        else if (connection(minecraft) == null) status = "Подключитесь к серверу для просмотра скинов.";
        else if (players.isEmpty()) status = "Нет игроков онлайн.";
        else if (!gallery.getFirst().visible) status = "Игрок не найден.";
        if (status != null) graphics.centeredText(font, status, width / 2, gridTop + 4, faded(0xD0D0D0));
        if (pages > 1) graphics.centeredText(font, (view.page() + 1) + " / " + pages, width / 2 - 31, height - 20, faded(0xD0D0D0));
    }

    static final class BrowseState {
        private String query = "";
        private int galleryPage;
        private int searchPage;

        private int page() {
            return query.isBlank() ? galleryPage : searchPage;
        }

        private void setPage(int page) {
            if (query.isBlank()) galleryPage = page;
            else searchPage = page;
        }
    }

    private final class SkinCard extends AbstractButton {
        private final Button inspect;
        private final Button allow, block;
        private String displayedId;
        private PlayerInfo player;
        private java.util.concurrent.CompletableFuture<?> skinLoad;
        private String warning;
        private String savedKey;
        private Identifier preview;

        SkinCard(int x, int y, int height) {
            super(x, y, CARD_WIDTH, height - 19, Component.empty());
            // Handle clicks before the card, but draw the actions on top of it.
            allow = action("В белый", "Добавить в белый список", 0, false);
            block = action("В чёрный", "Добавить в чёрный список или изменить причину", 1, true);
            addRenderableWidget(this);
            addRenderableOnly(allow);
            addRenderableOnly(block);
            inspect = addRenderableWidget(Button.builder(Component.literal(mode == Mode.ONLINE ? "Осмотреть" : "Изменить"),
                    button -> inspect()).bounds(x + 5, y + height - 18, CARD_WIDTH - 10, 18).build());
        }

        private Button action(String label, String hint, int row, boolean blocked) {
            int h = Math.min(20, (getHeight() - 17) / 2);
            int top = getY() + 14 + (getHeight() - 16 - 2 * h) / 2;
            var button = addWidget(Button.builder(Component.literal(label), b -> {
                if (player != null && warning != null) mark(minecraft, SkinScreen.this, player, displayedId, blocked);
            }).bounds(getRight() - 66, top + row * (h + 2), 63, h).build());
            button.setTooltip(tip(hint));
            button.visible = false;
            return button;
        }

        private void inspect() {
            if (savedKey != null) {
                minecraft.gui.setScreen(new SkinEntryScreen(SkinScreen.this, draft, savedKey, draft.skins.get(savedKey)));
            } else if (player != null && connection(minecraft) != null) {
                minecraft.gui.setScreen(new SkinInspectorScreen(SkinScreen.this, draft, player));
            }
        }

        void release() {
            if (preview != null) minecraft.getTextureManager().release(preview);
            preview = null;
        }

        void bindSaved(String key, int slot) {
            visible = active = inspect.visible = inspect.active = key != null;
            if (java.util.Objects.equals(savedKey, key)) return;
            release();
            savedKey = key;
            if (key == null) return;
            var entry = draft.skins.get(key);
            setMessage(Component.literal(entry.name()));
            setTooltip(tip(entry.description() + "\n" + key));
            preview = SkinLibrary.preview(minecraft, entry, slot);
        }

        void bind(PlayerInfo player) {
            if (this.player != player) skinLoad = null;
            this.player = player;
            allow.visible = block.visible = false;
            displayedId = null;
            visible = active = inspect.visible = inspect.active = player != null;
            if (player != null) setMessage(Component.literal(player.getProfile().name()));
        }

        @Override
        public boolean isMouseOver(double x, double y) {
            return super.isMouseOver(x, y) && !allow.isMouseOver(x, y) && !block.isMouseOver(x, y);
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (savedKey != null || !SolitudeModeration.inGame()) inspect();
            else if (player != null) {
                if (input instanceof MouseButtonEvent mouse && mouse.y() < getY() + 14) openModerationChat(minecraft, player);
                else SolitudeModeration.openSkinChat(minecraft, player);
            }
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int color = faded(0xFFFFFF);
            PlayerSkin skin = player == null ? null : skinFor(minecraft, player);
            String reason = skin == null ? null : SolitudeModeration.skinWarning(skin, draft);
            displayedId = reason == null ? null : SkinWatch.textureKey(skin);
            allow.visible = block.visible = displayedId != null;
            if (skin != null && !java.util.Objects.equals(reason, warning)) {
                warning = reason;
                setTooltip(reason == null ? null : tip("Проверьте скин: " + reason));
            }
            if (styledControls()) GlassUi.get(graphics).card(graphics,this,reason != null || mode == Mode.BLACK);
            else graphics.fill(getX(), getY(), getRight(), getBottom(), faded(isHoveredOrFocused() ? 0x383838 : 0x202020));
            int center = getX() + getWidth() / 2;
            if (styledControls()) GlassUi.get(graphics).cardTitle(graphics,this,color);
            else graphics.centeredText(font, getMessage(), center, getY() + 4, color);
            if (!styledControls() && (reason != null || mode == Mode.BLACK)) {
                graphics.outline(getX() - 1, getY() - 1, getWidth() + 2, inspect.getBottom() - getY() + 2, faded(0xFF3535));
                graphics.outline(getX() - 2, getY() - 2, getWidth() + 4, inspect.getBottom() - getY() + 4, faded(0xFF3535));
            }
            var loader = GlassUi.loader(graphics);
            if (theme().loadingIndicatorEnabled() && loader != null && player != null && SkinWatch.textureKey(skin) == null) {
                if (skinLoad == null) skinLoad = minecraft.getSkinManager().get(player.getProfile());
                if (!skinLoad.isDone()) {
                    loader.indicator(graphics,center,getY()+(getHeight()+13)*.5f,Math.min(24,getHeight()-15),(color>>>24)/255f);
                    return;
                }
            }
            if (skin == null && preview == null) {
                graphics.centeredText(font, "Нет снимка", center, getY() + 21, faded(0xBBBBBB));
                return;
            }
            float scale = (getHeight() - 15) / 32f;
            graphics.pose().pushMatrix();
            graphics.pose().translate(allow.visible ? getX() + 20 : center, getY() + 14).scale(scale);
            if (skin != null) drawFront(graphics, skin.body().texturePath(), skin.model() == PlayerModelType.SLIM, color);
            else drawFront(graphics, preview, draft.skins.get(savedKey).slim(), color);
            graphics.pose().popMatrix();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private static void drawFront(GuiGraphicsExtractor graphics, Identifier texture, boolean slim, int color) {
        int arm = slim ? 3 : 4;
        part(graphics, texture, -4, 0, 8, 8, 40, 8, 8, 8, color);
        part(graphics, texture, -4, 8, 20, 20, 20, 36, 8, 12, color);
        part(graphics, texture, -4 - arm, 8, 44, 20, 44, 36, arm, 12, color);
        part(graphics, texture, 4, 8, 36, 52, 52, 52, arm, 12, color);
        part(graphics, texture, -4, 20, 4, 20, 4, 36, 4, 12, color);
        part(graphics, texture, 0, 20, 20, 52, 4, 52, 4, 12, color);
    }

    private static void part(GuiGraphicsExtractor graphics, Identifier texture, int x, int y,
                             int u, int v, int overlayU, int overlayV, int width, int height, int color) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, 64, 64, color);
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, overlayU, overlayV, width, height, 64, 64, color);
    }
}
