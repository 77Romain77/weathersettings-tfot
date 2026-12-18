package fr.tfot.weather;

import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.core.registries.Registries;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Authority is the configured source world. Managed destination worlds do not
 * run a separate vanilla weather cycle. Clients need no mod or custom protocol.
 */
public final class WeatherController {
    private static final WeatherState CLEAR = new WeatherState(false, false, 0, 0);
    private final MinecraftServer server;
    private final WeatherConfig config;
    private final ResourceKey<Level> sourceKey;
    private final WeatherSchedule schedule;
    private final Map<ResourceKey<Level>, FlagAttempt> flagAttempts = new HashMap<>();
    private final Map<UUID, Presence> players = new HashMap<>();
    private long tick;

    private record WeatherState(boolean rainFlag, boolean thunderFlag, float rain, float thunder) {
        static WeatherState read(ServerLevel level) {
            return new WeatherState(level.getLevelData().isRaining(), level.getLevelData().isThundering(),
                    level.getRainLevel(1.0F), level.thunderLevel);
        }
        boolean raining() { return rain > 0.2F; }
    }

    private record FlagAttempt(boolean rain, boolean thunder, long tick) {}

    private static final class Presence {
        ServerPlayer player;
        ResourceKey<Level> dimension;
        long seen;
        long followup = -1;
        boolean requested;
    }

