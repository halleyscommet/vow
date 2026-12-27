package us.dingl.VowSMPPlugin.Items;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.help.HelpTopic;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/// A book that finds people. Right-click it to pick an online player from their heads; it turns into a
/// compass pointing at them and gives their coords. Once you're within FOUND_DISTANCE of them it turns back
/// into a book and recharges for COOLDOWN_MS. If they're in another dimension it flashes "Different world"
/// and stays a book with no cooldown - including if either of you changes dimension mid-hunt.
/// Handed out by TrackerCommand, which only ALLOWED can see.
public final class PlayerTracker implements Listener {

    private static final Set<String> ALLOWED = Set.of("_wolfhaley", "redr0s");
    /// same trick as GearMenu: Paper shows every command in /help, so the help topics are tied to a
    /// permission that's off for everyone and handed only to ALLOWED
    private static final String HELP_PERMISSION = "vow.tracker";
    private static final List<String> HELP_TOPICS = List.of("/tracker", "/vowsmpplugin:tracker");

    private static final double FOUND_DISTANCE = 20;
    private static final long COOLDOWN_MS = 10 * 60 * 1000L;
    private static final long TICK_INTERVAL = 10L;
    /// repointing rewrites the compass, which makes it bob in your hand, so only do it once they've moved this far
    private static final double REPOINT_DISTANCE = 4;

    private static final Component BOOK_NAME = Component.text("Player Tracker", NamedTextColor.GOLD)
            .decoration(TextDecoration.ITALIC, false);

    private final VowSMPPlugin plugin;
    private final NamespacedKey trackerKey;
    private final NamespacedKey readyAtKey;
    /// hunter -> who they're tracking
    private final Map<UUID, Track> tracks = new HashMap<>();
    private BukkitTask task;

    private static final class Track {
        final UUID target;
        final String targetName;
        Location pointedAt;

