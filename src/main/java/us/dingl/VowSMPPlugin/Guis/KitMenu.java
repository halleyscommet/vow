package us.dingl.VowSMPPlugin.Guis;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BundleContents;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;
import us.dingl.VowSMPPlugin.Items.Durations;
import us.dingl.VowSMPPlugin.Items.LifeItem;
import us.dingl.VowSMPPlugin.Items.RitualItem;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/// one saved kit, shared by everyone in ALLOWED. The first time any of them opens this, their inventory is
/// saved as the kit for good. After that it shows the kit with a button that copies it into your inventory,
/// once per COOLDOWN_MS each. Only reachable through KitSubCommand.
/// Everything is kept in the main world's persistent data (level.dat) instead of the config, so it isn't
/// sitting somewhere readable - the kit is meant to be a secret. It's written to disk whenever the world saves.
public final class KitMenu implements Listener {

    private static final Set<String> ALLOWED = Set.of("_wolfhaley", "redr0s");
    private static final long COOLDOWN_MS = 24 * 60 * 60 * 1000L;

    /// player inventory slots: 0-8 hotbar, 9-35 main, 36-39 boots up to helmet, 40 offhand
    private static final int KIT_SIZE = 41;
    private static final int MENU_SIZE = 54;
    private static final int BUTTON_SLOT = 49;

