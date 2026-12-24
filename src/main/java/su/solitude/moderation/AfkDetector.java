package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

final class AfkDetector {
    private static final double MAX_VERTICAL_TRAVEL = 2;
    private static final long SAMPLE_INTERVAL = TimeUnit.MILLISECONDS.toNanos(500);
    private static final long MAX_SAMPLE_GAP = TimeUnit.SECONDS.toNanos(5);
    private static final long ABSENCE_GRACE = TimeUnit.MILLISECONDS.toNanos(1500);
    private static final double RECHECK_DISTANCE_SQUARED = 16 * 16;
    private static final int MAX_HUD_PLAYERS = 8;

    private final Map<UUID, Observation> observations = new HashMap<>();
    final AfkHistory history = new AfkHistory();
    private List<Observation> afkPlayers = List.of();
    private final HudRows<Observation> hudRows = new HudRows<>(o -> o.id);
    private List<NicknameHit> nicknameHits = List.of();
    private Set<String> whitelist = Set.of();
    private ClientLevel level;
    private long lastSample;

    void tick(Minecraft client, ModerationConfig config) {
        ClientPacketListener connection = client.getConnection();
        if (!config.afkEnabled || client.level == null || client.player == null || connection == null
                || !SolitudeServer.isCurrent(client)) {
            reset();
            return;
        }
        long now = System.nanoTime();
        if (client.level != level) {
            reset();
            level = client.level;
        } else if (now - lastSample < SAMPLE_INTERVAL) {
            return;
        }
        lastSample = now;
        long minimumTime = TimeUnit.SECONDS.toNanos(config.afkSeconds);
        double exitDistanceSquared = config.afkExitDistance * config.afkExitDistance;
        List<Observation> matches = new ArrayList<>();
        String server = null;

        for (AbstractClientPlayer player : level.players()) {
            if (player == client.player) continue;
            UUID id = player.getUUID();
            String name = player.getGameProfile().name();
            var info = connection.getPlayerInfo(id);
            if (player.isSpectator() || !player.isAlive() || !SolitudeModeration.validUsername(name)
                    || info == null || !name.equals(info.getProfile().name())
                    || config.isStaff(name) || whitelist.contains(name.toLowerCase(Locale.ROOT))) {
                finish(observations.remove(id));
                continue;
            }
            Observation observation = observations.get(id);
            if (observation == null || !observation.name.equals(name)
                    || !observation.detected && now - observation.lastSeen > MAX_SAMPLE_GAP
                    || !observation.include(player, config.afkRadius * 2, exitDistanceSquared)) {
                finish(observation);
                observations.put(id, new Observation(player, name, now));
                continue;
            }
            observation.seen(player, now);
            var rule = config.rule(Violation.AFK);
            if (rule != observation.rule && !java.util.Objects.equals(rule, observation.rule)) {
                observation.rule = rule;
                observation.proposal = false;
                observation.waitMinutes = 0;
            }
            if (!observation.proposal && config.proposalsEnabled && rule != null && rule.enabled()) {
                if (observation.waitMinutes == 0) {
                    int step = SolitudeModeration.afkStep(id, rule);
                    var steps = rule.plan().steps();
                    observation.waitMinutes = steps.get(step).minutes();
                    // History can select a later step with a shorter timer. Check at the earliest possible time.
                    if (config.playerChecks && config.useServerHistory) for (int i = step + 1; i < steps.size(); i++) {
                        observation.waitMinutes = Math.min(observation.waitMinutes, steps.get(i).minutes());
                    }
                }
                if (now - observation.start() >= TimeUnit.MINUTES.toNanos(observation.waitMinutes)
                        && SolitudeModeration.offerAfk(client, config, id, name, observation.start())) observation.proposal = true;
            }
            if (now - observation.since >= minimumTime) {
                if (observation.server == null || observation.server.isEmpty()) {
                    if (server == null) server = ServerLocation.current(client);
                    observation.server = server;
                }
                if (!observation.detected && !observation.proposal) SolitudeModeration.checkDetection(client, id, name);
                observation.detected = true;
                matches.add(observation);
            }
        }
        observations.values().removeIf(observation -> {
            if (observation.lastSeen == now) return false;
            if (observation.detected && !whitelist.contains(observation.name.toLowerCase(Locale.ROOT))
                    && !observation.confirmAbsent(level, client.player.position(), now)) return false;
            finish(observation);
            return true;
        });
        matches.sort(Comparator.comparingLong((Observation player) -> player.since).thenComparing(player -> player.name));
        afkPlayers = matches;
        history.save();
    }

