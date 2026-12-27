package us.dingl.VowSMPPlugin.Hunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import us.dingl.VowSMPPlugin.ConfigKey;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/// the target event: everyone online is rolled another player, then while it's active each of them carries a
/// compass that points at their target and shows the coordinates while held. Targets are never told anything.
/// The compasses look after themselves: every tick() hands out missing ones and removes any that shouldn't be there.
public final class HuntManager implements Listener {

    private static final long TICK_INTERVAL = 10L;
    /// repointing rewrites the compass, which makes it bob in your hand, so only do it once they've moved this far
    private static final double REPOINT_DISTANCE = 4;

    private final VowSMPPlugin plugin;
    /// on the compass: uuids of whoever it was given to, and who it tracks
    private final NamespacedKey ownerKey;
    private final NamespacedKey targetKey;
    private final TargetAssignments assignments = new TargetAssignments();
    private boolean active;
    private BukkitTask task;

    public HuntManager(VowSMPPlugin plugin) {
        this.plugin = plugin;
        this.ownerKey = new NamespacedKey(plugin, "hunt_owner");
        this.targetKey = new NamespacedKey(plugin, "hunt_target");
        load();
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, TICK_INTERVAL, TICK_INTERVAL);
    }

    /// the event carries on after a restart, so the compasses stay where they are
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    // running the event

    public boolean isActive() {
        return active;
    }

    /// hunter -> target
    public Map<UUID, UUID> getTargets() {
        return assignments.view();
    }

    /// null if they don't have one
    public UUID getTarget(UUID hunter) {
        return assignments.targetOf(hunter);
    }

    /// null if nobody is tracking them
    public UUID getHunter(UUID target) {
        return assignments.hunterOf(target);
    }

    /// gives everyone online a new random target, replacing all the old ones.
    /// Returns false (and changes nothing) if there are fewer than 2 players or the compasses are out
    public boolean roll() {
        Collection<UUID> online = Bukkit.getOnlinePlayers().stream().map(Player::getUniqueId).toList();
        if (active || online.size() < 2) return false;
        assignments.roll(online);
        save();
        return true;
    }

    /// hands out or takes back the compasses. Returns false if that changed nothing (or nobody has a target)
    public boolean setActive(boolean enable) {
        if (active == enable || (enable && assignments.view().isEmpty())) return false;
        active = enable;
        save();
        tick();
        if (enable) assignments.view().keySet().forEach(this::tellHunter);
        return true;
    }

    /// null target takes theirs away. If someone else had this target they get moved to another one -
    /// returns those other hunters, who might have ended up with nobody
    public Set<UUID> setTarget(UUID hunter, UUID target) {
        UUID before = assignments.targetOf(hunter);
        Set<UUID> others = Set.of();
        if (target == null) {
            assignments.remove(hunter);
        } else {
            others = assignments.assign(hunter, target);
        }
        if (Objects.equals(before, target)) return others;

        save();
        if (active) {
            tick();
            tellHunter(hunter);
            others.forEach(this::tellHunter);
        }
        return others;
    }

    /// forgets every target. Returns false if the compasses are out or there were none
    public boolean clear() {
        if (active || assignments.view().isEmpty()) return false;
        assignments.clear();
        save();
        return true;
    }

    private void tellHunter(UUID hunterId) {
        Player hunter = Bukkit.getPlayer(hunterId);
        if (hunter == null) return;
        UUID target = assignments.targetOf(hunterId);
        hunter.sendMessage(target == null
                ? Component.text("You're no longer tracking anyone.", NamedTextColor.YELLOW)
                : Component.text("You're tracking ", NamedTextColor.GOLD)
                        .append(Component.text(plugin.getPlayerName(target), NamedTextColor.YELLOW))
                        .append(Component.text(". Hold your compass to see their coordinates.", NamedTextColor.GOLD)));
    }

    // the compass

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isDead()) update(player);
        }
    }

    /// makes sure they're carrying exactly the compass they should be, and shows the coordinates if it's in hand
    private void update(Player hunter) {
        UUID targetId = active ? assignments.targetOf(hunter.getUniqueId()) : null;
        PlayerInventory inventory = hunter.getInventory();
        boolean found = false;

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!isCompass(item)) continue;
            if (targetId == null || found || !isOwner(item, hunter)) {
                inventory.setItem(slot, null);
                continue;
            }
            found = true;
            if (isOutdated(item, targetId)) inventory.setItem(slot, createCompass(hunter, targetId));
        }

        ItemStack cursor = hunter.getItemOnCursor();
        if (isCompass(cursor)) {
            if (targetId == null || found || !isOwner(cursor, hunter)) {
                hunter.setItemOnCursor(null);
            } else {
                found = true;
            }
        }
        if (targetId == null) return;

        if (!found && !inventory.addItem(createCompass(hunter, targetId)).isEmpty()) {
            hunter.sendActionBar(Component.text("Make room in your inventory for your tracking compass", NamedTextColor.RED));
            return;
        }
        if (isHoldingCompass(hunter)) hunter.sendActionBar(coordinates(hunter, targetId));
    }

    private Component coordinates(Player hunter, UUID targetId) {
        Player target = Bukkit.getPlayer(targetId);
        if (target == null) {
            return Component.text(plugin.getPlayerName(targetId) + " is offline", NamedTextColor.RED);
        }
        Location loc = target.getLocation();
        Component text = Component.text(target.getName() + ": ", NamedTextColor.GOLD)
                .append(Component.text(loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ(), NamedTextColor.YELLOW));
        if (hunter.getWorld().equals(target.getWorld())) return text;
        // the needle just spins from another dimension, so say which one they're in
        return text.append(Component.text(" (" + dimension(target.getWorld()) + ")", NamedTextColor.GRAY));
    }

    private static String dimension(World world) {
        return switch (world.getEnvironment()) {
            case NETHER -> "in the Nether";
            case THE_END -> "in the End";
            case NORMAL -> "in the Overworld";
            default -> "in " + world.getName();
        };
    }

    private ItemStack createCompass(Player hunter, UUID targetId) {
        Player target = Bukkit.getPlayer(targetId);
        ItemStack item = new ItemStack(Material.COMPASS);
        item.editMeta(CompassMeta.class, meta -> {
            meta.customName(Component.text("Tracking " + plugin.getPlayerName(targetId), NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Hold it to see their coordinates", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(true);
            if (target != null) {
                meta.setLodestone(target.getLocation());
                meta.setLodestoneTracked(false);
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(ownerKey, PersistentDataType.STRING, hunter.getUniqueId().toString());
            pdc.set(targetKey, PersistentDataType.STRING, targetId.toString());
        });
        return item;
    }

    /// tracks someone else, or they've moved since it was last pointed
    private boolean isOutdated(ItemStack compass, UUID targetId) {
        CompassMeta meta = (CompassMeta) compass.getItemMeta();
        if (!targetId.toString().equals(meta.getPersistentDataContainer().get(targetKey, PersistentDataType.STRING))) return true;

        Player target = Bukkit.getPlayer(targetId);
        if (target == null) return false; // keeps pointing at where they were last seen
        Location pointedAt = meta.getLodestone();
        Location now = target.getLocation();
        return pointedAt == null || !now.getWorld().equals(pointedAt.getWorld())
                || pointedAt.distanceSquared(now) >= REPOINT_DISTANCE * REPOINT_DISTANCE;
    }

    private boolean isCompass(ItemStack item) {
        return item != null && item.getType() == Material.COMPASS && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(ownerKey, PersistentDataType.STRING);
    }

    private boolean isOwner(ItemStack compass, Player player) {
        return player.getUniqueId().toString().equals(
                compass.getItemMeta().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
    }

    /// true while the action bar belongs to the compass
    public boolean isHoldingCompass(Player player) {
        return active && (isCompass(player.getInventory().getItemInMainHand())
                || isCompass(player.getInventory().getItemInOffHand()));
    }

    // tick() replaces a compass that goes missing, so these stop the old ones from piling up

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isCompass(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isCompass);
    }

    /// left in a chest
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Inventory top = event.getInventory();
        for (int slot = 0; slot < top.getSize(); slot++) {
            if (isCompass(top.getItem(slot))) top.setItem(slot, null);
        }
    }

    /// clicking a lodestone would point it there instead
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (isCompass(event.getItem())) event.setUseItemInHand(Event.Result.DENY);
    }

    // config

    private void load() {
        active = plugin.getConfig().getBoolean(ConfigKey.HUNT_ACTIVE.getPath());
        String path = ConfigKey.HUNT_TARGETS.getPath();
        var section = plugin.getConfig().getConfigurationSection(path);
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            try {
                assignments.assign(UUID.fromString(key), UUID.fromString(section.getString(key, "")));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Ignoring invalid entry in " + path + ": " + key);
            }
        }
    }

    private void save() {
        Map<String, String> saved = new LinkedHashMap<>();
        assignments.view().forEach((hunter, target) -> saved.put(hunter.toString(), target.toString()));
        plugin.getConfig().set(ConfigKey.HUNT_ACTIVE.getPath(), active);
        plugin.getConfig().set(ConfigKey.HUNT_TARGETS.getPath(), saved);
        plugin.saveConfig();
    }
}
