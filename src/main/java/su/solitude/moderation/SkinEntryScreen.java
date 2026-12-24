package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.ClientAsset;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

final class SkinEntryScreen extends ModerationSettingsScreen {
    private final String key;
    private final SkinLibrary.Entry entry;
    private SkinLibrary.Part part;
    private String reason;
    private Identifier preview;
    private int center;

    SkinEntryScreen(Screen parent, ModerationConfig draft, String key, SkinLibrary.Entry entry) {
        super(parent, draft, Component.literal("Отметка скина · " + entry.name()));
        this.key = key;
        this.entry = entry;
        this.part = entry.part();
        this.reason = entry.reason();
    }

    @Override
    protected void initSettings() {
        int w = Math.min(396, width - 16), x = (width - w) / 2;
        int modelWidth = w / 3;
        if (preview == null) preview = SkinLibrary.preview(minecraft, entry, 32);
        if (preview != null) {
            var skin = PlayerSkin.insecure(new ClientAsset.ResourceTexture(preview, preview), null, null,
                    entry.slim() ? PlayerModelType.SLIM : PlayerModelType.WIDE);
            var model = addRenderableWidget(new PlayerSkinWidget(modelWidth, height - 69, minecraft.getEntityModels(), () -> skin));
            model.setPosition(x, 28);
        }
        x += modelWidth + 4;
        w -= modelWidth + 4;
        center = x + w / 2;
        addRenderableWidget(CycleButton.<SkinLibrary.Part>builder(value -> Component.literal(value.label), part)
                .withValues(SkinLibrary.Part.values()).create(x, 42, w, 20, Component.literal("Часть скина"),
                        (button, value) -> part = value));
        var field = addTextInput(new EditBox(font, x, 80, w, 20, Component.literal("Причина")));
        field.setMaxLength(80);
        field.setHint(inputHint("Например: символ на спине"));
        field.setValue(reason);
        field.setResponder(value -> reason = value);
        var current = draft.skins.get(key);
        boolean black = current != null && current.blocked();
        addRenderableWidget(Button.builder(Component.literal(black ? "Применить изменения" : "В чёрный список"),
                button -> apply(entry.decision(true, part, reason))).bounds(x, 106, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("В белый список"), button -> apply(entry.decision(false, part, reason)))
                .bounds(x, 132, w, 20).build()).active = current == null || black;
        addRenderableWidget(Button.builder(Component.literal("Убрать из списка"), button -> apply(null))
                .bounds(x, 158, w, 20).build()).active = current != null;
        addRenderableWidget(Button.builder(Component.literal("Отмена"), button -> onClose())
                .bounds(width / 2 - 50, height - 26, 100, 20).build());
    }

    private void apply(SkinLibrary.Entry value) {
        draft.skins.set(key, value);
        changed();
        onClose();
    }

    @Override
    protected boolean dimPlayerSkinPreview() {
        return false;
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        var current = draft.skins.get(key);
        if (current == null) graphics.centeredText(font, "Добавление в чёрный список", center, 28, faded(0xFF8888));
        else if (current.blocked()) graphics.centeredText(font, "Чёрный список", center, 28, faded(0xFF8888));
        else graphics.centeredText(font, "Белый список", center, 28, faded(0x83EA98));
        graphics.centeredText(font, "Что нарушает правила?", center, 67, faded(0xDDDDDD));
        if (preview == null) graphics.centeredText(font, "Нет снимка", (width - Math.min(396, width - 16)) / 2 + 48, 98, faded(0xBBBBBB));
    }

    @Override
    public void removed() {
        if (preview != null) minecraft.getTextureManager().release(preview);
        preview = null;
        super.removed();
    }
}