    HudPanel.Bounds render(GuiGraphicsExtractor graphics, HudPanel.Placement placement, boolean preview, double mouseX, double mouseY) {
        Minecraft client = Minecraft.getInstance();
        if (!preview) nicknameHits = List.of();
        List<Observation> players = level == client.level && SolitudeServer.isCurrent(client) ? afkPlayers : List.of();
        Font font = client.font;
        boolean narrow = players.isEmpty() && GlassUi.compactPreview(graphics) && graphics.guiWidth() < 408;
        String title = (narrow ? "AFK: " : "Возможный AFK: ") + players.size();
        int rowHeight = HudPanel.ROW_HEIGHT;
        int shown = Math.min(players.size(), Math.min(MAX_HUD_PLAYERS, Math.max(0, (graphics.guiHeight() - 36) / rowHeight)));
        var rows = hudRows.update(graphics, players.subList(0, shown), preview, System.nanoTime());
        if (rows.isEmpty() && players.isEmpty() && !preview) return null;
        String footer = shown < players.size() ? "Ещё: " + (players.size() - shown) : "";
        if (rows.isEmpty() && players.isEmpty() && !GlassUi.compactPreview(graphics)) footer = "Нет игроков";
        int width = Math.max(HudPanel.measure(graphics,font,title), HudPanel.measure(graphics,font,footer));
        for (var row : rows) {
            var player = row.item;
            String line = player.name + "  " + duration(player.seconds());
            width = Math.max(width, HudPanel.measure(graphics,font,line) + HudPanel.FACE_SPACE);
        }
        int height = hudRows.height() + (footer.isEmpty() ? 1 : 2) * rowHeight;
        float opacity = hudRows.opacity(preview);
        HudPanel.Bounds bounds = HudPanel.drawBackground(graphics, width, height, placement, 6, opacity);
        int x = bounds.left() + 5;
        int firstRow = bounds.top() + 4;
        HudPanel.text(graphics, font, title, x, firstRow, ARGB.multiplyAlpha(0xFFFFB84D, opacity));
        List<NicknameHit> hits = new ArrayList<>(shown);
        int next = firstRow + rowHeight;
        for (var row : rows) {
            int y = next;
            next += row.height();
            float alpha = row.alpha();
            if (alpha <= 0) continue;
            Observation player = row.item;
            String name = player.name;
            var hit = new NicknameHit(player, new HudPanel.Bounds(bounds.left(), y, bounds.width(), row.height()));
            if (!preview && row.clickable()) hits.add(hit);
            int color = row.clickable() && hit.contains(mouseX, mouseY) ? 0xFF75D9FF : 0xFFFFFFFF;
            int start = x + row.shift();
            row.drawAvatar(graphics,start,y);
            HudPanel.text(graphics, font, name, start + HudPanel.FACE_SPACE, y, ARGB.multiplyAlpha(color,alpha));
            HudPanel.text(graphics, font, "  " + duration(player.seconds()), start + HudPanel.FACE_SPACE + HudPanel.measure(graphics,font,name), y, ARGB.white(alpha));
        }
        if (!footer.isEmpty()) HudPanel.text(graphics, font, footer, x, next, ARGB.multiplyAlpha(0xFFCCCCCC,opacity));
        if (!preview) nicknameHits = hits;
        return bounds;
    }

