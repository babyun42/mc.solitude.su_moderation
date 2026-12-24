package su.solitude.moderation.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.solitude.moderation.HighlightSound;

@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
    @ModifyExpressionValue(method = {"play", "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"),
            require = 2)
    private float solitude$useHighlightVolume(float vanillaVolume, SoundInstance sound) {
        // Apply to both initial playback and gain updates when the game sliders change.
        return sound instanceof HighlightSound ? Math.clamp(sound.getVolume(), 0, 1) : vanillaVolume;
    }
}
