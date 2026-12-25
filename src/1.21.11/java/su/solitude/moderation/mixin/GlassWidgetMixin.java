package su.solitude.moderation.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import su.solitude.moderation.GuiOpacity;

@Mixin(AbstractWidget.class)
abstract class GlassWidgetMixin {
    @Shadow protected abstract void handleCursor(GuiGraphics graphics);

    // Leave the normal widget tooltip pass in place.
    @WrapWithCondition(method = "render", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/AbstractWidget;renderWidget(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private boolean solitude$draw(AbstractWidget widget, GuiGraphics graphics, int x, int y, float delta) {
        var ui = ((GuiOpacity) graphics).solitude$glass();
        if (ui == null || !ui.widget(graphics, widget, x, y)) return true;
        handleCursor(graphics);
        return false;
    }
}
