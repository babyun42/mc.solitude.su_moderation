package su.solitude.moderation;

import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.AddonLoaderScope;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.event.audio.source.AudioSourceWriteEvent;
import su.plo.voice.api.event.EventPriority;
import su.plo.voice.proto.data.audio.source.DirectSourceInfo;
import su.plo.voice.proto.data.audio.source.PlayerSourceInfo;

import java.util.Arrays;
import java.util.UUID;

@Addon(id = "solitude_moderation", name = "Solitude Moderation", version = "0.1",
        authors = {"Solitude Moderation"}, scope = AddonLoaderScope.CLIENT)
public final class PlasmoVoiceHook implements AddonInitializer {
    @InjectPlasmoVoice private PlasmoVoiceClient voice;

    static void register() {
        PlasmoVoiceClient.getAddonsLoader().load(new PlasmoVoiceHook());
    }

    @Override
    public void onAddonInitialize() {
        voice.getEventBus().register(this, AudioSourceWriteEvent.class, EventPriority.NORMAL, this::onAudio);
        SolitudeModeration.LOGGER.info("Plasmo Voice audio detector registered");
    }

    private void onAudio(AudioSourceWriteEvent event) {
        if (!SolitudeModeration.gameActive()) return;
        UUID id;
        String name;
        switch (event.getSource().getSourceInfo()) {
            case PlayerSourceInfo source -> {
                id = source.getPlayerInfo().getPlayerId();
                name = source.getPlayerInfo().getPlayerNick();
            }
            case DirectSourceInfo source when source.getSender() != null -> {
                id = source.getSender().getId();
                name = source.getSender().getName();
            }
            case null, default -> { return; }
        }
        int channels = event.getSource().getSource().getChannels();
        int sampleRate = voice.getServerInfo()
                .map(server -> (int) server.getVoiceInfo().createFormat(channels == 2).getSampleRate()).orElse(48000);
        short[] pcm = event.getSamples();
        // Cancelling the write also skips Plasmo's source activation and buffer management.
        if (SolitudeModeration.voiceFrame(id, name, sampleRate, channels, pcm)) Arrays.fill(pcm, (short) 0);
    }
}
