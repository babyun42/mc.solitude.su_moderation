package su.solitude.moderation.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.solitude.moderation.SolitudeModeration;

@Mixin(ClientPacketListener.class)
abstract class PlayerMenuMixin {
    @Inject(method = "handleOpenScreen", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/MenuScreens;create(Lnet/minecraft/world/inventory/MenuType;Lnet/minecraft/client/Minecraft;ILnet/minecraft/network/chat/Component;)V"), cancellable = true)
    private void solitude$open(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        if (SolitudeModeration.openCheckMenu((ClientPacketListener) (Object) this, packet)) ci.cancel();
    }

    @Inject(method = "handleContainerClose", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/player/LocalPlayer;clientSideCloseContainer()V"), cancellable = true)
    private void solitude$close(ClientboundContainerClosePacket packet, CallbackInfo ci) {
        if (SolitudeModeration.closeCheckMenu((ClientPacketListener) (Object) this, packet.getContainerId())) ci.cancel();
    }
}
