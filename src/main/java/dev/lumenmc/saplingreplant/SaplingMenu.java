package dev.lumenmc.saplingreplant;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla chest window (works without any client mod) to manage the registered saplings: one item per spot (shift click removes it),
 * add the sapling you are looking at, turn the mod or the particles on and off, reload. Every click is cancelled and handled on the server.
 */
public final class SaplingMenu extends ChestMenu {
    private static final int SPOTS = 45;
    private static final int PREV = 45, ADD = 46, ENABLED = 47, INFO = 49, PARTICLES = 51, RELOAD = 52, NEXT = 53;

    private final ServerPlayer owner;
    private int page;

    private SaplingMenu(int id, Inventory inv, Container c, ServerPlayer owner) {
        super(MenuType.GENERIC_9x6, id, inv, c, 6);
        this.owner = owner;
        fill();
    }

    /** The menu without opening it (tests drive clicks on it directly). */
    public static SaplingMenu create(int id, Inventory inv, ServerPlayer p) {
        return new SaplingMenu(id, inv, new SimpleContainer(54), p);
    }

    public static int open(ServerPlayer p) {
        SimpleContainer c = new SimpleContainer(54);
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new SaplingMenu(id, inv, c, p),
                Component.translatableWithFallback("lumensaplingreplant.menu.title", "Sapling replant")));
        return 1;
    }

    private static Component plain(String key, String fallback, Object... args) {
        return Component.translatableWithFallback(key, fallback, args).withStyle(s -> s.withItalic(false));
    }

    private static ItemStack icon(Item item, Component name, List<Component> lore, boolean glint) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, name);
        if (!lore.isEmpty()) s.set(DataComponents.LORE, new ItemLore(lore));
        if (glint) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    private int pages() {
        return Math.max(1, (SaplingReplant.store().size() + SPOTS - 1) / SPOTS);
    }

    private void fill() {
        Container c = getContainer();
        c.clearContent();
        page = Math.max(0, Math.min(page, pages() - 1));
        SpotStore store = SaplingReplant.store();
        Config cfg = SaplingReplant.config();
        for (int i = 0; i < SPOTS; i++) {
            int index = page * SPOTS + i;
            if (index >= store.size()) break;
            Spot s = store.get(index);
            Item item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(s.sapling)).orElse(Items.OAK_SAPLING);
            Replanter.Status st = Replanter.status(SaplingReplant.level(owner.level().getServer(), s.dim), s, cfg);
            c.setItem(i, icon(item, Component.literal((index + 1) + ". " + s.x + " " + s.y + " " + s.z).withStyle(x -> x.withItalic(false)),
                    List.of(Component.literal(s.dim.replace("minecraft:", "")).withStyle(x -> x.withItalic(false)),
                            plain("lumensaplingreplant.status." + st.name().toLowerCase(), st.name()),
                            plain("lumensaplingreplant.menu.remove_hint", "Shift + click to remove")), false));
        }
        c.setItem(PREV, icon(Items.ARROW, plain("lumensaplingreplant.menu.prev", "Previous page"), List.of(), false));
        c.setItem(NEXT, icon(Items.ARROW, plain("lumensaplingreplant.menu.next", "Next page"), List.of(), false));
        c.setItem(ADD, icon(Items.OAK_SAPLING, plain("lumensaplingreplant.menu.add", "Add the sapling I am looking at"), List.of(), false));
        c.setItem(ENABLED, icon(cfg.enabled ? Items.EMERALD_BLOCK : Items.REDSTONE_BLOCK,
                plain(cfg.enabled ? "lumensaplingreplant.menu.enabled" : "lumensaplingreplant.menu.disabled", cfg.enabled ? "Replanting: ON" : "Replanting: OFF"), List.of(), cfg.enabled));
        c.setItem(PARTICLES, icon(Items.GLOWSTONE_DUST,
                plain(cfg.particles ? "lumensaplingreplant.menu.particles_on" : "lumensaplingreplant.menu.particles_off", cfg.particles ? "Particles: ON" : "Particles: OFF"), List.of(), cfg.particles));
        c.setItem(RELOAD, icon(Items.CLOCK, plain("lumensaplingreplant.menu.reload", "Reload config"), List.of(), false));
        c.setItem(INFO, icon(Items.PAPER, plain("lumensaplingreplant.menu.info", "%s spots, page %s/%s", store.size(), page + 1, pages()), List.of(), false));
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        if (player == owner && slot >= 0 && slot < 54) {
            var src = owner.createCommandSourceStack();
            Config cfg = SaplingReplant.config();
            if (slot < SPOTS) {
                if (input == ContainerInput.QUICK_MOVE) {
                    int index = page * SPOTS + slot;
                    if (index < SaplingReplant.store().size()) SaplingReplant.removeIndex(src, index + 1);
                }
            } else if (input == ContainerInput.PICKUP) {
                switch (slot) {
                    case PREV -> page = Math.max(0, page - 1);
                    case NEXT -> page = Math.min(pages() - 1, page + 1);
                    case ADD -> SaplingReplant.addLooking(src);
                    case ENABLED -> { cfg.enabled = !cfg.enabled; SaplingReplant.saveConfig(); }
                    case PARTICLES -> { cfg.particles = !cfg.particles; SaplingReplant.saveConfig(); }
                    case RELOAD -> SaplingReplant.reload(src);
                    default -> { }
                }
            }
            fill();
        }
        broadcastFullState();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack carried, net.minecraft.world.inventory.Slot slot) {
        return false;
    }
}