    String nicknameAt(ChatScreen chat, double x, double y) {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() != chat || client.gui.hud.isHidden() || level != client.level || !SolitudeServer.isCurrent(client)) {
            return null;
        }
        // Use the last drawn rows even if the list changed between rendering and the click.
        for (NicknameHit hit : nicknameHits) {
            if (hit.contains(x, y) && afkPlayers.contains(hit.player())) return hit.player().name;
        }
        return null;
    }

    void excludeStaff(ModerationConfig config) {
        observations.values().removeIf(o -> config.isStaff(o.name));
        afkPlayers = afkPlayers.stream().filter(o -> !config.isStaff(o.name)).toList();
        nicknameHits = List.of();
    }

    boolean ready(UUID id, long start, int minutes) {
        var o = observations.get(id);
        if (o == null || o.start() != start) return false;
        if (o.lastSeen - start >= TimeUnit.MINUTES.toNanos(minutes)) return true;
        o.waitMinutes = minutes;
        o.proposal = false;
        return false;
    }

    void accepted(UUID id, long start, int step, PenaltyPlan plan) {
        var o = observations.get(id);
        if (o == null || o.start() != start || step + 1 >= plan.steps().size() && !plan.repeatLast()) return;
        o.stepSince = System.nanoTime();
        o.waitMinutes = 0;
        o.proposal = false;
    }

    void setWhitelist(String names) {
        Set<String> updated = names.lines().map(String::strip).filter(SolitudeModeration::validUsername)
                .map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        if (!whitelist.equals(updated)) {
            whitelist = updated;
            lastSample -= SAMPLE_INTERVAL;
            nicknameHits = List.of();
        }
    }

    void reset() {
        observations.values().forEach(this::finish);
        history.save();
        observations.clear();
        hudRows.clear();
        afkPlayers = List.of();
        nicknameHits = List.of();
        level = null;
    }

    private void finish(Observation observation) {
        if (observation != null && observation.detected) history.add(observation.name, observation.seconds(), observation.server);
    }

    static String duration(long seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    private record NicknameHit(Observation player, HudPanel.Bounds bounds) {
        boolean contains(double x, double y) {
            return bounds.contains(x, y);
        }
    }

    private static final class Observation {
        private final UUID id;
        private final long since;
        private final String name;
        private final Vec3 anchor;
        private Vec3 lastPosition;
        private long lastSeen;
        private long missingNearbySince;
        private boolean detected;
        private boolean proposal;
        private PenaltyRule rule;
        private int waitMinutes;
        private long stepSince;

        long start() { return stepSince == 0 ? since : stepSince; }
        private String server;
        private double minX, maxX, minY, maxY, minZ, maxZ;

        Observation(AbstractClientPlayer player, String name, long now) {
            id = player.getUUID();
            since = now;
            this.name = name;
            anchor = player.position();
            seen(player, now);
            minX = maxX = player.getX();
            minY = maxY = player.getY();
            minZ = maxZ = player.getZ();
        }

        boolean include(AbstractClientPlayer player, double width, double exitDistanceSquared) {
            if (anchor.distanceToSqr(player.position()) > exitDistanceSquared) return false;
            if (detected) return true;
            minX = Math.min(minX, player.getX());
            maxX = Math.max(maxX, player.getX());
            minY = Math.min(minY, player.getY());
            maxY = Math.max(maxY, player.getY());
            minZ = Math.min(minZ, player.getZ());
            maxZ = Math.max(maxZ, player.getZ());
            return maxX - minX <= width && maxZ - minZ <= width && maxY - minY <= MAX_VERTICAL_TRAVEL;
        }

        void seen(AbstractClientPlayer player, long now) {
            lastPosition = player.position();
            lastSeen = now;
            missingNearbySince = 0;
        }

        boolean confirmAbsent(ClientLevel level, Vec3 observer, long now) {
            // A loaded chunk alone does not mean the server is sending its player entities.
            if (observer.distanceToSqr(lastPosition) > RECHECK_DISTANCE_SQUARED
                    || !level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(lastPosition.x),
                            SectionPos.blockToSectionCoord(lastPosition.z))) {
                missingNearbySince = 0;
                return false;
            }
            if (missingNearbySince == 0) missingNearbySince = now;
            return now - missingNearbySince >= ABSENCE_GRACE;
        }

        long seconds() {
            return TimeUnit.NANOSECONDS.toSeconds(lastSeen - since);
        }
    }
}
