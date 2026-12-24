package su.solitude.moderation.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.solitude.moderation.GlassUi;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import su.solitude.moderation.GuiOpacity;

@Mixin(GuiGraphicsExtractor.class)
abstract class GuiGraphicsExtractorMixin implements GuiOpacity {
    @Unique private float solitude$opacity = 1;
    @Unique private GlassUi solitude$ui;

    @Override public GlassUi solitude$glass() { return solitude$ui; }
    @Override public void solitude$glass(GlassUi glass) { solitude$ui = glass; }

    @Inject(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
            at = @At("HEAD"), cancellable = true)
    private void solitude$material(RenderPipeline pipeline, Identifier id, int x, int y, int w, int h, int color, CallbackInfo ci) {
        if (solitude$ui != null && solitude$ui.sprite((GuiGraphicsExtractor)(Object)this, id, x, y, w, h, solitude$opacity)) ci.cancel();
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private boolean solitude$shadow(boolean shadow) {
        return solitude$ui == null && shadow;
    }

    @Override
    public float solitude$setOpacity(float opacity) {
        float previous = solitude$opacity;
        solitude$opacity = opacity;
        return previous;
    }

    @ModifyVariable(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 4)
    private int solitude$fadeSprite(int color) {
        return solitude$fade(color);
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private int solitude$fadeText(int color) {
        return solitude$fade(color);
    }

    @ModifyVariable(method = "innerFill", at = @At("HEAD"), argsOnly = true, ordinal = 4)
    private int solitude$fadeFill(int color) {
        return solitude$fade(color);
    }

    @Unique
    private int solitude$fade(int color) {
        return solitude$opacity == 1 ? color : ARGB.multiplyAlpha(color, solitude$opacity);
    }
}
