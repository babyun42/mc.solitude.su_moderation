package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

public final class HighlightSound extends SimpleSoundInstance {
    static final String DEFAULT = "minecraft:block.note_block.pling";
    static final String BELL = "minecraft:block.note_block.bell";
    private static HighlightSound chat, voice, skin;

    private HighlightSound(int percent, Identifier sound) {
        super(sound, SoundSource.UI, 0.9F * (percent / 100.0F), 1.0F,
                SoundInstance.createUnseededRandom(), false, 0, Attenuation.NONE, 0, 0, 0, true);
    }

    static HighlightSound play(Minecraft client, int percent, String sound) {
        if (percent <= 0) return null;
        Identifier id = Identifier.tryParse(sound);
        if (id == null || client.getSoundManager().getSoundEvent(id) == null) id = Identifier.parse(DEFAULT);
        HighlightSound instance = new HighlightSound(percent, id);
        client.getSoundManager().play(instance);
        return instance;
    }

    // Music and records can last minutes. Do not layer repeats or carry them into the lobby.
    static void chat(Minecraft client, ModerationConfig config, String id) {
        stop(client, chat);
        chat = play(client, config.chatSoundPercent, config.sound("chat." + id));
    }

    static void voice(Minecraft client, ModerationConfig config, String id) {
        stop(client, voice);
        voice = play(client, config.voiceSoundPercent, config.sound("voice." + id));
    }

    static void skin(Minecraft client, ModerationConfig config) {
        stop(client, skin);
        skin = play(client, config.skinSoundPercent, config.sound("skin"));
    }

    static void stop(Minecraft client, HighlightSound sound) {
        if (sound != null) client.getSoundManager().stop(sound);
    }

    static void stopModeration(Minecraft client) {
        stop(client, voice);
        stop(client, chat);
        chat = voice = null;
    }

    static void stopSkin(Minecraft client) {
        stop(client, skin);
        skin = null;
    }
}
