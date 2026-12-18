package fr.tfot.weather;

import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.SleepFinishedTimeEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.file.Path;

@Mod(WeatherMod.MOD_ID)
public final class WeatherMod {
    public static final String MOD_ID = "weathersettingstfot";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static volatile WeatherController controller;

    public WeatherMod() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    public static boolean suppressDimensionCycle(ServerLevel level) {
        WeatherController current = controller;
        return current != null && current.suppressesCycle(level);
    }

    public static ServerLevel weatherCommandTarget(ServerLevel level) {
        WeatherController current = controller;
        return current != null && current.owns(level.getServer()) ? current.weatherCommandTarget(level) : level;
    }

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("weathersettings-tfot.json"); }

    private static boolean load(MinecraftServer server) {
        try {
            WeatherConfig config = WeatherConfig.load(file());
            WeatherController next = new WeatherController(server, config);
            next.start();
            controller = next;
            return true;
        } catch (Exception exception) {
            // Do not overwrite an invalid user configuration or replace a working controller.
            LOGGER.error("Cannot initialize Weather Settings TFOT from {}", file(), exception);
            return false;
        }
    }

    @SubscribeEvent
    public void started(ServerStartedEvent event) {
        controller = null;
        load(event.getServer());
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent event) {
        controller = null;
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        WeatherController current = controller;
        if (event.phase == TickEvent.Phase.END && current != null && current.owns(event.getServer())) current.tick();
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) { request(event); }
    @SubscribeEvent
    public void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) { request(event); }
    @SubscribeEvent
    public void respawn(PlayerEvent.PlayerRespawnEvent event) { request(event); }

    private void request(PlayerEvent event) {
        WeatherController current = controller;
        if (current != null && event.getEntity() instanceof ServerPlayer player && current.owns(player.getServer())) {
            current.requestResync(player);
        }
    }

    @SubscribeEvent
    public void sleep(SleepFinishedTimeEvent event) {
        WeatherController current = controller;
        if (current != null && event.getLevel() instanceof ServerLevel level && current.owns(level.getServer())) {
            current.sleepFinished(level);
        }
    }

    @SubscribeEvent
    public void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tfotweather").requires(source -> source.hasPermission(2))
                .then(Commands.literal("status").executes(context -> {
                    WeatherController current = controller;
                    if (current == null) {
                        context.getSource().sendFailure(Component.literal("Weather controller is inactive. Check the server log."));
                        return 0;
                    }
                    context.getSource().sendSuccess(() -> Component.literal(current.status()), false);
                    for (ServerLevel level : context.getSource().getServer().getAllLevels()) {
                        context.getSource().sendSuccess(() -> Component.literal(current.status(level)), false);
                    }
                    return 1;
                }))
                .then(Commands.literal("resync").executes(context -> {
                    WeatherController current = controller;
                    if (current == null) {
                        context.getSource().sendFailure(Component.literal("Weather controller is inactive."));
                        return 0;
                    }
                    int players = current.resyncAll();
                    context.getSource().sendSuccess(() -> Component.literal("Weather synchronized for " + players + " player(s)."), false);
                    return players;
                }))
                .then(Commands.literal("reload").requires(source -> source.hasPermission(4)).executes(context -> {
                    if (!load(context.getSource().getServer())) {
                        context.getSource().sendFailure(Component.literal("Invalid weather config. See server log; previous config retained."));
                        return 0;
                    }
                    context.getSource().sendSuccess(() -> Component.literal("Weather config reloaded."), true);
                    return 1;
                })));
    }
}
