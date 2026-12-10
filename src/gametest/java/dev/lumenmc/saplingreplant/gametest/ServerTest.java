package dev.lumenmc.saplingreplant.gametest;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.lumenmc.saplingreplant.Config;
import dev.lumenmc.saplingreplant.Replanter;
import dev.lumenmc.saplingreplant.SaplingMenu;
import dev.lumenmc.saplingreplant.SaplingReplant;
import dev.lumenmc.saplingreplant.Spot;
import dev.lumenmc.saplingreplant.SpotStore;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/** Headless server test (./gradlew runServerTest): real tick loop, exits non-zero on failure. */
public class ServerTest implements ModInitializer {
    private static final String OW = "minecraft:overworld";
    // Floor: grass at y=-61. Everything is built by hand so the test does not depend on the flat generator.
    private static final BlockPos A = new BlockPos(4, -60, 4);
    private static final BlockPos B = new BlockPos(7, -60, 4);
    private static final BlockPos C = new BlockPos(10, -60, 4);
    private static final BlockPos AIRY = new BlockPos(4, -40, 12);
    private static final BlockPos FAR = new BlockPos(1000, -60, 1000);

    private int ticks;
    private boolean failed;
    private final Map<Integer, Runnable> steps = new TreeMap<>();

    @Override
    public void onInitialize() {
        if (!Boolean.getBoolean("lumensaplingreplant.servertest")) return;
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void check(boolean ok, String what) {
        System.out.println("[ServerTest] " + (ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed = true;
    }

    private void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 2) server.overworld().setChunkForced(0, 0, true);
        if (ticks == 3) server.overworld().setChunkForced(1, 0, true);
        if (ticks == 4) server.overworld().setChunkForced(0, 1, true);
        if (ticks == 20) plan(server);
        Runnable r = steps.get(ticks);
        if (r == null) return;
        try {
            r.run();
        } catch (Throwable t) {
            t.printStackTrace();
            failed = true;
        }
        if (ticks >= last) {
            System.out.println("[ServerTest] " + (failed ? "FAILED" : "ALL OK"));
            server.halt(false);
            Runtime.getRuntime().halt(failed ? 1 : 0);
        }
    }

    private int last;

    private void at(int t, Runnable r) {
        steps.put(t, r);
        last = Math.max(last, t);
    }

    private boolean runs(MinecraftServer server, CommandSourceStack src, String command) {
        try {
            return server.getCommands().getDispatcher().execute(command, src) > 0;
        } catch (CommandSyntaxException e) {
            return false;
        }
    }

    private void plan(MinecraftServer server) {
        ServerLevel level = server.overworld();
        CommandSourceStack op = server.createCommandSourceStack();
        CommandSourceStack nobody = FakePlayer.get(level).createCommandSourceStack();
        Path dataFile = server.getWorldPath(LevelResource.ROOT).resolve("lumensaplingreplant.json");

        Config cfg = new Config();
        cfg.checkIntervalTicks = 2;
        cfg.replantDelayTicks = 3;
        cfg.clearHeight = 10;
        SaplingReplant.setConfig(cfg);

        // Floor and clean air for the test plots.
        for (int x = 2; x <= 12; x++) for (int z = 2; z <= 6; z++) {
            level.setBlock(new BlockPos(x, -61, z), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            for (int y = -60; y <= -45; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        }

        // --- registering ---------------------------------------------------------------------------------------
        check(!runs(server, nobody, "lumensaplingreplant list"), "a non-op cannot use the command");
        check(runs(server, op, "lumensaplingreplant add 4 -60 4 minecraft:spruce_sapling"), "add with coordinates and type");
        check(!runs(server, op, "lumensaplingreplant add 4 -60 4 minecraft:spruce_sapling"), "adding the same spot twice fails");
        check(!runs(server, op, "lumensaplingreplant add 7 -60 4"), "add on air without a type fails");
        check(!runs(server, op, "lumensaplingreplant add 7 -60 4 minecraft:stone"), "a non-sapling type is refused");
        level.setBlock(B, Blocks.OAK_SAPLING.defaultBlockState(), 3);
        check(runs(server, op, "lumensaplingreplant add 7 -60 4"), "add over a planted sapling reads its type");
        check(SaplingReplant.store().find(OW, 7, -60, 4).sapling.equals("minecraft:oak_sapling"), "type taken from the block");
        check(runs(server, op, "lumensaplingreplant add 10 -60 4 minecraft:birch_sapling"), "third spot");
        check(runs(server, op, "lumensaplingreplant add 4 -40 12 minecraft:oak_sapling"), "spot over thin air (no soil)");
        check(runs(server, op, "lumensaplingreplant add 1000 -60 1000 minecraft:oak_sapling"), "spot in an unloaded chunk");
        SaplingReplant.store().add(new Spot("nope:missing", 0, 0, 0, "minecraft:oak_sapling"));
        check(SaplingReplant.store().size() == 6, "six spots registered");
        check(runs(server, op, "lumensaplingreplant list"), "list works");
        check(Files.exists(dataFile), "data file written on change");
        try {
            check(SpotStore.fromJson(Files.readString(dataFile)).size() == 5, "data file round-trips (the injected unknown-dimension spot is not saved yet)");
        } catch (Exception e) {
            check(false, "read data file: " + e);
        }

        // --- replant after the tree is chopped ------------------------------------------------------------------
        // A: empty floor above grass -> sapling comes back after the delay.
        at(30, () -> check(level.getBlockState(A).is(Blocks.SPRUCE_SAPLING), "A: free spot gets its spruce sapling back"));

        // A grows (log takes the sapling's place): never touched while the tree stands.
        at(31, () -> level.setBlock(A, Blocks.OAK_LOG.defaultBlockState(), 3));
        at(45, () -> {
            check(level.getBlockState(A).is(Blocks.OAK_LOG), "A: standing trunk is never replaced");
            check(Replanter.status(level, SaplingReplant.store().find(OW, 4, -60, 4), SaplingReplant.config()) == Replanter.Status.OCCUPIED, "A: status occupied");
        });

        // Half-felled: base gone but a log still above it -> wait, no sapling under a trunk that cannot grow.
        at(46, () -> {
            level.setBlock(A, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(A.above(3), Blocks.OAK_LOG.defaultBlockState(), 3);
        });
        at(60, () -> {
            check(level.getBlockState(A).isAir(), "A: no sapling while a log is still above");
            check(Replanter.status(level, SaplingReplant.store().find(OW, 4, -60, 4), SaplingReplant.config()) == Replanter.Status.BLOCKED, "A: status blocked");
            level.setBlock(A.above(3), Blocks.AIR.defaultBlockState(), 3);
        });
        at(75, () -> check(level.getBlockState(A).is(Blocks.SPRUCE_SAPLING), "A: sapling returns once the trunk is fully gone"));

        // B: sapling standing = growing, left alone. Another block there (player's) stays too.
        at(76, () -> check(level.getBlockState(B).is(Blocks.OAK_SAPLING), "B: standing sapling untouched"));
        at(77, () -> level.setBlock(B, Blocks.STONE.defaultBlockState(), 3));
        at(90, () -> check(level.getBlockState(B).is(Blocks.STONE), "B: a foreign block is never overwritten"));

        // C: soil removed -> nothing planted; soil back -> planted.
        at(91, () -> level.setBlock(C.below(), Blocks.STONE.defaultBlockState(), 3));
        at(92, () -> level.setBlock(C, Blocks.AIR.defaultBlockState(), 3));
        at(100, () -> check(!level.getBlockState(C).is(Blocks.BIRCH_SAPLING), "C: no sapling on stone"));
        at(101, () -> level.setBlock(C.below(), Blocks.DIRT.defaultBlockState(), 3));
        at(115, () -> check(level.getBlockState(C).is(Blocks.BIRCH_SAPLING), "C: planted once the soil is valid"));

        // No soil / unloaded / unknown dimension.
        at(116, () -> {
            check(level.getBlockState(AIRY).isAir(), "airy spot stays empty");
            check(Replanter.status(level, SaplingReplant.store().find(OW, 4, -40, 12), SaplingReplant.config()) == Replanter.Status.NO_SOIL, "airy spot status no_soil");
            check(Replanter.status(level, SaplingReplant.store().find(OW, 1000, -60, 1000), SaplingReplant.config()) == Replanter.Status.UNLOADED, "far spot status unloaded");
            check(level.getChunkSource().getChunkNow(FAR.getX() >> 4, FAR.getZ() >> 4) == null, "scanning never loaded the far chunk");
        });

        // --- list management without aiming ---------------------------------------------------------------------
        at(117, () -> {
            check(runs(server, op, "lumensaplingreplant remove pos 4 -60 4"), "remove by coordinates");
            check(!runs(server, op, "lumensaplingreplant remove pos 4 -60 4"), "removing it again fails");
            check(SaplingReplant.store().find(OW, 4, -60, 4) == null, "spot is gone");
            check(!runs(server, op, "lumensaplingreplant remove 99"), "index out of range fails");
            Spot first = SaplingReplant.store().get(0);
            check(runs(server, op, "lumensaplingreplant remove 1"), "remove by list number");
            check(SaplingReplant.store().find(first.dim, first.x, first.y, first.z) == null, "list number 1 was that spot");
            check(!runs(server, op, "lumensaplingreplant clear"), "clear without confirm refuses");
            check(SaplingReplant.store().size() == 4, "four spots left");
            check(runs(server, op, "lumensaplingreplant clear confirm"), "clear confirm");
            check(SaplingReplant.store().size() == 0, "list empty");
            check(runs(server, op, "lumensaplingreplant list"), "empty list does not crash");
            try {
                check(SpotStore.fromJson(Files.readString(dataFile)).size() == 0, "data file updated after clear");
            } catch (Exception e) {
                check(false, "read data file: " + e);
            }
        });
        // Disabled: nothing happens.
        at(118, () -> {
            check(runs(server, op, "lumensaplingreplant add 4 -60 4 minecraft:acacia_sapling"), "re-add");
            Config off = new Config();
            off.enabled = false;
            off.checkIntervalTicks = 2;
            off.replantDelayTicks = 0;
            SaplingReplant.setConfig(off);
            level.setBlock(A, Blocks.AIR.defaultBlockState(), 3);
        });
        at(130, () -> check(level.getBlockState(A).isAir(), "disabled: no replanting"));
        at(131, () -> {
        {
            var gp = FakePlayer.get(level);
            SaplingMenu m = SaplingMenu.create(1, gp.getInventory(), gp);
            {
                SaplingReplant.store().add(new Spot(level.dimension().identifier().toString(), 30, -60, 6, "minecraft:oak_sapling"));
                int before = SaplingReplant.store().size();
                int last = before - 1;
                check(!m.getContainer().getItem(0).isEmpty() && m.getContainer().getItem(before).isEmpty(), "one item per spot, then empty slots (" + before + " spots)");
                boolean particles = SaplingReplant.config().particles;
                m.clicked(51, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, gp);
                check(SaplingReplant.config().particles != particles, "the particles button toggles it");
                m.clicked(51, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, gp);
                m.clicked(last, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, gp);
                check(SaplingReplant.store().size() == before, "a plain click on a spot removes nothing");
                m.clicked(last, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, gp);
                check(SaplingReplant.store().size() == before - 1, "shift click removes the spot");
                check(m.getCarried().isEmpty() && gp.getInventory().isEmpty(), "nothing can be taken out of the window");
            }
        }
        });
    }
}
