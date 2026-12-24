package su.solitude.moderation;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.UUID;

final class SkinWatch {
    private static final SkinDetector.Analysis CLEAN = new SkinDetector.Analysis(SkinDetector.Finding.NONE, new int[0]);
    private final LinkedHashSet<Match> reported = new LinkedHashSet<>();
    private final LinkedHashSet<Key> pending = new LinkedHashSet<>();
    private final LinkedHashMap<Key, SkinDetector.Analysis> results = new LinkedHashMap<>(128, 0.75f, true);
    private ClientLevel level;
    private int ticksUntilScan;

    static String textureKey(PlayerSkin skin) {
        return skin.body() instanceof ClientAsset.DownloadedTexture texture ? texture.texturePath().toString() : null;
    }

    void reset() {
        level = null;
        reported.clear();
        pending.clear();
        results.clear();
        ticksUntilScan = 0;
    }

    String warning(PlayerSkin skin, ModerationConfig config) {
        if (!(skin.body() instanceof ClientAsset.DownloadedTexture texture)) return null;
        var decision = config.skins.get(texture.texturePath().toString());
        if (decision != null) return decision.blocked() ? decision.description() : null;
        Key key = new Key(texture.texturePath(), skin.model());
        var result = results.get(key);
        if (result != null) return config.learningEnabled && config.skins.recognizes(result) ? null : result.finding().reason;
        if (pending.size() < 512) pending.add(key);
        return null;
    }

    void tick(Minecraft client, ModerationConfig config) {
        if (SkinScreen.connection(client) == null) {
            if (level != null) reset();
            return;
        }
        if (level != client.level) {
            reset();
            level = client.level;
        }
        if (!pending.isEmpty()) inspect(client, pending.removeFirst());
        // Outside Solitude, only inspect textures requested by the gallery.
        if (!SolitudeServer.isCurrent(client)) return;
        if (ticksUntilScan-- > 0) return;
        ticksUntilScan = 19;
        boolean notified = false;
        for (AbstractClientPlayer player : level.players()) {
            if (player == client.player || config.isStaff(player.getGameProfile().name())) continue;
            PlayerSkin skin = player.getSkin();
            String reason = warning(skin, config);
            if (!config.skinMessages || reason == null || !reported.add(new Match(player.getUUID(), textureKey(skin), reason))) continue;
            if (reported.size() > 4096) reported.removeFirst();
            notified = true;
            String nick = player.getGameProfile().name();
            SolitudeModeration.checkDetection(client, player.getUUID(), nick);
            var name = Component.literal(nick);
            if (SolitudeModeration.gameActive() && SolitudeModeration.validUsername(nick)) name.withStyle(style -> SolitudeModeration.nickLink(style, nick));
            client.gui.hud.getChat().addClientSystemMessage(Component.literal("[Solitude] Проверьте скин: ")
                    .append(name).append(" · " + reason).withStyle(ChatFormatting.GOLD));
        }
        if (notified && config.skinSoundEnabled) HighlightSound.skin(client, config);
    }

    // At most one new texture per tick. The client owns the image; don't close or retain it.
    private void inspect(Minecraft client, Key key) {
        int[] pixels = pixels(client, key.texture);
        if (pixels == null) return;
        var result = SkinDetector.analyze(pixels, key.model == PlayerModelType.SLIM);
        results.put(key, result.finding() == SkinDetector.Finding.NONE ? CLEAN : result);
        if (results.size() > 2048) results.pollFirstEntry();
    }

    static int[] pixels(Minecraft client, Identifier id) {
        if (!(client.getTextureManager().getTexture(id) instanceof DynamicTexture texture)) return null;
        NativeImage image = texture.getPixels();
        if (image == null || image.isClosed() || image.format() != NativeImage.Format.RGBA
                || image.getWidth() != 64 || image.getHeight() != 64) return null;
        return image.getPixels();
    }

    private record Key(Identifier texture, PlayerModelType model) { }
    private record Match(UUID player, String texture, String reason) { }
}
