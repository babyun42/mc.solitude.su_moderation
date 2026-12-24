package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Fixed widgets keep keyboard focus and the caret while the results change. */
abstract class SearchListScreen<T> extends ModerationSettingsScreen {
    protected int left, w;
    private int first;
    private String query = "";
    private List<T> entries, matches;
    private final List<Button> rows = new ArrayList<>(), previews = new ArrayList<>();
    private Button previous, next;

    SearchListScreen(Screen parent, ModerationConfig draft, String title) {
        super(parent, draft, Component.literal(title));
    }

    protected abstract List<T> entries();
    protected abstract void header();
    protected abstract String label(T item);
    protected abstract String hint(T item);
    protected abstract String status();
    protected abstract void select(T item);
    protected boolean canPreview() { return false; }
    protected void preview(T item) {}
    @Override protected boolean showHudPreview() { return false; }

    @Override protected void initSettings() {
        w = Math.min(420, width - 16);
        left = (width - w) / 2;
        entries = entries();
        rows.clear();
        previews.clear();
        header();
        var search = addTextInput(new EditBox(font, left, 48, w, 20, Component.literal("Поиск")));
        search.setMaxLength(160);
        search.setHint(inputHint("Поиск…"));
        search.setValue(query);
        search.setResponder(text -> { query = text; first = 0; filter(); });
        for (int i = 0; i < Math.max(1, (height - 118) / 22); i++) {
            int row = i, y = 72 + 22 * i;
            rows.add(button("", left, y, canPreview() ? w - 84 : w, () -> select(matches.get(first + row))));
            if (canPreview()) previews.add(button("Слушать", left + w - 80, y, 80, () -> preview(matches.get(first + row))));
        }
        previous = button("<", left, height - 26, 34, () -> scroll(-rows.size()));
        next = button(">", left + 135, height - 26, 34, () -> scroll(rows.size()));
        button("Готово", left + w - 100, height - 26, 100, this::onClose);
        filter();
    }

    protected final Button button(String text, int x, int y, int width, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(text), b -> click.run()).bounds(x, y, width, 20).build());
    }

    private void filter() {
        String key = query.strip().toLowerCase(Locale.ROOT);
        matches = key.isEmpty() ? entries : entries.stream().filter(e -> hint(e).toLowerCase(Locale.ROOT).contains(key)).toList();
        scroll(0);
    }

    protected final void scroll(int delta) {
        first = Math.clamp(first + delta, 0, Math.max(0, matches.size() - rows.size()));
        previous.active = first > 0;
        next.active = first + rows.size() < matches.size();
        for (int i = 0; i < rows.size(); i++) {
            Button row = rows.get(i);
            row.visible = first + i < matches.size();
            if (canPreview()) previews.get(i).visible = row.visible;
            if (!row.visible) continue;
            T item = matches.get(first + i);
            row.setMessage(Component.literal(label(item)));
            row.setTooltip(tip(hint(item)));
        }
    }

    @Override protected boolean scrollSettings(double x, double y, double horizontal, double vertical) {
        scroll(-(int) Math.signum(vertical));
        return true;
    }

    @Override protected void extractSettings(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        String count = matches.isEmpty() ? "Нет совпадений" : (first + 1) + "–" + Math.min(matches.size(), first + rows.size()) + "/" + matches.size();
        graphics.centeredText(font, count, left + 84, height - 20, faded(0xFFFFFF));
        graphics.centeredText(font, font.plainSubstrByWidth(status(), w), width / 2, height - 41, faded(0x75D9FF));
    }
}
