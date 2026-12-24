package su.solitude.moderation.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import su.solitude.moderation.SimpleVoiceReception;

@Pseudo
@Mixin(targets = {"de.maxhenkel.voicechat.voice.client.ClientVoicechat", "de.maxhenkel.voicechat.voice.client.AudioChannel"}, remap = false)
abstract class SimpleVoiceInputMixin {
    @ModifyExpressionValue(method = {"processSoundPacket", "run"}, at = @At(value = "INVOKE", target =
            "Lde/maxhenkel/voicechat/voice/client/ClientPlayerStateManager;isDisabled()Z"), require = 0)
    private boolean solitude$receiveAudio(boolean disabled) {
        return disabled && !SimpleVoiceReception.receiveOnly();
    }
}
