package su.solitude.moderation.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.solitude.moderation.SolitudeModeration;

@Mixin(ChatScreen.class)
abstract class ChatScreenMixin {
    @Shadow private ChatComponent.DisplayMode displayMode;
    @Shadow protected String initial;
    @Shadow protected EditBox input;

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void solitudeModeration$clickHud(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> result) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
                && SolitudeModeration.fillHudCommand((ChatScreen) (Object) this, event.x(), event.y())) {
            initial = input.getValue();
            result.setReturnValue(true);
        }
    }

    @Inject(method = "mouseClicked", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/input/MouseButtonEvent;button()I", ordinal = 0), cancellable = true)
    private void solitudeModeration$clickChat(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> result) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return;
        ChatScreen chat = (ChatScreen) (Object) this;

        Minecraft client = Minecraft.getInstance();
        var finder = new ActiveTextCollector.ClickableStyleFinder(client.font, (int) event.x(), (int) event.y());
        client.gui.hud.getChat().captureClickableText(finder, client.getWindow().getGuiScaledHeight(),
                client.gui.hud.getGuiTicks(), displayMode);
        if (SolitudeModeration.fillChatCommand(chat, finder.result())) {
            initial = input.getValue();
            result.setReturnValue(true);
        }
    }
}
