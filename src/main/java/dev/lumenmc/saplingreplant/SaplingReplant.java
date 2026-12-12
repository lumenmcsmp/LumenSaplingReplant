package dev.lumenmc.saplingreplant;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Registered coordinates get their sapling back by themselves once the tree that grew there has been chopped down.
 * Server-side only. Event-free: a staggered scan over the registered spots, O(spots / interval) per tick, never loads chunks.
 */
public final class SaplingReplant implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("lumensaplingreplant");
    /** The command as players type it (used in messages). */
    private static final String CMD = "lumen sapling";
    private static final String AREA = "sapling";
    private static final int PAGE = 8;
    private static final double REACH = 6.0;

    private static Path configFile;
    private static volatile Config config = new Config();
    private static SpotStore store = new SpotStore();
    private static Path dataFile;
    private static int cursor;

    public static Config config() {
        return config;
    }

    public static void setConfig(Config c) {
        config = c;
    }

    public static SpotStore store() {
        return store;
    }

    @Override
    public void onInitialize() {
        configFile = FabricLoader.getInstance().getConfigDir().resolve("lumensaplingreplant.json");
        config = Config.load(configFile, config);
        LOGGER.info("Replanting registered spots every {} ticks, after {} ticks free (enabled={})",
                config.checkIntervalTicks, config.replantDelayTicks, config.enabled);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            dataFile = server.getWorldPath(LevelResource.ROOT).resolve("lumensaplingreplant.json");
            store = load(dataFile);
            cursor = 0;
            LOGGER.info("{} sapling spots loaded", store.size());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());
        ServerTickEvents.END_SERVER_TICK.register(SaplingReplant::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, ctx, selection) -> {
            dispatcher.register(Commands.literal("lumen").then(root(AREA)));
        });
    }

    // ---- ticking -------------------------------------------------------------------------------------------------

    private static void tick(MinecraftServer server) {
        Config c = config;
        int n = store.size();
        if (!c.enabled || n == 0) return;
        // Spread the spots over checkIntervalTicks: each tick handles a slice, so a spot is visited once per interval.
        int slice = (n + c.checkIntervalTicks - 1) / c.checkIntervalTicks;
        for (int i = 0; i < slice && n > 0; i++) {
            if (cursor >= n) cursor = 0;
            Spot s = store.get(cursor++);
            Replanter.visit(level(server, s.dim), s, c);
        }
    }

    static ServerLevel level(MinecraftServer server, String dim) {
        Identifier id = Identifier.tryParse(dim);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    // ---- persistence ---------------------------------------------------------------------------------------------

    private static SpotStore load(Path file) {
        try {
            if (Files.exists(file)) return SpotStore.fromJson(Files.readString(file));
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Could not read {}; starting empty (the file is left untouched until the next change)", file, e);
        }
        return new SpotStore();
    }

    /** Writes the settings in use to the config file (after the menu changed one). */
    static void saveConfig() {
        if (configFile == null) return;
        try {
            Files.writeString(configFile, config.toJson());
        } catch (IOException e) {
            LOGGER.error("Could not save {}", configFile, e);
        }
    }

    public static void save() {
        if (dataFile == null) return;
        try {
            Path tmp = dataFile.resolveSibling(dataFile.getFileName() + ".tmp");
            Files.writeString(tmp, store.toJson());
            Files.move(tmp, dataFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("Could not save {}", dataFile, e);
        }
    }

    // ---- commands ------------------------------------------------------------------------------------------------

    private static LiteralArgumentBuilder<CommandSourceStack> root(String name) {
        return Commands.literal(name)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> SaplingMenu.open(ctx.getSource().getPlayerOrException()))
                .then(Commands.literal("gui").executes(ctx -> SaplingMenu.open(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("add")
                        .executes(ctx -> addLooking(ctx.getSource()))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> add(ctx.getSource(), BlockPosArgument.getBlockPos(ctx, "pos"), null))
                                .then(Commands.argument("sapling", IdentifierArgument.id())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggestResource(
                                                BuiltInRegistries.BLOCK.keySet().stream()
                                                        .filter(id -> BuiltInRegistries.BLOCK.getValue(id) instanceof SaplingBlock), b))
                                        .executes(ctx -> add(ctx.getSource(), BlockPosArgument.getBlockPos(ctx, "pos"),
                                                IdentifierArgument.getId(ctx, "sapling"))))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("index", IntegerArgumentType.integer(1))
                                .executes(ctx -> removeIndex(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "index"))))
                        .then(Commands.literal("pos")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> removePos(ctx.getSource(), BlockPosArgument.getBlockPos(ctx, "pos")))))
                        .then(Commands.literal("look").executes(ctx -> removeLooking(ctx.getSource()))))
                .then(Commands.literal("list")
                        .executes(ctx -> list(ctx.getSource(), 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(ctx -> list(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page")))))
                .then(Commands.literal("clear")
                        .executes(ctx -> {
                            ctx.getSource().sendFailure(Lang.msg(ctx.getSource(), "lumensaplingreplant.clear.confirm", store.size(), CMD));
                            return 0;
                        })
                        .then(Commands.literal("confirm").executes(ctx -> clear(ctx.getSource()))))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())));
    }

    private static String dimOf(CommandSourceStack src) {
        return src.getLevel().dimension().identifier().toString();
    }

    static int addLooking(CommandSourceStack src) {
        BlockPos pos = lookedAt(src);
        if (pos == null) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.look.none"));
            return 0;
        }
        return add(src, pos, null);
    }

    /** Registers pos. The sapling type comes from the block standing there unless given explicitly. */
    private static int add(CommandSourceStack src, BlockPos pos, Identifier given) {
        ServerLevel level = src.getLevel();
        Block there = level.getBlockState(pos).getBlock();
        Identifier id = given;
        if (id == null) {
            if (!(there instanceof SaplingBlock)) {
                src.sendFailure(Lang.msg(src, "lumensaplingreplant.add.nosapling", CMD));
                return 0;
            }
            id = BuiltInRegistries.BLOCK.getKey(there);
        }
        if (Replanter.saplingBlock(id.toString()) == null) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.add.unknown", id.toString()));
            return 0;
        }
        if (store.size() >= config.maxSpots) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.add.full", config.maxSpots));
            return 0;
        }
        String dim = dimOf(src);
        if (!store.add(new Spot(dim, pos.getX(), pos.getY(), pos.getZ(), id.toString()))) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.add.exists", pos.getX(), pos.getY(), pos.getZ()));
            return 0;
        }
        save();
        Identifier shown = id;
        src.sendSuccess(() -> Lang.msg(src, "lumensaplingreplant.add.ok", shown.getPath(), pos.getX(), pos.getY(), pos.getZ(), dim, store.size()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int removePos(CommandSourceStack src, BlockPos pos) {
        Spot s = store.remove(dimOf(src), pos.getX(), pos.getY(), pos.getZ());
        return removed(src, s, pos.getX(), pos.getY(), pos.getZ());
    }

    static int removeIndex(CommandSourceStack src, int oneBased) {
        Spot s = store.removeIndex(oneBased - 1);
        if (s == null) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.remove.range", oneBased, store.size()));
            return 0;
        }
        return removed(src, s, s.x, s.y, s.z);
    }

    private static int removeLooking(CommandSourceStack src) {
        BlockPos pos = lookedAt(src);
        if (pos == null) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.look.none"));
            return 0;
        }
        return removePos(src, pos);
    }

    private static int removed(CommandSourceStack src, Spot s, int x, int y, int z) {
        if (s == null) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.remove.none", x, y, z));
            return 0;
        }
        save();
        src.sendSuccess(() -> Lang.msg(src, "lumensaplingreplant.remove.ok", x, y, z, store.size()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int clear(CommandSourceStack src) {
        int n = store.clear();
        save();
        src.sendSuccess(() -> Lang.msg(src, "lumensaplingreplant.clear.ok", n), true);
        return n;
    }

    static int reload(CommandSourceStack src) {
        Config previous = config;
        config = Config.load(configFile, previous);
        if (config == previous) {
            src.sendFailure(Lang.msg(src, "lumensaplingreplant.reload.failed"));
            return 0;
        }
        src.sendSuccess(() -> Lang.msg(src, "lumensaplingreplant.reload.ok",
                config.checkIntervalTicks, config.replantDelayTicks, config.clearHeight), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int list(CommandSourceStack src, int page) {
        int n = store.size();
        if (n == 0) {
            src.sendSuccess(() -> Lang.msg(src, "lumensaplingreplant.list.empty", CMD), false);
            return Command.SINGLE_SUCCESS;
        }
        int pages = (n + PAGE - 1) / PAGE;
        int p = Math.min(page, pages);
        src.sendSuccess(() -> Lang.msg(src, "lumensaplingreplant.list.header", n, p, pages), false);
        MinecraftServer server = src.getServer();
        for (int i = (p - 1) * PAGE; i < Math.min(n, p * PAGE); i++) {
            Spot s = store.get(i);
            Replanter.Status st = Replanter.status(level(server, s.dim), s, config);
            String stText = Lang.tr(lang(src), "lumensaplingreplant.status." + st.name().toLowerCase());
            String name = s.sapling.startsWith("minecraft:") ? s.sapling.substring(10) : s.sapling;
            String line = Lang.tr(lang(src), "lumensaplingreplant.list.entry", i + 1, name, s.x, s.y, s.z, shortDim(s.dim), stText);
            // The click works from any dimension: it runs the removal in the spot's own dimension.
            String cmd = "/execute in " + s.dim + " run " + CMD + " remove pos " + s.x + " " + s.y + " " + s.z;
            MutableComponent remove = Component.literal(" [x]").withStyle(Style.EMPTY
                    .withColor(0xFF5555)
                    .withClickEvent(new ClickEvent.RunCommand(cmd))
                    .withHoverEvent(new HoverEvent.ShowText(Lang.msg(src, "lumensaplingreplant.list.remove.hover"))));
            src.sendSuccess(() -> Component.literal(line).append(remove), false);
        }
        return n;
    }

    private static String lang(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        return p == null ? null : p.clientInformation().language();
    }

    private static String shortDim(String dim) {
        return dim.startsWith("minecraft:") ? dim.substring(10) : dim;
    }

    /** The block the player is looking at (within reach), or null. */
    private static BlockPos lookedAt(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return null;
        HitResult hit = player.pick(REACH, 1.0F, false);
        return hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b.getBlockPos() : null;
    }
}
