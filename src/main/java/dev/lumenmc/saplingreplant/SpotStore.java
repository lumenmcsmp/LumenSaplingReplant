package dev.lumenmc.saplingreplant;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Ordered list of spots with O(1) lookup by position. Server thread only. */
public final class SpotStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final List<Spot> list = new ArrayList<>();
    private final Map<String, Spot> byKey = new HashMap<>();

    /** File format. */
    private static final class Data {
        List<Spot> spots = new ArrayList<>();
    }

    public int size() {
        return list.size();
    }

    public Spot get(int index) {
        return list.get(index);
    }

    public List<Spot> all() {
        return List.copyOf(list);
    }

    public Spot find(String dim, int x, int y, int z) {
        return byKey.get(Spot.key(dim, x, y, z));
    }

    /** False if that position is already registered. */
    public boolean add(Spot s) {
        if (byKey.putIfAbsent(s.key(), s) != null) return false;
        list.add(s);
        return true;
    }

    public Spot remove(String dim, int x, int y, int z) {
        Spot s = byKey.remove(Spot.key(dim, x, y, z));
        if (s != null) list.remove(s);
        return s;
    }

    /** Removes by 0-based index; null if out of range. */
    public Spot removeIndex(int index) {
        if (index < 0 || index >= list.size()) return null;
        Spot s = list.remove(index);
        byKey.remove(s.key());
        return s;
    }

    public int clear() {
        int n = list.size();
        list.clear();
        byKey.clear();
        return n;
    }

    public String toJson() {
        Data d = new Data();
        d.spots = new ArrayList<>(list);
        return GSON.toJson(d);
    }

    /** Parses the file text. Blank gives an empty store; malformed JSON throws. Invalid or duplicate entries are skipped. */
    public static SpotStore fromJson(String json) {
        SpotStore store = new SpotStore();
        Data d = json == null || json.isBlank() ? null : GSON.fromJson(json, Data.class);
        if (d == null || d.spots == null) return store;
        for (Spot s : d.spots) {
            if (s == null || s.dim == null || s.sapling == null) continue;
            s.readySince = -1; // Gson skips field initializers (no no-arg constructor), so reset the runtime state
            store.add(s);
        }
        return store;
    }
}
