package su.solitude.moderation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.EnumMap;
import java.util.function.Consumer;

final class ThemeScreen extends ModerationSettingsScreen {
    private static final String[] VALUES = {"Плотность", "Размытие", "Преломление", "Скругление", "Притяжение"};
    private int x, y, w, half, savedY;
    private UiTheme sample;
    private final EnumMap<UiTheme.Style,UiTheme> previews = new EnumMap<>(UiTheme.Style.class);
    private final EnumMap<UiTheme.Style,ThemeSwitch> switches = new EnumMap<>(UiTheme.Style.class);
    private UiTheme previousTheme, previousStyle;
    private String name, tint, accent;
    private int[] values;
    private int backgroundOpacity;
    private boolean loadingIndicator, motion, confirmRemoval;
    private Button save;
    private String error;

    ThemeScreen(Screen parent, ModerationConfig draft) {
        super(parent, draft, Component.literal("Темы"));
    }

    @Override UiTheme theme() { return sample != null ? sample : super.theme(); }

    @Override protected void initSettings() {
        w = Math.min(theme().material() ? 420 : 318, width - 18);
        x = (width - w) / 2;
        y = Math.max(theme().material() ? 34 : 41, (height - (theme().material() ? 240 : 180)) / 2);
        savedY = y + (theme().material() ? 112 : 85);
        half = (w-6)/2;
        if (sample != null) editor();
        else library();
    }