        Track(Player target) {
            this.target = target.getUniqueId();
            this.targetName = target.getName();
        }
    }

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private final List<UUID> players = new ArrayList<>();

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public PlayerTracker(VowSMPPlugin plugin) {
        this.plugin = plugin;
        this.trackerKey = new NamespacedKey(plugin, "player_tracker");
        this.readyAtKey = new NamespacedKey(plugin, "player_tracker_ready_at");

        PluginManager pm = plugin.getServer().getPluginManager();
        if (pm.getPermission(HELP_PERMISSION) == null) {
            pm.addPermission(new Permission(HELP_PERMISSION, PermissionDefault.FALSE));
        }
        Bukkit.getOnlinePlayers().forEach(this::grantHelp);
        // help topics are built once the server finishes starting, so wait a tick
        Bukkit.getScheduler().runTask(plugin, () -> HELP_TOPICS.forEach(name -> {
            HelpTopic topic = Bukkit.getHelpMap().getHelpTopic(name);
            if (topic != null) topic.amendCanSee(HELP_PERMISSION);
        }));
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, TICK_INTERVAL, TICK_INTERVAL);
    }

    /// stops every hunt and turns the compasses back into books, without a cooldown
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (UUID hunterId : tracks.keySet()) {
            Player hunter = Bukkit.getPlayer(hunterId);
            if (hunter != null) toBook(hunter, 0);
        }
        tracks.clear();
    }

    public static boolean isAllowed(Player player) {
        return ALLOWED.contains(player.getName().toLowerCase(Locale.ROOT));
    }

    /// how long the tracker book they're carrying has left to recharge (0 = ready). Empty if they have none.
    public OptionalInt remainingTicks(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (!isTracker(item)) continue;
            long remaining = item.getType() == Material.BOOK ? readyAt(item) - System.currentTimeMillis() : 0;
            return OptionalInt.of((int) Math.max(0, remaining / 50));
        }
        return OptionalInt.empty();
    }

    private void grantHelp(Player player) {
        if (isAllowed(player)) player.addAttachment(plugin, HELP_PERMISSION, true);
    }

    // items

    public ItemStack createBook(long readyAt) {
        ItemStack item = new ItemStack(Material.BOOK);
        item.editMeta(meta -> {
            meta.customName(BOOK_NAME);
            meta.lore(List.of(Component.text("Right-click to track a player", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(true);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(trackerKey, PersistentDataType.BYTE, (byte) 1);
            if (readyAt > 0) pdc.set(readyAtKey, PersistentDataType.LONG, readyAt);
        });
        return item;
    }

    private ItemStack createCompass(String targetName, Location pointAt) {
        ItemStack item = new ItemStack(Material.COMPASS);
        item.editMeta(CompassMeta.class, meta -> {
            meta.customName(Component.text("Tracking " + targetName, NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Get within " + (int) FOUND_DISTANCE + " blocks of them", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(true);
            meta.setLodestone(pointAt);
            meta.setLodestoneTracked(false);
            meta.getPersistentDataContainer().set(trackerKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    private boolean isTracker(ItemStack item) {
        return item != null && !item.isEmpty() && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(trackerKey, PersistentDataType.BYTE);
    }

    private long readyAt(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(readyAtKey, PersistentDataType.LONG, 0L);
    }

    /// swaps every tracker the player is carrying (should only be one) for a copy of replacement
    private void replaceTrackers(Player player, ItemStack replacement) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (isTracker(inventory.getItem(slot))) inventory.setItem(slot, replacement.clone());
        }
        if (isTracker(player.getItemOnCursor())) player.setItemOnCursor(replacement.clone());
    }

    private void toBook(Player hunter, long readyAt) {
        replaceTrackers(hunter, createBook(readyAt));
    }

    // using it

    @EventHandler
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (!isTracker(item)) return;
        event.setCancelled(true);
        Player player = event.getPlayer();

        if (item.getType() == Material.COMPASS) {
            Track track = tracks.get(player.getUniqueId());
            if (track != null) {
                // already hunting - just say where they are again
                Player target = Bukkit.getPlayer(track.target);
                if (target != null) announce(player, target);
                return;
            }
            // a leftover compass from a restart or a death - it's a book again
            toBook(player, readyAt(item));
        }

        long remaining = readyAt(item) - System.currentTimeMillis();
        if (remaining > 0) {
            player.sendActionBar(Component.text("Tracker recharging: " + formatTime(remaining), NamedTextColor.RED));
            return;
        }
        openMenu(player);
    }

    private void openMenu(Player player) {
        List<Player> others = Bukkit.getOnlinePlayers().stream()
                .filter(p -> !p.equals(player))
                .map(p -> (Player) p)
                .limit(54)
                .toList();
        if (others.isEmpty()) {
            player.sendActionBar(Component.text("No one else is online", NamedTextColor.RED));
            return;
        }

        Holder holder = new Holder();
        int size = Math.min(54, (others.size() + 8) / 9 * 9);
        Inventory inventory = Bukkit.createInventory(holder, size, Component.text("Track a player"));
        holder.inventory = inventory;

        for (Player other : others) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> {
                // an online player's profile already has their skin, so no lookup
                meta.setPlayerProfile(other.getPlayerProfile());
                meta.displayName(Component.text(other.getName(), NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(Component.text("Click to track", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
            });
            inventory.addItem(head);
            holder.players.add(other.getUniqueId());
        }
        player.openInventory(inventory);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getSlot();
        if (slot < 0 || slot >= holder.players.size()) return;

        Player hunter = (Player) event.getWhoClicked();
        Player target = Bukkit.getPlayer(holder.players.get(slot));
        hunter.closeInventory();
        if (target == null) {
            hunter.sendActionBar(Component.text("They went offline", NamedTextColor.RED));
            return;
        }
        startTracking(hunter, target);
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    private void startTracking(Player hunter, Player target) {
        // make sure they still have a ready tracker - the menu could have sat open for a while
        ItemStack tracker = null;
        for (ItemStack item : hunter.getInventory().getContents()) {
            if (isTracker(item) && item.getType() == Material.BOOK) {
                tracker = item;
                break;
            }
        }
        if (tracker == null || readyAt(tracker) > System.currentTimeMillis()) return;
        if (!hunter.getWorld().equals(target.getWorld())) {
            showDifferentWorld(hunter);
            return;
        }

        Track track = new Track(target);
        track.pointedAt = target.getLocation();
        tracks.put(hunter.getUniqueId(), track);
        replaceTrackers(hunter, createCompass(target.getName(), track.pointedAt));
        hunter.playSound(hunter.getLocation(), Sound.ITEM_LODESTONE_COMPASS_LOCK, 1f, 1f);
        announce(hunter, target);
    }

    private void showDifferentWorld(Player hunter) {
        hunter.showTitle(Title.title(Component.empty(), Component.text("Different world", NamedTextColor.RED),
                Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(500))));
    }

    /// their exact coords in chat
    private void announce(Player hunter, Player target) {
        Location loc = target.getLocation();
        hunter.sendMessage(Component.text(target.getName() + " is at ", NamedTextColor.GOLD)
                .append(Component.text(loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ(), NamedTextColor.YELLOW)));
    }

    // the hunt

    private void tick() {
        Iterator<Map.Entry<UUID, Track>> it = tracks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Track> entry = it.next();
            Player hunter = Bukkit.getPlayer(entry.getKey());
            Track track = entry.getValue();
            if (hunter == null) { // onQuit normally gets here first
                it.remove();
                continue;
            }

            Player target = Bukkit.getPlayer(track.target);
            if (target == null) {
                it.remove();
                toBook(hunter, 0);
                hunter.sendMessage(Component.text(track.targetName + " logged off - tracker reset", NamedTextColor.RED));
                continue;
            }

            Location targetLoc = target.getLocation();
            if (!hunter.getWorld().equals(target.getWorld())) { // one of you changed dimension - hunt's off, no cooldown
                it.remove();
                toBook(hunter, 0);
                showDifferentWorld(hunter);
                continue;
            }

            double distance = hunter.getLocation().distance(targetLoc);
            if (distance <= FOUND_DISTANCE) {
                it.remove();
                toBook(hunter, System.currentTimeMillis() + COOLDOWN_MS);
                hunter.playSound(hunter.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
                hunter.sendMessage(Component.text("You found " + target.getName() + ". Tracker recharging for "
                        + formatTime(COOLDOWN_MS), NamedTextColor.GOLD));
                continue;
            }

            if (track.pointedAt.getWorld() != targetLoc.getWorld()
                    || track.pointedAt.distanceSquared(targetLoc) >= REPOINT_DISTANCE * REPOINT_DISTANCE) {
                track.pointedAt = targetLoc;
                replaceTrackers(hunter, createCompass(target.getName(), targetLoc));
            }
            hunter.sendActionBar(Component.text(target.getName() + ": ", NamedTextColor.GOLD)
                    .append(Component.text(targetLoc.getBlockX() + ", " + targetLoc.getBlockY() + ", " + targetLoc.getBlockZ(),
                            NamedTextColor.YELLOW))
                    .append(Component.text(" (" + (int) distance + " blocks)", NamedTextColor.GRAY)));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        grantHelp(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // hunter leaving ends the hunt with no cooldown. A target leaving is picked up by tick()
        if (tracks.remove(event.getPlayer().getUniqueId()) != null) toBook(event.getPlayer(), 0);
    }

    private static String formatTime(long ms) {
        long seconds = (ms + 999) / 1000;
        return seconds >= 60 ? (seconds / 60) + "m " + (seconds % 60) + "s" : seconds + "s";
    }
}
