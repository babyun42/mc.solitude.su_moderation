package su.solitude.moderation.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.solitude.moderation.GuiOpacity;

@Mixin(AbstractWidget.class)
abstract class GlassWidgetMixin {
    @Shadow protected abstract void handleCursor(GuiGraphicsExtractor graphics);
    @Shadow protected abstract void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics, int x, int y);

    // Keep vanilla hover tests, keyboard navigation, clicks, narration and tooltips.
    @Inject(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/AbstractWidget;extractWidgetRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"), cancellable = true)
    private void solitude$draw(GuiGraphicsExtractor graphics, int x, int y, float delta, CallbackInfo ci) {
        var ui = ((GuiOpacity) graphics).solitude$glass();
        if (ui == null || !ui.widget(graphics, (AbstractWidget)(Object)this, x, y)) return;
        handleCursor(graphics);
        extractTooltipForNextRenderPass(graphics, x, y);
        ci.cancel();
    }
}
