package dev.lumenmc.saplingreplant;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings at config/lumensaplingreplant.json. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Master switch. */
    public boolean enabled = true;
    /** Each spot is looked at once every N ticks (checks are spread over the ticks, never all at once). */
    public int checkIntervalTicks = 20;
    /** A spot must stay free for this many ticks before the sapling comes back (lets drops and the chopper settle). */
    public int replantDelayTicks = 40;
    /**
     * Does not replant while a log is still in the column above the spot (up to this many blocks), so a half-felled trunk
     * never ends up with a sapling that cannot grow under it. 0 disables the check.
     */
    public int clearHeight = 40;
    /** Happy-villager particles when a sapling comes back. */
    public boolean particles = true;
    /** Most spots that can be registered. */
    public int maxSpots = 512;

    public String toJson() {
        return GSON.toJson(this);
    }

    public boolean clamp() {
        boolean changed = false;
        if (checkIntervalTicks < 1) { checkIntervalTicks = 1; changed = true; }
        if (checkIntervalTicks > 1200) { checkIntervalTicks = 1200; changed = true; }
        if (replantDelayTicks < 0) { replantDelayTicks = 0; changed = true; }
        if (clearHeight < 0) { clearHeight = 0; changed = true; }
        if (clearHeight > 128) { clearHeight = 128; changed = true; }
        if (maxSpots < 1) { maxSpots = 1; changed = true; }
        return changed;
    }

    /** Parses JSON; null/blank gives defaults. Throws on malformed JSON. */
    public static Config parse(String json) {
        Config c = json == null || json.isBlank() ? null : GSON.fromJson(json, Config.class);
        if (c == null) c = new Config();
        c.clamp();
        return c;
    }

    /** Reads the file (creating it with defaults if missing). On bad JSON keeps {@code fallback} and leaves the file alone. */
    public static Config load(Path file, Config fallback) {
        try {
            if (Files.exists(file)) return parse(Files.readString(file));
            Config c = new Config();
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(c));
            return c;
        } catch (IOException | RuntimeException e) {
            SaplingReplant.LOGGER.error("Could not read {}, keeping the previous settings", file, e);
            return fallback;
        }
    }
}
