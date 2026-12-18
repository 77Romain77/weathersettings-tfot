package fr.tfot.weather;

import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class WeatherScheduleTest {
    private static final long NOW = 123456L;

    @Test
    void startupClearAndWeightedEvent() {
        var config = WeatherConfig.parse(WeatherConfigTest.defaults());
        var schedule = new WeatherSchedule(config, new Random(7));
        schedule.start(NOW, false, false);
        assertEquals(WeatherSchedule.Phase.CLEAR, schedule.phase());
        long due = NOW + 1000 * schedule.remainingSeconds(NOW);
        assertNull(schedule.poll(due - 1));
        var active = schedule.poll(due);
        assertEquals(WeatherSchedule.Phase.ACTIVE, active.phase());
        assertTrue(active.seconds() >= active.event().duration() * 0.75
                && active.seconds() <= active.event().duration() * 1.25);
        var clear = schedule.poll(due + 1000L * active.seconds());
        assertEquals(WeatherSchedule.Phase.CLEAR, clear.phase());
        assertEquals(active.event(), clear.event());
        assertTrue(clear.seconds() >= active.event().clearDuration() * 0.75
                && clear.seconds() <= active.event().clearDuration() * 1.25);
    }

    @Test
    void restartDuringRainPreservesRainPhase() {
        var config = WeatherConfig.parse(WeatherConfigTest.defaults());
        var schedule = new WeatherSchedule(config, new Random(4));
        schedule.start(NOW, true, false);
        assertEquals(WeatherSchedule.Phase.ACTIVE, schedule.phase());
        assertEquals("rain", schedule.activeName());
        assertNull(schedule.poll(NOW));
        var clear = schedule.skip(NOW + 1000);
        assertEquals(WeatherSchedule.Phase.CLEAR, clear.phase());
        assertEquals("rain", clear.event().name());
    }

    @Test
    void disabledScheduleNeverRunsAutomaticCommands() {
        var json = WeatherConfigTest.defaults();
        json.addProperty("enableWeatherSchedule", false);
        var schedule = new WeatherSchedule(WeatherConfig.parse(json), new Random(1));
        schedule.start(NOW, true, true);
        assertEquals(WeatherSchedule.Phase.DISABLED, schedule.phase());
        assertNull(schedule.poll(NOW + 100_000_000L));
    }

    @Test
    void weightedBoundariesAndZeroWeight() {
        var config = WeatherConfig.parse(WeatherConfigTest.defaults());
        for (long selection : new long[]{0, 49, 50, 84, 85, 99}) {
            var random = new Random() {
                @Override public long nextLong(long bound) { return selection; }
                @Override public int nextInt(int bound) { return 0; }
            };
            var schedule = new WeatherSchedule(config, random);
            schedule.start(NOW, false, false);
            var active = schedule.poll(NOW + schedule.remainingSeconds(NOW) * 1000);
            assertEquals(selection < 50 ? "rain" : selection < 85 ? "thunder" : "calm_sea", active.event().name());
        }
    }
}
