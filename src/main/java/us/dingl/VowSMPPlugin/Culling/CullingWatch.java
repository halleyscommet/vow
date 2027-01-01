package us.dingl.VowSMPPlugin.Culling;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/// players who are out can still play, but this tells the admins (over the webhook) when one of them messes with
/// someone who's still in. Nothing is blocked. Kills are reported by CullingManager.
public final class CullingWatch implements Listener {

    /// how close to someone who's in a trap or explosive has to be to get reported
    private static final double TRAP_RADIUS = 8;
    /// the same thing from the same player is only reported this often
    private static final long REPEAT_MS = 60_000L;

    private final CullingManager manager;
    private final Map<String, Long> lastReported = new HashMap<>();

    public CullingWatch(CullingManager manager) {
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !manager.state().isIn(victim.getUniqueId())) return;

        // the causing entity is whoever's behind it: the shooter of an arrow, whoever lit the TNT or hit the crystal
        Entity cause = event.getDamageSource().getCausingEntity();
        UUID attacker = null;
        if (cause instanceof Player player) {
            attacker = player.getUniqueId();
        } else if (cause instanceof Tameable pet) {
            attacker = pet.getOwnerUniqueId();
        }
        if (attacker == null || !manager.state().isOut(attacker)) return;

        String name = cause instanceof Player player ? player.getName() : "A pet of an eliminated player";
        report("hit:" + attacker + ":" + victim.getUniqueId(), "**" + DiscordWebhook.escape(name)
                + "** is out but hit **" + DiscordWebhook.escape(victim.getName()) + "**, who is still in.");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        Material type = block.getType();
        boolean trap = type == Material.TNT || type == Material.FIRE || type == Material.SOUL_FIRE
                || type == Material.COBWEB || type == Material.RESPAWN_ANCHOR
                || (Tag.BEDS.isTagged(type) && explodesBeds(block.getWorld()));
        if (trap) trap(event.getPlayer(), block.getLocation(), "placed " + pretty(type));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        EntityType type = event.getEntityType();
        if (event.getPlayer() == null || (type != EntityType.END_CRYSTAL && type != EntityType.TNT_MINECART)) return;
        trap(event.getPlayer(), event.getEntity().getLocation(), "placed " + pretty(type.getKey().getKey()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        Material bucket = event.getBucket();
        if (bucket != Material.LAVA_BUCKET && bucket != Material.POWDER_SNOW_BUCKET) return;
        trap(event.getPlayer(), event.getBlock().getLocation(), "emptied " + pretty(bucket));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (event.getPlayer() == null) return;
        trap(event.getPlayer(), event.getBlock().getLocation(), "started a fire");
    }

    /// blowing up an anchor or bed doesn't record who did it, so catch the click instead
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDetonate(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null
                || event.useInteractedBlock() == Event.Result.DENY) return;

        Material type = block.getType();
        boolean explodes = (type == Material.RESPAWN_ANCHOR && block.getWorld().getEnvironment() != World.Environment.NETHER)
                || (Tag.BEDS.isTagged(type) && explodesBeds(block.getWorld()));
        if (explodes) trap(event.getPlayer(), block.getLocation(), "set off " + pretty(type));
    }

    private static boolean explodesBeds(World world) {
        return world.getEnvironment() != World.Environment.NORMAL;
    }

    private void trap(Player player, Location at, String did) {
        CullingState state = manager.state();
        if (!state.isOut(player.getUniqueId())) return;

        for (Player near : at.getWorld().getPlayers()) {
            if (state.isIn(near.getUniqueId()) && near.getLocation().distanceSquared(at) <= TRAP_RADIUS * TRAP_RADIUS) {
                report("trap:" + player.getUniqueId() + ":" + did, "**" + DiscordWebhook.escape(player.getName())
                        + "** is out but " + did + " next to **" + DiscordWebhook.escape(near.getName())
                        + "**, who is still in (at " + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ()
                        + " in " + DiscordWebhook.escape(at.getWorld().getName()) + ").");
                return;
            }
        }
    }

    private static String pretty(Material type) {
        return pretty(type.getKey().getKey());
    }

    private static String pretty(String key) {
        return key.replace('_', ' ').toLowerCase(Locale.ROOT);
    }

    private void report(String key, String message) {
        long now = System.currentTimeMillis();
        Long last = lastReported.get(key);
        if (last != null && now - last < REPEAT_MS) return;
        lastReported.put(key, now);
        manager.webhook().send(":warning: " + message);
    }
}
