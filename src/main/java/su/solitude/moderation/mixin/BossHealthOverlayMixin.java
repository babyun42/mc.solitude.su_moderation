package su.solitude.moderation.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.solitude.moderation.SolitudeModeration;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mixin(BossHealthOverlay.class)
abstract class BossHealthOverlayMixin {
    @Shadow @Final private Map<UUID, LerpingBossEvent> events;
    @Unique private Map<UUID, LerpingBossEvent> solitude$hidden;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void solitude$hideVanish(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (!SolitudeModeration.hideVanishBossBar()) return;
        solitude$hidden = new HashMap<>();
        events.entrySet().removeIf(entry -> {
            if (!SolitudeModeration.isVanishBossBar(entry.getValue().getName())) return false;
            solitude$hidden.put(entry.getKey(), entry.getValue());
            return true;
        });
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void solitude$restoreVanish(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (solitude$hidden != null) {
            events.putAll(solitude$hidden);
            solitude$hidden = null;
        }
    }
}
