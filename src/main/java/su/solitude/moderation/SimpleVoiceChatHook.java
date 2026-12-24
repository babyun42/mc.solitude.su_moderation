package su.solitude.moderation;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;

import java.util.UUID;

public final class SimpleVoiceChatHook implements VoicechatPlugin {
    @Override
    public String getPluginId() {
        return "solitude_moderation";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(ClientReceiveSoundEvent.EntitySound.class,
                event -> receive(event, event.getEntityId()));
        registration.registerEvent(ClientReceiveSoundEvent.StaticSound.class,
                event -> receive(event, event.getId()));
        registration.registerEvent(ClientReceiveSoundEvent.LocationalSound.class,
                event -> receive(event, event.getId()));
    }

    private static void receive(ClientReceiveSoundEvent event, UUID player) {
        if (!SolitudeModeration.gameActive()) return;
        short[] pcm = event.getRawAudio();
        if (pcm == null || pcm.length == 0) return;
        boolean mute = SolitudeModeration.voiceFrame(player, null, 48000, 1, pcm);
        if (mute || event.getVoicechat().isDisabled()) event.setRawAudio(new short[pcm.length]);
    }
}