    private final VowSMPPlugin plugin;
    /// the kit, as serialized items. Named blandly on purpose.
    private final NamespacedKey itemsKey;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        /// false on the run that saved the kit, which only shows it
        private boolean claimable;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public KitMenu(VowSMPPlugin plugin) {
        this.plugin = plugin;
        this.itemsKey = new NamespacedKey(plugin, "s0");
        // counts the cooldown down while someone has the menu open
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder holder) {
                    updateButton(player, holder);
                }
            }
        }, 20L, 20L);
    }

    public static boolean isAllowed(Player player) {
        return ALLOWED.contains(player.getName().toLowerCase(Locale.ROOT));
    }

    public void open(Player player) {
        ItemStack[] kit = loadKit();
        boolean claimable = kit != null;
        if (kit == null) {
            kit = saveKit(player);
            if (kit == null) return;
        }

        Holder holder = new Holder();
        holder.claimable = claimable;
        holder.inventory = Bukkit.createInventory(holder, MENU_SIZE, Component.text("Kit"));

        ItemStack filler = button(Material.GRAY_STAINED_GLASS_PANE, "", NamedTextColor.GRAY);
        for (int slot = 36; slot < MENU_SIZE; slot++) {
            holder.inventory.setItem(slot, filler);
        }
        for (int slot = 0; slot < KIT_SIZE; slot++) {
            holder.inventory.setItem(menuSlot(slot), kit[slot]);
        }
        updateButton(player, holder);
        player.openInventory(holder.inventory);
    }

    /// laid out like the inventory screen: main rows, then the hotbar, then helmet to boots and the offhand
    private static int menuSlot(int slot) {
        if (slot < 9) return slot + 27;
        if (slot < 36) return slot - 9;
        if (slot < 40) return 75 - slot;
        return 41;
    }

    // saving

    private static PersistentDataContainer storage() {
        return Bukkit.getWorlds().getFirst().getPersistentDataContainer();
    }

    /// null if no kit has been saved yet
    private ItemStack[] loadKit() {
        byte[] saved = storage().get(itemsKey, PersistentDataType.BYTE_ARRAY);
        if (saved == null) return null;
        return Arrays.copyOf(ItemStack.deserializeItemsFromBytes(saved), KIT_SIZE);
    }

    /// saves what the player is carrying as the kit, or returns null if there was nothing to save
    private ItemStack[] saveKit(Player player) {
        ItemStack[] kit = new ItemStack[KIT_SIZE];
        boolean empty = true;
        for (int slot = 0; slot < KIT_SIZE; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || item.isEmpty() || isSpecial(item)) continue;
            kit[slot] = withoutSpecials(item);
            empty = false;
        }
        if (empty) {
            player.sendMessage(Component.text("You have nothing to save as the kit.", NamedTextColor.RED));
            return null;
        }

        storage().set(itemsKey, PersistentDataType.BYTE_ARRAY, ItemStack.serializeItemsAsBytes(kit));
        player.sendMessage(Component.text("Saved your inventory as the kit.", NamedTextColor.GREEN));
        return kit;
    }

    /// one of a kind items (or ones worth a life) that claiming shouldn't be able to make more of
    private boolean isSpecial(ItemStack item) {
        return LifeItem.isLife(item)
                || new RitualItem().isRitualItem(item)
                || plugin.getMythicManager().getMythic(item) != null
                || plugin.getVowManager().isSoulbound(item);
    }

    /// a copy of the item, minus any special items inside it if it's a shulker box or bundle
    private ItemStack withoutSpecials(ItemStack item) {
        ItemStack copy = item.clone();

        ItemContainerContents container = copy.getData(DataComponentTypes.CONTAINER);
        if (container != null) {
            // specials leave an empty slot behind so everything else stays where it was
            List<ItemStack> inside = container.contents().stream()
                    .map(inner -> inner.isEmpty() || isSpecial(inner) ? ItemStack.empty() : withoutSpecials(inner))
                    .toList();
            copy.setData(DataComponentTypes.CONTAINER, ItemContainerContents.containerContents(inside));
        }

        BundleContents bundle = copy.getData(DataComponentTypes.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> inside = bundle.contents().stream()
                    .filter(inner -> !isSpecial(inner))
                    .map(this::withoutSpecials)
                    .toList();
            copy.setData(DataComponentTypes.BUNDLE_CONTENTS, BundleContents.bundleContents(inside));
        }
        return copy;
    }

    // claiming

    /// when this player can claim again, in epoch millis. Not stored on the player, where /data get would show it.
    private NamespacedKey readyAtKey(Player player) {
        return new NamespacedKey(plugin, "s1_" + player.getUniqueId());
    }

    /// how long until this player can claim the kit again, 0 if they can now
    public int remainingTicks(Player player) {
        return (int) Math.max(0, remaining(player) / 50);
    }

    private long remaining(Player player) {
        return storage().getOrDefault(readyAtKey(player), PersistentDataType.LONG, 0L) - System.currentTimeMillis();
    }

    private void claim(Player player) {
        ItemStack[] kit = loadKit();
        if (kit == null) return;

        storage().set(readyAtKey(player), PersistentDataType.LONG, System.currentTimeMillis() + COOLDOWN_MS);

        // everything goes in the slot it was saved from. If that's taken it goes wherever there's room, or on the floor
        PlayerInventory inventory = player.getInventory();
        List<ItemStack> displaced = new ArrayList<>();
        for (int slot = 0; slot < KIT_SIZE; slot++) {
            if (kit[slot] == null || kit[slot].isEmpty()) continue;
            ItemStack current = inventory.getItem(slot);
            if (current == null || current.isEmpty()) {
                inventory.setItem(slot, kit[slot]);
            } else {
                displaced.add(kit[slot]);
            }
        }
        for (ItemStack item : displaced) {
            inventory.addItem(item).values()
                    .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
        }
        player.playSound(player, Sound.ENTITY_ITEM_PICKUP, 1f, 1f);
    }

    private void updateButton(Player player, Holder holder) {
        long remaining = remaining(player);
        ItemStack button;
        if (!holder.claimable) {
            button = button(Material.WRITABLE_BOOK, "Kit saved", NamedTextColor.GREEN, "Run /vow kit again to claim it");
        } else if (remaining > 0) {
            button = button(Material.CLOCK, "On cooldown", NamedTextColor.RED,
                    "Ready in " + Durations.format((remaining + 999) / 1000));
        } else {
            button = button(Material.LIME_DYE, "Claim kit", NamedTextColor.GREEN,
                    "Copies the kit into your inventory", "24 hour cooldown");
        }
        holder.inventory.setItem(BUTTON_SLOT, button);
    }

    private static ItemStack button(Material type, String name, TextColor color, String... lore) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            meta.lore(Arrays.stream(lore)
                    .map(line -> Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false))
                    .toList());
            if (name.isEmpty()) meta.setHideTooltip(true);
        });
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Holder holder)) return;
        event.setCancelled(true);
        if (event.getRawSlot() != BUTTON_SLOT || !holder.claimable) return;

        Player player = (Player) event.getWhoClicked();
        if (remaining(player) > 0) return;
        claim(player);
        updateButton(player, holder);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Holder) event.setCancelled(true);
    }
}
