package su.solitude.moderation.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import su.solitude.moderation.SolitudeModeration;

@Mixin(ChatListener.class)
abstract class ChatListenerMixin {
    @ModifyArg(method = "showMessageToPlayer", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/ChatComponent;addPlayerMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V"), index = 0)
    private Component solitudeModeration$highlightSigned(Component message, @Local(argsOnly = true) GameProfile sender,
                                                         @Local(argsOnly = true) PlayerChatMessage signed) {
        return SolitudeModeration.highlight(message, sender.name(), signed.signedContent());
    }

    @ModifyArg(method = "lambda$handleDisguisedChatMessage$0", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/ChatComponent;addPlayerMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V"), index = 0)
    private Component solitudeModeration$highlightDisguised(Component message) {
        return SolitudeModeration.highlight(message, null);
    }
}