    private Button button(String text, int left, int top, int width, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(left,top,width,20).build());
    }

    private String choiceLabel(UiTheme preset) {
        if (sample == null) return preset.name();
        return switch (preset.style()) {
            case MATERIAL -> "M3";
            case DUNGEONS -> "D2";
            case GLASS -> "Стекло";
            case CLASSIC -> "Класс.";
        };
    }

    private void choice(UiTheme preset, int left, int top, int width) {
        choice(preset,left,top,width,20);
    }

    private void choice(UiTheme preset, int left, int top, int width, int height) {
        boolean editing = sample != null;
        boolean selected = editing ? sample.style() == preset.style() : theme() == preset;
        String title = choiceLabel(preset);
        Runnable choose = () -> { if (editing) switchStyle(preset); else select(preset); };
        if (!styledControls()) {
            switches.clear();
            addRenderableWidget(Button.builder(Component.literal(title), b -> choose.run())
                    .bounds(left,top,width,height).build()).active = !selected;
            return;
        }
        var control = addRenderableWidget(new ThemeSwitch(title,left,top,width,height,editing,selected,
                switches.get(preset.style()),choose,() -> {
                    if (editing && previousStyle != null) switchStyle(previousStyle);
                    if (!editing && previousTheme != null) select(previousTheme);
                }));
        switches.put(preset.style(), control);
    }

    private void library() {
        int choiceHeight = theme().material() ? 38 : 20;
        int choiceGap = theme().material() ? 8 : 5;
        choice(UiTheme.GLASS, x, y + 14, half, choiceHeight);
        choice(UiTheme.CLASSIC, x + half + 6, y + 14, half, choiceHeight);
        choice(UiTheme.MATERIAL, x, y + 14 + choiceHeight + choiceGap, half, choiceHeight);
        choice(UiTheme.DUNGEONS, x + half + 6, y + 14 + choiceHeight + choiceGap, half, choiceHeight);
        var all = draft.themes.all();
        int count = all.size() - UiTheme.PRESETS.size();
        int index = all.indexOf(theme()) - UiTheme.PRESETS.size();
        button("‹",x,savedY,26,() -> select(all.get(UiTheme.PRESETS.size() + Math.floorMod(index < 0 ? -1 : index-1,count)))).active = count>0;
        String title = index < 0 ? count == 0 ? "Нет сохранённых тем" : "Выбрать свою тему" : theme().name() + "   ·   " + (index+1) + "/" + count;
        button(title,x+31,savedY,w-62,() -> {
            if (index < 0) select(all.get(UiTheme.PRESETS.size()));
            else edit(false);
        }).active = count>0;
        button("›",x+w-26,savedY,26,() -> select(all.get(UiTheme.PRESETS.size() + (Math.max(-1,index)+1)%count))).active = count>0;
        button("+ Создать тему", x,savedY+26,half,() -> edit(true)).setTooltip(tip(
                "Создать копию выбранной темы. Стиль можно поменять в редакторе."));
        button("Изменить",x+half+6,savedY+26,half,() -> edit(false)).active = index >= 0;
        if (confirmRemoval) {
            button("Удалить",x,savedY+72,half,() -> { draft.themes.delete(); select(draft.themes.current()); });
            button("Отмена",x+half+6,savedY+72,half,() -> { confirmRemoval = false; rebuildWidgets(); });
        } else {
            button("Удалить тему",x,savedY+72,half,() -> { confirmRemoval = true; rebuildWidgets(); }).active = index>=0;
            button("Готово",x+half+6,savedY+72,half,this::onClose);
        }
    }

    private void select(UiTheme theme) {
        if (draft.themes.current() != theme) previousTheme = draft.themes.current();
        if (previousTheme != null && !draft.themes.all().contains(previousTheme)) previousTheme = null;
        draft.themes.select(theme);
        confirmRemoval = false;
        sample = null;
        changed();
        rebuildWidgets();
    }

    private void edit(boolean duplicate) {
        UiTheme source = theme();
        previews.clear();
        previousStyle = null;
        int suffix = 1;
        var existing = draft.themes.all().stream().map(UiTheme::name).toList();
        while (existing.contains("Моя тема " + suffix)) suffix++;
        var initial = duplicate ? source.duplicate("Моя тема " + suffix) : source;
        name = initial.name();
        confirmRemoval = false;
        loadStyle(initial);
    }

    private void loadStyle(UiTheme initial) {
        sample = initial;
        tint = UiTheme.hex(initial.tint());
        accent = UiTheme.hex(initial.accent());
        values = new int[] {initial.density(),initial.blur(),initial.refraction(),initial.roundness(),initial.attraction()};
        backgroundOpacity = initial.backgroundOpacityPercent();
        loadingIndicator = initial.loadingIndicatorEnabled();
        motion = initial.motion();
        rebuildWidgets();
    }

    private void switchStyle(UiTheme preset) {
        if (sample.style() == preset.style()) return;
        previousStyle = sample;
        previews.put(sample.style(),sample);
        var target = previews.getOrDefault(preset.style(),preset);
        loadStyle(new UiTheme(sample.id(),name,target.tint(),target.accent(),target.density(),target.blur(),
                target.refraction(),target.roundness(),target.attraction(),target.backgroundOpacityPercent(),
                loadingIndicator,target.motion(),target.style()));
    }

    private void editor() {
        int third = (w-12)/3;
        field("Название",name,24,x,third, s -> name = s);
        colorField(false, x+third+6, third);
        colorField(true, x+2*third+12, third);
        int styleWidth = (w - 18) / UiTheme.PRESETS.size();
        for (int i = 0; i < UiTheme.PRESETS.size(); i++) {
            var preset = UiTheme.PRESETS.get(i);
            int left = x + i * (styleWidth + 6);
            int currentWidth = i == UiTheme.PRESETS.size() - 1 ? x + w - left : styleWidth;
            choice(preset,left,y+39,currentWidth);
        }
        int[] sliders = switch (sample.style()) {
            case GLASS -> new int[]{0,1,2,3,4};
            case MATERIAL -> new int[]{0,3};
            case DUNGEONS -> new int[]{0};
            case CLASSIC -> new int[0];
        };
        for (int i=0; i<sliders.length; i++) {
            int index = sliders[i];
            addRenderableWidget(new AbstractSliderButton(x+(i%2)*(half+6), y+64+23*(i/2),half,20,
                    valueLabel(index),values[index]/100.0) {
                @Override protected void updateMessage() { setMessage(valueLabel(index)); }
                    @Override protected void applyValue() { values[index] = (int)Math.round(value*100); preview(); }
            });
        }
        if (sample.dungeons()) addRenderableWidget(new AbstractSliderButton(x+half+6,y+64,half,20,
                opacityLabel(),backgroundOpacity/100.0) {
            @Override protected void updateMessage() { setMessage(opacityLabel()); }
            @Override protected void applyValue() { backgroundOpacity = (int)Math.round(value*100); preview(); }
        });
        int motionY = y+(sample.material() || sample.dungeons() ? 87 : sample.classic() ? 64 : 110);
        addRenderableWidget(CycleButton.onOffBuilder(motion).create(sample.classic() ? x : x+half+6,motionY,sample.classic()?w:half,20,Component.literal("Анимация"),
                (b, value) -> { motion=value; preview(); }));
        int loadingY = y + (sample.classic() ? 90 : sample.glass() ? 133 : 110);
        addRenderableWidget(CycleButton.onOffBuilder(loadingIndicator).create(sample.classic() ? x : x+half+6,loadingY,
                sample.classic() ? w : half,20,Component.literal("Индикатор загрузки"),
                (b, value) -> { loadingIndicator=value; preview(); }));
        button("Отмена",x,y+157,half,this::onClose);
        save = button("Сохранить",x+half+6,y+157,half,() -> {
            if (error == null) {
                draft.themes.save(sample);
                select(sample);
                autosave(true);
            }
        });
        preview();
    }

    private Component valueLabel(int index) {
        return Component.literal((index==0 && (sample.material() || sample.dungeons()) ? "Тон панелей" : VALUES[index]) + ": " + values[index] + "%");
    }

    private void colorField(boolean changeAccent, int left, int width) {
        Consumer<String> update = value -> {
            if (changeAccent) accent = value;
            else tint = value;
        };
        String base = sample.style()==UiTheme.Style.GLASS ? "Стекло" : "Фон";
        field((changeAccent ? "Акцент" : base)+" · #RRGGBB",changeAccent ? accent : tint,7,left,width-24,update);
        addRenderableWidget(new ThemeColorScreen.Swatch(this,left+width-20,y+14,20,
                changeAccent ? "Выбрать цвет акцента" : "Выбрать цвет фона",
                () -> changeAccent ? sample.accent() : sample.tint(), () -> false,
                () -> minecraft.gui.setScreen(new ThemeColorScreen(this, draft, sample, changeAccent, update))));
    }

    private void field(String label, String value, int max, int left, int width, Consumer<String> change) {
        var field = addTextInput(new EditBox(font,left,y+14,width,20,Component.literal(label)));
        field.setMaxLength(max);
        field.setValue(value);
        field.setResponder(s -> { change.accept(s); preview(); });
    }

    private void preview() {
        error = null;
        if (name.isBlank()) error = "Укажите название темы";
        else if (draft.themes.all().stream().anyMatch(t -> !t.id().equals(sample.id()) && t.name().equalsIgnoreCase(name.strip()))) error = "Это название уже занято";
        else if (!tint.matches("#?[\\da-fA-F]{6}") || !accent.matches("#?[\\da-fA-F]{6}")) error = "Укажите цвет в формате #RRGGBB";
        save.active = error == null;
        if (error == null) sample = new UiTheme(sample.id(), name, Integer.parseInt(tint.replace("#",""),16),
                Integer.parseInt(accent.replace("#",""),16), values[0],values[1],values[2],values[3],values[4],
                backgroundOpacity,loadingIndicator,motion,sample.style());
    }

    private Component opacityLabel() { return Component.literal("Непрозрачность фона: " + backgroundOpacity + "%"); }

    @Override public void onClose() {
        if (sample == null && !confirmRemoval) super.onClose();
        else {
            sample = null;
            confirmRemoval = false;
            rebuildWidgets();
        }
    }

    @Override protected void dungeonsContent(GuiGraphicsExtractor g, DungeonsUi ui, float alpha) {
        if (sample == null) {
            int firstBottom = y + (theme().material() ? 14 + 2 * 38 + 8 : 64);
            ui.panel(g,x-6,y-6,w+12,firstBottom-y+12,alpha);
            ui.panel(g,x-6,savedY-18,w+12,116,alpha);
        } else ui.panel(g,x-6,y-6,w+12,190,alpha);
    }

    @Override protected void drawTitle(GuiGraphicsExtractor graphics) {
        String text = sample == null ? "Темы" : "Редактор темы";
        if (theme().dungeons()) headerTitle(graphics,text);
        else graphics.centeredText(font,text,width/2,y-18,faded(0xFFFFFF));
    }

    @Override protected void extractSettings(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int label = faded(0xE2E9F5);
        if (sample == null) {
            g.text(font,"Встроенные",x+4,y,label);
            g.text(font,"Мои темы",x+4,savedY-13,label);
            g.centeredText(font,confirmRemoval ? "Удалить «" + theme().name() + "»?" : "Выбрано: " + theme().name(), width/2,savedY+54,label);
        } else {
            int third = (w-12)/3;
            g.text(font,"Название",x+4,y,label);
            g.text(font,sample.style()==UiTheme.Style.GLASS ? "Стекло" : "Фон",x+third+10,y,label);
            g.text(font,"Акцент",x+2*third+16,y,label);
            var ui = GlassUi.material(g);
            if (ui!=null) {
                ui.preview(g,x+14,y+97,width/2,y+120,(label>>>24)/255f);
                g.text(font,"Образец загрузки",x+29,y+93,label);
            } else if (sample.dungeons()) {
                float a = (label>>>24)/255f;
                DungeonsUi.banner(g,x,y+91,w,38,a);
                DungeonsUi.heading(g,"Solitude",x+12,y+102,w/2,13,false,a);
            }
            String hint = switch(sample.style()) {
                case MATERIAL -> "Material 3 Expressive";
                case DUNGEONS -> "Minecraft Dungeons 2";
                case CLASSIC -> "Цвета и анимация применяются к HUD.";
                case GLASS -> !motion || values[4] == 0 ? "Притяжение выключено" : "Подвиньте HUD друг к другу, чтобы проверить эффект.";
            };
            g.centeredText(font,error != null ? error : hint,
                    width/2,y+136,error == null ? label : faded(0xFF9696));
        }
        if (!theme().classic() && !styledControls()) g.centeredText(font,"Шейдер недоступен. Включено классическое оформление.",width/2,y+181,faded(0xFFCE94));
    }
}
