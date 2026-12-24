package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The live directory may change while the moderator is typing in the manual list. */
final class StaffScreen extends DictionaryScreen {
    private static final int TOP = 26;
    private int left, w, rows, page;
    private Button previous, next, refresh;

    StaffScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Персонал"), "", draft.staffNames(), draft::setStaffNames);
    }

    // As in the search results, a live voice or AFK list can cover the grid and its controls.
    @Override protected boolean showHudPreview() { return false; }

    @Override protected void initSettings() {
        w = Math.min(380, width-24);
        left = (width-w)/2;
        rows = Math.clamp((height-170)/13, 2, 7);
        previous = addRenderableWidget(Button.builder(Component.literal("‹"), b -> page--)
                .bounds(left+w-153,TOP,24,20).build());
        next = addRenderableWidget(Button.builder(Component.literal("›"), b -> page++)
                .bounds(left+w-96,TOP,24,20).build());
        previous.visible = next.visible = false;
        refresh = addRenderableWidget(Button.builder(Component.literal("Обновить"), b -> SolitudeModeration.refreshStaff())
                .bounds(left+w-67,TOP,67,20).build());
        refresh.setTooltip(tip("Загрузить ники из /mod list. Для этого нужны права модератора в игровом режиме."));
        addEditor(w, TOP+59+rows*13);
        addDoneButton();
    }

    @Override protected void extractSettings(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        var names = StaffRoster.names();
        int widest = names.stream().mapToInt(font::width).max().orElse(0);
        int columns = Math.max(1, w/Math.max(90, widest+8));
        int size = rows*columns, pages = Math.max(1, Math.ceilDiv(names.size(), size));
        page = Math.clamp(page, 0, pages-1);
        previous.visible = next.visible = pages > 1;
        previous.active = page > 0;
        next.active = page+1 < pages;
        refresh.active = SolitudeModeration.canRefreshStaff();
        g.text(font, "/mod list · " + names.size(), left, TOP+6, faded(0x75D9FF), false);
        if (pages > 1) g.centeredText(font, (page+1)+"/"+pages, left+w-112, TOP+6, faded(0xFFFFFF));
        for (int i=0; i<size && page*size+i<names.size(); i++) {
            g.text(font,names.get(page*size+i),left+i%columns*w/columns,TOP+27+i/columns*13,faded(0xFFFFFF),false);
        }
        int split = TOP + 29 + rows*13;
        String state = SolitudeModeration.staffStatus();
        if (!state.isEmpty()) status(g, state, names.isEmpty() ? TOP+25+rows*6 : split, 0xD0D0D0, SolitudeModeration.loadingStaff());
        g.text(font,"Свои ники · через пробел или с новой строки",left,split+16,faded(0x75D9FF),false);
    }
}
