package dev.lumenmc.saplingreplant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ConfigTest {
    @Test
    void defaultsAndBlank() {
        Config c = Config.parse("");
        assertTrue(c.enabled);
        assertEquals(20, c.checkIntervalTicks);
        assertEquals(40, c.replantDelayTicks);
        assertFalse(c.clamp());
    }

    @Test
    void outOfRangeValuesAreClamped() {
        Config c = Config.parse("{\"checkIntervalTicks\":0,\"replantDelayTicks\":-5,\"clearHeight\":9999,\"maxSpots\":0}");
        assertEquals(1, c.checkIntervalTicks);
        assertEquals(0, c.replantDelayTicks);
        assertEquals(128, c.clearHeight);
        assertEquals(1, c.maxSpots);
    }

    @Test
    void malformedThrows() {
        assertThrows(RuntimeException.class, () -> Config.parse("{oops"));
    }
}
