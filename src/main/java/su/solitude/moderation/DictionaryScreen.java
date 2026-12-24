package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

class DictionaryScreen extends ModerationSettingsScreen {
    private final Consumer<String> onSave;
    private final String hint;
    private String text;

    DictionaryScreen(Screen parent, ModerationConfig draft, Component title, String hint, String value, Consumer<String> onSave) {
        super(parent, draft, title);
        this.onSave = onSave;
        this.hint = hint;
        text = value;
    }

    @Override
    protected void initSettings() {
        int formWidth = Math.min(440, width - 16);
        addEditor(formWidth, theme().dungeons() ? 43 : 36);
        addDoneButton();
    }

    protected final void addEditor(int formWidth, int top) {
        int left = (width - formWidth) / 2;
        MultiLineEditBox editor = MultiLineEditBox.builder().setX(left).setY(top).setTextShadow(!styledControls())
                .setTextColor(styledControls() ? 0xFFFFFFFF : 0xFFE0E0E0)
                .build(font, formWidth, Math.max(22, height - top - 36), title);
        editor.setCharacterLimit(ModerationConfig.MAX_DICTIONARY_LENGTH);
        editor.setValue(text);
        editor.setValueListener(value -> {
            text = value;
            onSave.accept(value);
            changed();
        });
        addTextInput(editor);
    }

    @Override
    protected void extractSettings(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.centeredText(font, hint, width / 2, theme().dungeons() ? 30 : 22, faded(0xD0D0D0));
    }
}
