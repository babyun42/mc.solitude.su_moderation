package su.solitude.moderation.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import su.solitude.moderation.SimpleVoiceReception;

@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.ClientPlayerStateManager", remap = false)
abstract class SimpleVoiceStateMixin {
    @Shadow public abstract boolean canEnable();
    @Shadow public abstract boolean isDisconnected();
    @Shadow public abstract void syncOwnState();

    // The server only sends audio to receiving clients. Keep the local disabled flag intact for the mic and UI.
    @ModifyExpressionValue(method = "syncOwnState", at = @At(value = "INVOKE", target =
            "Lde/maxhenkel/voicechat/voice/client/ClientPlayerStateManager;isDisabled()Z"), require = 0)
    private boolean solitude$syncReception(boolean disabled) {
        return SimpleVoiceReception.syncDisabled(disabled, !isDisconnected(), canEnable(), this::syncOwnState);
    }
}
