package fr.tfot.weather;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class WeatherConfigTest {
    static JsonObject defaults() {
        var stream = WeatherConfigTest.class.getResourceAsStream("/default-weathersettings-tfot.json");
        assertNotNull(stream);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void exactServerConfig() {
        var config = WeatherConfig.parse(defaults());
        assertEquals(WeatherConfig.Mode.SOURCE, config.mode("minecraft:overworld"));
        for (String id : new String[]{"equipage_islands", "quest_world", "zone_test"}) {
            assertEquals(WeatherConfig.Mode.SYNC, config.mode("thefortressofthievesnew:" + id));
        }
        for (String id : new String[]{"spawn_tuto", "monde_des_morts"}) {
            assertEquals(WeatherConfig.Mode.CLEAR, config.mode("thefortressofthievesnew:" + id));
        }
        assertEquals(WeatherConfig.Mode.CLEAR, config.mode("minecraft:the_nether"));
        assertEquals(WeatherConfig.Mode.CLEAR, config.mode("minecraft:the_end"));
        assertEquals(WeatherConfig.Mode.UNMANAGED, config.mode("other:unknown"));
        assertEquals(3, config.entries().size());
        var rain = config.entries().get(0);
        var thunder = config.entries().get(1);
        var calm = config.entries().get(2);
        assertEquals(50, rain.weight());
        assertEquals(35, thunder.weight());
        assertEquals(15, calm.weight());
        assertEquals(480, rain.duration());
        assertEquals(7200, thunder.clearDuration());
        assertEquals("oceanphysics sea calm_weather", calm.command());
        assertEquals(900, calm.duration());
        assertEquals(1800, calm.clearDuration());
        assertFalse(config.skipWeatherOnSleep());
    }

    @Test
    void wildcardAndPrecedence() {
        var json = defaults();
        json.getAsJsonArray("synchronizedDimensions").add("*");
        var config = WeatherConfig.parse(json);
        assertEquals(WeatherConfig.Mode.SYNC, config.mode("example:other"));
        assertEquals(WeatherConfig.Mode.CLEAR, config.mode("thefortressofthievesnew:spawn_tuto"));
        assertEquals(WeatherConfig.Mode.SOURCE, config.mode("minecraft:overworld"));
    }

    @Test
    void vanillaWeatherCommandsTargetSourceOnlyForSyncedWorlds() {
        var config = WeatherConfig.parse(defaults());
        assertEquals("minecraft:overworld", config.weatherCommandTarget("minecraft:overworld"));
        for (String id : new String[]{"equipage_islands", "quest_world", "zone_test"}) {
            assertEquals("minecraft:overworld", config.weatherCommandTarget("thefortressofthievesnew:" + id));
        }
        for (String id : new String[]{"spawn_tuto", "monde_des_morts"}) {
            assertNull(config.weatherCommandTarget("thefortressofthievesnew:" + id));
        }
        assertNull(config.weatherCommandTarget("minecraft:the_nether"));
        assertNull(config.weatherCommandTarget("minecraft:the_end"));
        assertEquals("other:unknown", config.weatherCommandTarget("other:unknown"));
    }

    @Test
    void weatherCommandTargetsHonorCustomSourceAndWildcardExclusions() {
        var json = defaults();
        json.addProperty("sourceDimension", "example:master");
        json.getAsJsonObject("weatherEntries").getAsJsonArray("weatherEntries").get(0)
                .getAsJsonObject().addProperty("world", "example:master");
        json.getAsJsonArray("synchronizedDimensions").add("*");
        var config = WeatherConfig.parse(json);
        assertEquals("example:master", config.weatherCommandTarget("example:master"));
        assertEquals("example:master", config.weatherCommandTarget("minecraft:overworld"));
        assertEquals("example:master", config.weatherCommandTarget("example:other"));
        assertNull(config.weatherCommandTarget("thefortressofthievesnew:spawn_tuto"));
    }

    @Test
    void sourceCannotBeExcluded() {
        var json = defaults();
        json.getAsJsonArray("clearDimensions").add("minecraft:overworld");
        assertThrows(IllegalArgumentException.class, () -> WeatherConfig.parse(json));
    }

    @Test
    void refusesInvalidIdsAndFractionalDurations() {
        var json = defaults();
        json.getAsJsonArray("clearDimensions").add("spawn tuto");
        assertThrows(IllegalArgumentException.class, () -> WeatherConfig.parse(json));
        final var second = defaults();
        second.getAsJsonObject("weatherEntries").getAsJsonArray("weatherEntries").get(0)
                .getAsJsonObject().getAsJsonObject("rain").addProperty("duration", 0.5);
        assertThrows(ArithmeticException.class, () -> WeatherConfig.parse(second));
    }
}
