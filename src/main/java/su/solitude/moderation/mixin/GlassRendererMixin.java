package su.solitude.moderation.mixin;

import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.solitude.moderation.GlassSurface;

@Mixin(GuiRenderer.class)
abstract class GlassRendererMixin {
    @Inject(method = "prepare", at = @At("HEAD"))
    private void solitude$frame(CallbackInfo ci) { GlassSurface.beginFrame(); }

    @Inject(method = "close", at = @At("HEAD"))
    private void solitude$close(CallbackInfo ci) { GlassSurface.release(); }
}
