package us.dingl.VowSMPPlugin.Culling;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.TradeSelectEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.view.MerchantView;
import org.bukkit.persistence.PersistentDataType;
import us.dingl.VowSMPPlugin.ConfigKey;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// the point shop. Players right click a shop villager and get the trading screen. Points aren't items, so picking
/// a trade fills the payment slot with a stand-in price tag, which makes the item show up like any trade. Clicking
/// it spends the points and hands over a copy. Admins stock it from /vow admin (CullingMenus).
public final class CullingShop implements Listener {

    private static final int PAYMENT_SLOT = 0;
    private static final int RESULT_SLOT = 2;

    /// one thing for sale
    public record Listing(String id, ItemStack item, int price) {
    }

    /// someone's open shop. listings are what they were shown, in trade order
    private static final class Session {
        private final MerchantView view;
        private final List<Listing> listings;
        private int selected = -1;

        private Session(MerchantView view, List<Listing> listings) {
            this.view = view;
            this.listings = listings;
        }
    }

    private final VowSMPPlugin plugin;
    private final CullingManager manager;
    private final NamespacedKey villagerKey;
    private final List<Listing> listings = new ArrayList<>();
    /// saved entries that couldn't be read, kept so saving doesn't delete them
    private final List<Map<?, ?>> unreadable = new ArrayList<>();
    private final Map<UUID, Session> sessions = new HashMap<>();

    public CullingShop(VowSMPPlugin plugin, CullingManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.villagerKey = new NamespacedKey(plugin, "culling_shop");
        load();
    }

    // stock

    public List<Listing> getListings() {
        return List.copyOf(listings);
    }

    /// null if it's been removed
    public Listing getListing(String id) {
        return listings.stream().filter(listing -> listing.id().equals(id)).findFirst().orElse(null);
    }

    /// adds a copy of the item, stack size and all. False for things there should only be one of
    public boolean add(ItemStack item, int price) {
        if (item == null || item.isEmpty() || plugin.getMythicManager().getMythic(item) != null
                || plugin.getVowManager().isSoulbound(item)) return false;
        listings.add(new Listing(UUID.randomUUID().toString(), item.clone(), Math.max(1, price)));
        save();
        return true;
    }

    public void setPrice(String id, int price) {
        listings.replaceAll(listing -> listing.id().equals(id)
                ? new Listing(id, listing.item(), Math.max(1, price)) : listing);
        save();
    }

    public void remove(String id) {
        if (listings.removeIf(listing -> listing.id().equals(id))) save();
    }

    // villagers

