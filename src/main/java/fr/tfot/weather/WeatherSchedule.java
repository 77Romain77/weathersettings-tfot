package fr.tfot.weather;

import java.util.List;
import java.util.Random;

/** Pure scheduler; no world reads/writes and no work until a deadline is due. */
public final class WeatherSchedule {
    public enum Phase { DISABLED, CLEAR, ACTIVE }
    public record Transition(Phase phase, WeatherConfig.WeatherEntry event, int seconds) {}

    private final WeatherConfig config;
    private final Random random;
    private final long totalWeight;
    private Phase phase = Phase.DISABLED;
    private WeatherConfig.WeatherEntry active;
    private WeatherConfig.WeatherEntry queued;
    private long dueMillis;

    public WeatherSchedule(WeatherConfig config, Random random) {
        this.config = config;
        this.random = random;
        totalWeight = config.entries().stream().mapToLong(WeatherConfig.WeatherEntry::weight).sum();
    }

    /** Keep the existing source weather on restart or reload. */
    public void start(long now, boolean raining, boolean thundering) {
        active = null;
        queued = null;
        if (!config.enableWeatherSchedule() || totalWeight == 0) {
            phase = Phase.DISABLED;
            dueMillis = Long.MAX_VALUE;
            return;
        }
        if (raining) {
            String command = thundering ? "weather thunder" : "weather rain";
            active = config.entries().stream()
                    .filter(e -> e.normalizedCommand().equals(command) || e.normalizedCommand().equals("minecraft:" + command))
                    .findFirst().orElseGet(this::choose);
            phase = Phase.ACTIVE;
            dueMillis = deadline(now, randomized(active.duration()));
        } else {
            queued = choose();
            phase = Phase.CLEAR;
            dueMillis = deadline(now, randomized(queued.clearDuration()));
        }
    }

    public Transition poll(long now) {
        if (phase == Phase.DISABLED || now < dueMillis) return null;
        if (phase == Phase.CLEAR) {
            active = queued == null ? choose() : queued;
            queued = null;
            phase = Phase.ACTIVE;
            int seconds = randomized(active.duration());
            dueMillis = deadline(now, seconds);
            return new Transition(phase, active, seconds);
        }
        return enterClear(now);
    }

    public Transition skip(long now) {
        if (phase == Phase.DISABLED) return new Transition(Phase.CLEAR, null, 600);
        return enterClear(now);
    }

    private Transition enterClear(long now) {
        WeatherConfig.WeatherEntry previous = active != null ? active : queued != null ? queued : choose();
        int seconds = randomized(previous.clearDuration());
        active = null;
        queued = null;
        phase = Phase.CLEAR;
        dueMillis = deadline(now, seconds);
        return new Transition(phase, previous, seconds);
    }

    private WeatherConfig.WeatherEntry choose() {
        long selection = random.nextLong(totalWeight);
        List<WeatherConfig.WeatherEntry> entries = config.entries();
        for (var entry : entries) {
            selection -= entry.weight();
            if (selection < 0) return entry;
        }
        throw new IllegalStateException("No weighted weather event");
    }

    private int randomized(int seconds) {
        int min = Math.max(1, (int) (seconds * 0.75));
        int max = Math.max(min, (int) (seconds * 1.25));
        return min + random.nextInt(max - min + 1);
    }

    private static long deadline(long now, int seconds) {
        return now + seconds * 1000L;
    }

    public Phase phase() { return phase; }
    public String activeName() { return active == null ? "-" : active.name(); }
    public long remainingSeconds(long now) {
        return phase == Phase.DISABLED ? -1 : Math.max(0, (dueMillis - now + 999) / 1000);
    }
}
