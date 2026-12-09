package dev.lumenmc.saplingreplant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpotStoreTest {
    private static Spot spot(int x) {
        return new Spot("minecraft:overworld", x, 64, 0, "minecraft:oak_sapling");
    }

    @Test
    void addRemoveAndOrder() {
        SpotStore s = new SpotStore();
        assertTrue(s.add(spot(1)));
        assertTrue(s.add(spot(2)));
        assertFalse(s.add(spot(1)), "duplicate position");
        assertTrue(s.add(new Spot("minecraft:the_nether", 1, 64, 0, "minecraft:oak_sapling")), "same xyz, other dimension");
        assertEquals(3, s.size());
        assertNotNull(s.remove("minecraft:overworld", 1, 64, 0));
        assertNull(s.remove("minecraft:overworld", 1, 64, 0));
        assertEquals(2, s.get(0).x);
        assertEquals(2, s.removeIndex(0).x);
        assertNull(s.removeIndex(5));
        assertNull(s.removeIndex(-1));
        assertEquals(1, s.clear());
        assertEquals(0, s.size());
    }

    @Test
    void jsonRoundTripKeepsOrderAndSkipsRuntimeState() {
        SpotStore s = new SpotStore();
        s.add(spot(3));
        s.add(spot(1));
        s.get(0).readySince = 99;
        String json = s.toJson();
        assertFalse(json.contains("readySince"));
        SpotStore back = SpotStore.fromJson(json);
        assertEquals(2, back.size());
        assertEquals(3, back.get(0).x);
        assertEquals(-1, back.get(0).readySince);
        assertNotNull(back.find("minecraft:overworld", 1, 64, 0));
    }

    @Test
    void blankAndBrokenEntries() {
        assertEquals(0, SpotStore.fromJson("").size());
        assertEquals(0, SpotStore.fromJson(null).size());
        assertEquals(0, SpotStore.fromJson("{}").size());
        assertEquals(1, SpotStore.fromJson("{\"spots\":[null,{\"x\":1},{\"dim\":\"a:b\",\"x\":1,\"y\":2,\"z\":3,\"sapling\":\"minecraft:oak_sapling\"}]}").size());
        assertThrows(RuntimeException.class, () -> SpotStore.fromJson("{not json"));
    }
}