    public WeatherController(MinecraftServer server, WeatherConfig config) {
        this.server = server;
        this.config = config;
        this.sourceKey = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(config.sourceDimension()));
        this.schedule = new WeatherSchedule(config, new Random());
    }

    public void start() {
        ServerLevel source = source();
        if (source == null) {
            throw new IllegalArgumentException("Source dimension not loaded: " + config.sourceDimension());
        }
        if (config.enableWeatherSchedule()) {
            // Like the original setup, the scheduler, not random vanilla weather, owns the source.
            source.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        }
        schedule.start(now(), source.getLevelData().isRaining(), source.getLevelData().isThundering());
        synchronizeWorlds(source);
        WeatherMod.LOGGER.info("Weather source: {}. Phase: {}. Next event in {}s",
                config.sourceDimension(), schedule.phase(), schedule.remainingSeconds(now()));
        for (ServerLevel level : server.getAllLevels()) {
            WeatherMod.LOGGER.info("Weather mode: {} -> {}", dimension(level), mode(level));
        }
    }

    public boolean owns(MinecraftServer candidate) { return server == candidate; }
    public WeatherConfig.Mode mode(ServerLevel level) { return config.mode(dimension(level)); }
    public ServerLevel weatherCommandTarget(ServerLevel level) {
        String target = config.weatherCommandTarget(dimension(level));
        if (target == null) return null;
        return target.equals(dimension(level)) ? level : source();
    }

    public boolean suppressesCycle(ServerLevel level) {
        WeatherConfig.Mode mode = mode(level);
        return owns(level.getServer()) && (mode == WeatherConfig.Mode.SYNC || mode == WeatherConfig.Mode.CLEAR) && source() != null;
    }

    public void tick() {
        ++tick;
        ServerLevel source = source();
        if (source == null) return;

        WeatherSchedule.Transition transition = schedule.poll(now());
        if (transition != null) applyTransition(source, transition);
        synchronizeWorlds(source);
        synchronizePlayers();
    }

    private void applyTransition(ServerLevel source, WeatherSchedule.Transition transition) {
        WeatherMod.LOGGER.info("Weather phase {} event={} duration={}s",
                transition.phase(), transition.event() == null ? "-" : transition.event().name(), transition.seconds());
        if (transition.phase() == WeatherSchedule.Phase.CLEAR) {
            executeWeather(source, config.clearWeatherCommand(), transition.seconds());
        } else {
            executeWeather(source, transition.event().command(), transition.seconds());
        }
    }

    private void executeWeather(ServerLevel source, String configured, int seconds) {
        String command = configured.startsWith("/") ? configured.substring(1).trim() : configured;
        String vanilla = command.startsWith("minecraft:") ? command.substring("minecraft:".length()) : command;
        int ticks = seconds * 20; // Config durations are seconds, not 1.20.1 command ticks.
        switch (vanilla) {
            case "weather clear" -> source.setWeatherParameters(ticks, 0, false, false);
            case "weather rain" -> source.setWeatherParameters(0, ticks, true, false);
            case "weather thunder" -> source.setWeatherParameters(0, ticks, true, true);
            default -> {
                // Preserve the old config's custom command contract: append the selected duration in seconds.
                int result = server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withLevel(source).withPermission(4).withSuppressedOutput(),
                        command + " " + seconds);
                if (result == 0) WeatherMod.LOGGER.warn("Custom weather command returned 0: {} {}", command, seconds);
            }
        }
    }

    private void synchronizeWorlds(ServerLevel source) {
        WeatherState master = WeatherState.read(source);
        for (ServerLevel level : server.getAllLevels()) {
            switch (mode(level)) {
                case CLEAR -> synchronizeWorld(level, source, CLEAR);
                case SYNC -> synchronizeWorld(level, source, master);
                default -> { }
            }
        }
    }

    private void synchronizeWorld(ServerLevel target, ServerLevel source, WeatherState desired) {
        WeatherState before = WeatherState.read(target);
        // Vanilla derived dimensions delegate flags to the source and reject setters.
        // Never mutate shared LevelData to clear a destination: that could clear the source.
        // Mohist can use independent per-world LevelData, so align those flags as well.
        if (target.getLevelData() != source.getLevelData() && !(target.getLevelData() instanceof DerivedLevelData)
                && (before.rainFlag() != desired.rainFlag() || before.thunderFlag() != desired.thunderFlag())) {
            FlagAttempt last = flagAttempts.get(target.dimension());
            if (last == null || last.rain() != desired.rainFlag() || last.thunder() != desired.thunderFlag()
                    || tick - last.tick() >= 20) {
                target.setWeatherParameters(desired.rainFlag() ? 0 : 20, desired.rainFlag() ? 20 : 0,
                        desired.rainFlag(), desired.thunderFlag());
                flagAttempts.put(target.dimension(), new FlagAttempt(desired.rainFlag(), desired.thunderFlag(), tick));
            }
        } else {
            flagAttempts.remove(target.dimension());
        }

        boolean rainChanged = Float.compare(before.rain(), desired.rain()) != 0;
        boolean thunderChanged = Float.compare(before.thunder(), desired.thunder()) != 0;
        if (rainChanged) target.setRainLevel(desired.rain());
        if (thunderChanged) target.setThunderLevel(desired.thunder());
        if (!rainChanged && !thunderChanged) return;

        // Only send when intensity actually changes. Stable weather produces zero periodic weather packets.
        boolean toggled = before.raining() != desired.raining();
        for (ServerPlayer player : target.players()) {
            if (player.serverLevel() != target) continue;
            if (toggled) sendFlag(player, desired);
            if (rainChanged || toggled) send(player, ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, desired.rain());
            if (thunderChanged || toggled) send(player, ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, desired.thunder());
        }
    }

    public void requestResync(ServerPlayer player) {
        players.computeIfAbsent(player.getUUID(), ignored -> new Presence()).requested = true;
    }

    private void synchronizePlayers() {
        // Forge events plus a lightweight presence check cover Mohist plugin teleports
        // that bypass Forge's usual dimension-change event.
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Presence presence = players.computeIfAbsent(player.getUUID(), ignored -> new Presence());
            ResourceKey<Level> current = player.serverLevel().dimension();
            boolean changed = presence.player != player || !current.equals(presence.dimension) || presence.requested;
            presence.seen = tick;
            if (changed) {
                presence.player = player;
                presence.dimension = current;
                presence.requested = false;
                if (mode(player.serverLevel()) != WeatherConfig.Mode.UNMANAGED) {
                    sendSnapshot(player);
                    // A second snapshot two ticks later wins over delayed login/respawn level-info.
                    presence.followup = tick + 2;
                } else {
                    presence.followup = -1;
                }
            } else if (presence.followup >= 0 && tick >= presence.followup) {
                if (mode(player.serverLevel()) != WeatherConfig.Mode.UNMANAGED) sendSnapshot(player);
                presence.followup = -1;
            }
        }
        players.values().removeIf(p -> p.seen != tick);
    }

    private static void sendSnapshot(ServerPlayer player) {
        WeatherState state = WeatherState.read(player.serverLevel());
        // START and STOP reset the client intensity to 0 and 1 respectively in 1.20.1.
        // Always follow immediately with the exact two strengths, in that order.
        sendFlag(player, state);
        send(player, ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, state.rain());
        send(player, ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, state.thunder());
    }

    private static void sendFlag(ServerPlayer player, WeatherState state) {
        send(player, state.raining() ? ClientboundGameEventPacket.START_RAINING
                : ClientboundGameEventPacket.STOP_RAINING, 0.0F);
    }

    private static void send(ServerPlayer player, ClientboundGameEventPacket.Type type, float value) {
        player.connection.send(new ClientboundGameEventPacket(type, value));
    }

    public void sleepFinished(ServerLevel level) {
        ServerLevel source = source();
        if (source == null || !config.skipWeatherOnSleep() || mode(level) == WeatherConfig.Mode.UNMANAGED
                || mode(level) == WeatherConfig.Mode.CLEAR || !source.isRaining()) return;
        applyTransition(source, schedule.skip(now()));
    }

    public int resyncAll() {
        ServerLevel source = source();
        if (source == null) return 0;
        synchronizeWorlds(source);
        int count = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (mode(player.serverLevel()) == WeatherConfig.Mode.UNMANAGED) continue;
            sendSnapshot(player);
            ++count;
        }
        return count;
    }

    public String status() {
        return "source=" + config.sourceDimension() + ", phase=" + schedule.phase() + ", event=" + schedule.activeName()
                + ", next=" + schedule.remainingSeconds(now()) + "s";
    }

    public String status(ServerLevel level) {
        WeatherState state = WeatherState.read(level);
        return dimension(level) + " | " + mode(level) + " | rain=" + state.rain()
                + " thunder=" + state.thunder() + " flag=" + state.rainFlag();
    }

    private ServerLevel source() { return server.getLevel(sourceKey); }
    private static String dimension(ServerLevel level) { return level.dimension().location().toString(); }
    private static long now() { return System.nanoTime() / 1_000_000L; }
}