    public void spawnVillager(Location location) {
        location.getWorld().spawn(location, Villager.class, villager -> {
            villager.customName(Component.text("Culling Shop", NamedTextColor.GOLD, TextDecoration.BOLD));
            villager.setCustomNameVisible(true);
            villager.setProfession(Villager.Profession.LIBRARIAN);
            villager.setAI(false);
            villager.setInvulnerable(true);
            villager.setSilent(true);
            villager.setCollidable(false);
            villager.setPersistent(true);
            villager.setRemoveWhenFarAway(false);
            villager.getPersistentDataContainer().set(villagerKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    /// only finds the ones in loaded chunks. Returns how many were removed
    public int removeVillagers() {
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                if (isShop(villager)) {
                    villager.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    private boolean isShop(Villager villager) {
        return villager.getPersistentDataContainer().has(villagerKey, PersistentDataType.BYTE);
    }

    /// invulnerable mobs can still be hit from creative, so cancel that too. /kill still works
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Villager villager && isShop(villager)
                && event.getCause() != EntityDamageEvent.DamageCause.KILL) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Villager villager) || !isShop(villager)) return;
        event.setCancelled(true); // no vanilla trading, name tags or leads
        if (event.getHand() == EquipmentSlot.HAND) open(event.getPlayer());
    }

    // the trading screen

    @SuppressWarnings("UnstableApiUsage")
    public void open(Player player) {
        if (!manager.state().isIn(player.getUniqueId())) {
            deny(player, manager.state().isOut(player.getUniqueId())
                    ? "You're out of the Culling Games."
                    : "The shop is only for players in the Culling Games.");
            return;
        }
        if (listings.isEmpty()) {
            deny(player, "The shop has nothing in it yet.");
            return;
        }

        List<Listing> shown = List.copyOf(listings);
        Merchant merchant = Bukkit.createMerchant();
        merchant.setRecipes(shown.stream().map(CullingShop::recipe).toList());
        MerchantView view = MenuType.MERCHANT.builder()
                .title(Component.text("Culling Shop"))
                .merchant(merchant)
                .checkReachable(false)
                .build(player);
        view.open();
        sessions.put(player.getUniqueId(), new Session(view, shown));
        player.sendMessage(Component.text("You have " + points(player) + " points. Pick a trade on the left, "
                + "then click the item on the right to buy it.", NamedTextColor.GOLD));
    }

    private int points(Player player) {
        CullingState.Entry entry = manager.state().get(player.getUniqueId());
        return entry == null ? 0 : entry.points();
    }

    private static MerchantRecipe recipe(Listing listing) {
        MerchantRecipe recipe = new MerchantRecipe(listing.item().clone(), Integer.MAX_VALUE);
        recipe.addIngredient(priceTag(listing.price()));
        return recipe;
    }

    /// stands in for the cost in the trade list. Nobody can have one, so the vanilla trade never happens
    private static ItemStack priceTag(int price) {
        ItemStack tag = new ItemStack(Material.SUNFLOWER, Math.min(price, 64));
        tag.editMeta(meta -> meta.displayName(Component.text(price + " Points", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false)));
        return tag;
    }

    private Session session(Player player, Inventory top) {
        Session session = sessions.get(player.getUniqueId());
        return session != null && session.view.getTopInventory().equals(top) ? session : null;
    }

    @EventHandler
    public void onSelect(TradeSelectEvent event) {
        Player player = (Player) event.getWhoClicked();
        Session session = session(player, event.getView().getTopInventory());
        if (session == null) return;

        // the server is about to move whatever's in the payment slots into their inventory
        clear(session);
        int index = event.getIndex();
        if (index < 0 || index >= session.listings.size()) {
            event.setCancelled(true);
            return;
        }
        session.selected = index;
        int price = session.listings.get(index).price();
        if (points(player) < price) {
            deny(player, "That costs " + price + " points and you have " + points(player) + ".");
        }
        // after the server is done handling the selection
        Bukkit.getScheduler().runTask(plugin, () -> showSelected(player, session));
    }

    /// the payment slot only holds a price tag, which nobody should end up with
    private static void clear(Session session) {
        Inventory top = session.view.getTopInventory();
        for (int slot = PAYMENT_SLOT; slot <= RESULT_SLOT; slot++) {
            top.setItem(slot, null);
        }
    }

    private void showSelected(Player player, Session session) {
        if (sessions.get(player.getUniqueId()) != session) return;
        Listing listing = session.listings.get(session.selected);
        int points = points(player);
        clear(session);
        if (points < listing.price()) {
            player.updateInventory();
            return;
        }
        session.view.getTopInventory().setItem(PAYMENT_SLOT, priceTag(listing.price()));

        ItemStack display = listing.item().clone();
        display.editMeta(meta -> {
            List<Component> lore = new ArrayList<>(meta.hasLore() ? meta.lore() : List.of());
            lore.add(Component.empty());
            lore.add(line("Click to buy for " + listing.price() + " points", NamedTextColor.GREEN));
            lore.add(line("You have " + points, NamedTextColor.GRAY));
            meta.lore(lore);
        });
        session.view.getTopInventory().setItem(RESULT_SLOT, display);
        player.updateInventory();
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /// nothing can be moved while the shop is open, and clicking the output slot buys
    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();
        Session session = session(player, event.getView().getTopInventory());
        if (session == null) return;
        event.setCancelled(true);

        ClickType click = event.getClick();
        if (event.getRawSlot() != RESULT_SLOT || session.selected < 0
                || (click != ClickType.LEFT && click != ClickType.RIGHT && click != ClickType.SHIFT_LEFT)) return;
        buy(player, session);
    }

    private void buy(Player player, Session session) {
        Listing shown = session.listings.get(session.selected);
        Listing listing = getListing(shown.id());
        if (listing == null || listing.price() != shown.price()) {
            deny(player, "The shop changed, open it again.");
            Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
            return;
        }
        if (!manager.spend(player.getUniqueId(), listing.price())) {
            deny(player, "You can't buy that. It costs " + listing.price() + " points.");
            return;
        }

        player.getInventory().addItem(listing.item().clone()).values()
                .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
        player.playSound(player, Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        player.sendMessage(Component.text("Bought for " + listing.price() + " points. You have "
                + points(player) + " left.", NamedTextColor.GREEN));
        // next tick, since changing inventories while the click is being handled gets undone
        Bukkit.getScheduler().runTask(plugin, () -> showSelected(player, session));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (session((Player) event.getWhoClicked(), event.getView().getTopInventory()) != null) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Player player = (Player) event.getPlayer();
        Session session = session(player, event.getView().getTopInventory());
        if (session == null) return;
        clear(session);
        sessions.remove(player.getUniqueId());
    }

    /// on disable, so an open shop doesn't hand back its price tag with nothing listening
    public void closeAll() {
        for (Map.Entry<UUID, Session> open : List.copyOf(sessions.entrySet())) {
            clear(open.getValue());
            Player player = Bukkit.getPlayer(open.getKey());
            if (player != null) player.closeInventory();
        }
        sessions.clear();
    }

    private static void deny(Player player, String message) {
        player.playSound(player, Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        player.sendMessage(Component.text(message, NamedTextColor.RED));
    }

    // config

    private void load() {
        for (Map<?, ?> saved : plugin.getConfig().getMapList(ConfigKey.CULLING_SHOP.getPath())) {
            try {
                ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode((String) saved.get("item")));
                listings.add(new Listing((String) saved.get("id"), item, ((Number) saved.get("price")).intValue()));
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Couldn't read a Culling Games shop item, leaving it in config: " + e);
                unreadable.add(saved);
            }
        }
    }

    private void save() {
        List<Map<?, ?>> saved = new ArrayList<>(unreadable);
        for (Listing listing : listings) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", listing.id());
            map.put("price", listing.price());
            map.put("item", Base64.getEncoder().encodeToString(listing.item().serializeAsBytes()));
            saved.add(map);
        }
        plugin.getConfig().set(ConfigKey.CULLING_SHOP.getPath(), saved);
        plugin.saveConfig();
    }
}
