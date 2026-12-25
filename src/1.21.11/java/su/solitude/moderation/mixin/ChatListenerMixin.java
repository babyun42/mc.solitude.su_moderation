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

// Client and server messages share ChatComponent.addMessage in this version. Filter at the network listener.
@Mixin(ChatListener.class)
abstract class ChatListenerMixin {
    @ModifyArg(method = "showMessageToPlayer", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/ChatComponent;addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V"), index = 0)
    private Component solitude$highlightSigned(Component message, @Local(argsOnly = true) GameProfile sender,
                                               @Local(argsOnly = true) PlayerChatMessage signed) {
        return SolitudeModeration.highlight(message, sender.name(), signed.signedContent());
    }

    // Synthetic lambda in handleDisguisedChatMessage.
    @ModifyArg(method = "method_45745", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/ChatComponent;addMessage(Lnet/minecraft/network/chat/Component;)V"), index = 0)
    private Component solitude$highlightDisguised(Component message) {
        return SolitudeModeration.highlight(message, null);
    }

    @ModifyArg(method = "handleSystemMessage", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/ChatComponent;addMessage(Lnet/minecraft/network/chat/Component;)V"), index = 0)
    private Component solitude$highlightSystem(Component message) {
        return SolitudeModeration.serverMessage(message);
    }
}
