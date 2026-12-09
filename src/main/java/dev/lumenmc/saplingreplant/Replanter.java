package dev.lumenmc.saplingreplant;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;

/** The replanting rules, kept separate from commands and persistence. */
public final class Replanter {
    private Replanter() {}

    public enum Status {
        /** Chunk not loaded (or dimension missing): nothing is touched. */
        UNLOADED,
        /** A sapling is standing there, waiting to grow. */
        GROWING,
        /** Something else is there (a grown tree, a player's block): never touched. */
        OCCUPIED,
        /** Free, but a log is still above it (tree not fully felled). */
        BLOCKED,
        /** Free, but the block below cannot hold the sapling. */
        NO_SOIL,
        /** Free and valid: will be replanted. */
        READY
    }

    public static Block saplingBlock(String id) {
        Identifier ident = Identifier.tryParse(id);
        if (ident == null) return null;
        Block b = BuiltInRegistries.BLOCK.getValue(ident);
        return b instanceof SaplingBlock ? b : null;
    }

    public static Status status(ServerLevel level, Spot spot, Config cfg) {
        if (level == null) return Status.UNLOADED;
        BlockPos pos = new BlockPos(spot.x, spot.y, spot.z);
        if (!level.isInsideBuildHeight(pos)) return Status.UNLOADED;
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return Status.UNLOADED;
        BlockState at = level.getBlockState(pos);
        if (at.getBlock() instanceof SaplingBlock) return Status.GROWING;
        if (!at.isAir()) return Status.OCCUPIED;
        Block block = saplingBlock(spot.sapling);
        if (block == null || !block.defaultBlockState().canSurvive(level, pos)) return Status.NO_SOIL;
        if (logAbove(level, pos, cfg.clearHeight)) return Status.BLOCKED;
        return Status.READY;
    }

    /** Only reads loaded chunks (a trunk cannot be in an unloaded one while its base is loaded and ticking... and if it is, we wait). */
    private static boolean logAbove(ServerLevel level, BlockPos pos, int height) {
        BlockPos.MutableBlockPos p = pos.mutable();
        for (int dy = 1; dy <= height; dy++) {
            p.setY(pos.getY() + dy);
            if (!level.isInsideBuildHeight(p)) return false;
            if (level.getBlockState(p).is(BlockTags.LOGS)) return true;
        }
        return false;
    }

    /** One spot, one visit. Replants once it has been READY for the configured delay. */
    public static void visit(ServerLevel level, Spot spot, Config cfg) {
        Status s = status(level, spot, cfg);
        if (s != Status.READY) {
            spot.readySince = -1;
            return;
        }
        long now = level.getGameTime();
        if (spot.readySince < 0) spot.readySince = now;
        if (now - spot.readySince < cfg.replantDelayTicks) return;
        spot.readySince = -1;
        BlockPos pos = new BlockPos(spot.x, spot.y, spot.z);
        level.setBlock(pos, saplingBlock(spot.sapling).defaultBlockState(), Block.UPDATE_ALL);
        if (cfg.particles) {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5, 6, 0.25, 0.2, 0.25, 0.0);
        }
    }
}
