package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Visual snapshots only. A fading row never counts as a current detection. */
final class HudRows<T> {
    private static final long DURATION = 210_000_000L;
    private static final long AVATAR_INTRO = 520_000_000L;
    private final Function<T, UUID> key;
    private List<Row<T>> rows = List.of();
    private long lastFrame;

    HudRows(Function<T, UUID> key) { this.key = key; }

    void clear() {
        rows = List.of();
        lastFrame = 0;
    }

    static final class Row<T> {
        final UUID id;
        T item;
        boolean present = true;
        private float phase;
        private float avatarProgress;

        Row(UUID id, T item, float phase) {
            this.id = id;
            this.item = item;
            this.phase = phase;
            avatarProgress = phase;
        }

        private float progress() { return phase * phase * (3 - 2 * phase); }
        int height() { return Math.round(HudPanel.ROW_HEIGHT * Math.min(1, progress() * 1.35f)); }
        float alpha() { return Math.clamp((progress() - .28f) / .72f, 0, 1); }
        int shift() { return Math.round(6 * (1 - alpha())); }
        boolean clickable() { return present && alpha() >= .5f; }
        void drawAvatar(GuiGraphicsExtractor graphics, int x, int y) {
            var material = GlassUi.material(graphics);
            float opacity = alpha();
            if (material != null && avatarProgress < 1) {
                float reveal = Math.clamp((avatarProgress-.8f)*5,0,1);
                material.morph(graphics,x+4,y+4,10,1+avatarProgress*2,avatarProgress*.16f,opacity*(1-reveal));
                opacity *= reveal;
            }
            if (opacity > 0) HudPanel.drawFace(graphics,id,x,y,opacity);
        }
    }

    List<Row<T>> update(GuiGraphicsExtractor graphics, List<T> live, boolean preview, long now) {
        var ui = GlassUi.get(graphics);
        boolean animate = ui != null ? ui.motion() : HudPanel.classicTheme().motion();
        boolean morph = animate && GlassUi.material(graphics) != null;
        if (!animate || lastFrame != 0 && now - lastFrame > 1_000_000_000L) clear();
        float step = lastFrame == 0 ? 0 : Math.clamp((now - lastFrame) / (float)DURATION, 0, 1);
        float avatarStep = lastFrame == 0 ? 0 : Math.clamp((now-lastFrame)/(float)AVATAR_INTRO,0,1);
        float initial = !animate || preview && lastFrame == 0 ? 1 : 0;
        lastFrame = now;
        if (live.isEmpty() && rows.isEmpty()) return rows;

        // Keep the live sort order. Reuse an exiting player's slot if their voice resumes.
        var next = new ArrayList<Row<T>>(live.size());
        for (var item : live) {
            UUID id = key.apply(item);
            Row<T> row = null;
            for (var old : rows) if (old.id.equals(id)) { row = old; break; }
            if (row == null) {
                row = new Row<>(id, item, initial);
                if (!morph) row.avatarProgress = 1;
            }
            else {
                row.phase = Math.min(1, row.phase + step);
                row.avatarProgress = morph ? Math.min(1,row.avatarProgress+avatarStep) : 1;
                row.item = item;
                row.present = true;
            }
            next.add(row);
        }
        for (int i = 0; i < rows.size(); i++) {
            var old = rows.get(i);
            if (next.contains(old)) continue;
            old.present = false;
            old.phase -= step;
            if (old.phase > 0) next.add(Math.min(i, next.size()), old);
        }
        rows = next;
        return rows;
    }

    int height() {
        int height = 0;
        for (var row : rows) height += row.height();
        return height;
    }

    float opacity(boolean preview) {
        if (preview) return 1;
        float opacity = 0;
        for (var row : rows) opacity = Math.max(opacity, row.progress());
        return opacity;
    }
}
