package fr.tfot.weather;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public record WeatherConfig(
        String sourceDimension,
        Set<String> synchronizedDimensions,
        Set<String> clearDimensions,
        boolean enableWeatherSchedule,
        boolean skipWeatherOnSleep,
        String clearWeatherCommand,
        List<WeatherEntry> entries) {

    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final int MAX_DURATION_SECONDS = 1_000_000;

    public enum Mode { SOURCE, SYNC, CLEAR, UNMANAGED }

    public record WeatherEntry(String name, String command, int weight, int duration, int clearDuration) {
        public String normalizedCommand() {
            return command.startsWith("/") ? command.substring(1).trim() : command;
        }
    }

    public Mode mode(String dimension) {
        if (sourceDimension.equals(dimension)) return Mode.SOURCE;
        if (clearDimensions.contains(dimension)) return Mode.CLEAR;
        if (synchronizedDimensions.contains("*") || synchronizedDimensions.contains(dimension)) return Mode.SYNC;
        return Mode.UNMANAGED;
    }

    /** The vanilla weather command's effective world, or null for a forced-clear world. */
    public String weatherCommandTarget(String dimension) {
        return switch (mode(dimension)) {
            case SYNC -> sourceDimension;
            case CLEAR -> null;
            default -> dimension;
        };
    }

    public static WeatherConfig load(Path file) throws IOException {
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            try (var defaults = WeatherConfig.class.getResourceAsStream("/default-weathersettings-tfot.json")) {
                if (defaults == null) throw new IOException("Missing default weather config resource");
                Files.copy(defaults, file);
            }
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            return parse(JsonParser.parseReader(reader).getAsJsonObject());
        }
    }

    public static WeatherConfig parse(JsonObject root) {
        String source = dimension(root.get("sourceDimension").getAsString(), false);
        Set<String> sync = dimensions(root.getAsJsonArray("synchronizedDimensions"), true);
        Set<String> clear = dimensions(root.getAsJsonArray("clearDimensions"), false);
        if (clear.contains(source)) throw new IllegalArgumentException("sourceDimension cannot be in clearDimensions");
        boolean enabled = root.has("enableWeatherSchedule") ? root.get("enableWeatherSchedule").getAsBoolean() : true;
        boolean sleep = root.getAsJsonObject("skipWeatherOnSleep").get("skipWeatherOnSleep").getAsBoolean();
        String clearCommand = command(root.getAsJsonObject("clearWeatherCommand").get("clearWeatherCommand").getAsString());
        List<WeatherEntry> entries = new ArrayList<>();
        JsonArray worlds = root.getAsJsonObject("weatherEntries").getAsJsonArray("weatherEntries");
        boolean foundSource = false;
        for (JsonElement element : worlds) {
            JsonObject world = element.getAsJsonObject();
            String id = dimension(world.get("world").getAsString(), false);
            if (!id.equals(source)) {
                throw new IllegalArgumentException("Only the source dimension may have scheduled weather entries: " + id);
            }
            if (foundSource) throw new IllegalArgumentException("Duplicate source weather entries: " + id);
            foundSource = true;
            for (var named : world.entrySet()) {
                if (named.getKey().equals("world")) continue;
                JsonObject event = named.getValue().getAsJsonObject();
                entries.add(new WeatherEntry(named.getKey(), command(event.get("command").getAsString()),
                        number(event, "weight", 0, Integer.MAX_VALUE),
                        number(event, "duration", 1, MAX_DURATION_SECONDS),
                        number(event, "clearDuration", 1, MAX_DURATION_SECONDS)));
            }
        }
        if (enabled && entries.stream().noneMatch(entry -> entry.weight() > 0)) {
            throw new IllegalArgumentException("Weather schedule requires at least one entry with positive weight");
        }
        return new WeatherConfig(source, Set.copyOf(sync), Set.copyOf(clear), enabled, sleep, clearCommand, List.copyOf(entries));
    }

    private static Set<String> dimensions(JsonArray array, boolean wildcard) {
        Set<String> result = new LinkedHashSet<>();
        for (JsonElement entry : array) result.add(dimension(entry.getAsString(), wildcard));
        return result;
    }

    private static String dimension(String text, boolean wildcard) {
        String value = text.trim();
        if (wildcard && value.equals("*")) return value;
        if (!DIMENSION.matcher(value).matches()) throw new IllegalArgumentException("Invalid dimension ID: " + value);
        return value;
    }

    private static String command(String text) {
        String value = text.trim();
        if (value.isEmpty() || value.equals("/") || value.contains("\n") || value.contains("\r")) {
            throw new IllegalArgumentException("Invalid weather command");
        }
        return value;
    }

    private static int number(JsonObject root, String field, int min, int max) {
        int n = root.get(field).getAsBigDecimal().intValueExact();
        if (n < min || n > max) throw new IllegalArgumentException(field + " must be between " + min + " and " + max);
        return n;
    }
}
