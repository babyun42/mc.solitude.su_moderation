package su.solitude.moderation;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** One option in an exclusive group. Commit only when the pointer is released. */
final class ThemeSwitch extends Button.Plain {
    final boolean selected, compact;
    private final Runnable back;
    private double pressX;
    private boolean dragging;
    private float position;

    ThemeSwitch(String title, int x, int y, int width, boolean compact, boolean selected,
                ThemeSwitch previous, Runnable choose, Runnable back) {
        this(title,x,y,width,20,compact,selected,previous,choose,back);
    }

    ThemeSwitch(String title, int x, int y, int width, int height, boolean compact, boolean selected,
                ThemeSwitch previous, Runnable choose, Runnable back) {
        super(x, y, width, height, Component.literal(title), b -> { if (!selected) choose.run(); }, DEFAULT_NARRATION);
        this.compact = compact;
        this.selected = selected;
        this.back = back;
        position = previous != null && previous.compact == compact ? previous.position : selected ? 1 : 0;
    }

    float position(float ease) {
        if (!dragging) position += ((selected ? 1 : 0) - position) * ease;
        return position;
    }

    @Override public void onClick(MouseButtonEvent event, boolean doubleClick) {
        pressX = event.x();
        dragging = false;
    }

    @Override protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        double dx = event.x() - pressX;
        if (!dragging && Math.abs(dx) < 2) return;
        dragging = true;
        position = (float)Math.clamp((selected ? 1 : 0) + dx / (compact ? 7 : 11), 0, 1);
    }

    @Override public void onRelease(MouseButtonEvent event) {
        onDrag(event, 0, 0);
        boolean inside = event.y() >= getY() && event.y() < getBottom();
        boolean choose = dragging ? position >= .5f : isMouseOver(event.x(), event.y());
        boolean restore = dragging && selected && !choose;
        dragging = false;
        if (!inside) return;
        if (restore) back.run();
        else if (choose) onPress(event);
    }

    @Override protected MutableComponent createNarrationMessage() {
        return super.createNarrationMessage().append(selected ? ", выбрано" : ", не выбрано");
    }
}
