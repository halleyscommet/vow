package us.dingl.VowSMPPlugin.Vows.Impl;

import io.papermc.paper.event.entity.EntityInsideBlockEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import us.dingl.VowSMPPlugin.VowSMPPlugin;
import us.dingl.VowSMPPlugin.Vows.TntMinecartBan;
import us.dingl.VowSMPPlugin.Vows.TurtleMasterBan;
import us.dingl.VowSMPPlugin.Vows.Vow;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/// moves through cobwebs at full speed. In exchange, 8 hearts instead of 10, and no Turtle Master
/// (see TurtleMasterBan) or TNT minecarts (see TntMinecartBan).
///
/// Players move client-side, so cancelling the slowdown on the server isn't enough - their own game would still
/// slow them. So cobwebs right around them are sent to their client as air, with a cobweb block display (that only
/// they can see) in the same spot so they still look like webs. Everyone else sees the real webs.
///
/// Displays can't be clicked, so swinging at a hidden web, or right-clicking one with a block, turns it back into a
/// real web for them - they can break it or build against it. It's hidden again a couple of seconds after they stop.
public class BigghastVow extends Vow implements TurtleMasterBan.Banned, TntMinecartBan.Banned {

    private static final double HEALTH_PENALTY = -4.0;
    /// webs this close to their hitbox are hidden from them
    private static final double MARGIN = 2.0;
    /// how many ticks of their current movement to hide webs ahead of them, to cover ping and falling fast
    private static final double LOOKAHEAD_TICKS = 4.0;
    /// anything faster than this in a tick was a teleport, not movement
    private static final double MAX_MOVE_PER_TICK = 4.0;
    /// how long a web they swung at or clicked stays real for them after the last swing or click
    private static final int REVEAL_TICKS = 40;
    private static final BlockData AIR = Material.AIR.createBlockData();
    private static final BlockData COBWEB = Material.COBWEB.createBlockData();

    private final NamespacedKey healthKey;
    /// webs each holder currently sees as air, and the display standing in for each
    private final Map<UUID, Map<Location, BlockDisplay>> hidden = new HashMap<>();
    /// webs each holder swung at or clicked, and the tick they get hidden again
    private final Map<UUID, Map<Location, Integer>> revealed = new HashMap<>();
    /// the tick each holder last hit an entity - that swing was at the entity, not a web
    private final Map<UUID, Integer> lastAttackTick = new HashMap<>();
    /// where each holder was last tick, to tell which way they're moving
    private final Map<UUID, Location> lastLocation = new HashMap<>();

    public BigghastVow(VowSMPPlugin plugin) {
        super(plugin);
        healthKey = new NamespacedKey(plugin, "bigghast_health");

        // every tick - once a second would let them walk into a web before it's hidden
        Bukkit.getScheduler().runTaskTimer(plugin, this::hideWebs, 1L, 1L);
    }

    @Override
    public String id() {
        return "bigghast";
    }

    @Override
    public String name() {
        return "Bigghast vow";
    }

    @Override
    public String description() {
        return "You move through cobwebs without being slowed, "
                + "but you only have 8 hearts and can't use Turtle Master or TNT minecarts.";
    }

    @Override
    public Material icon() {
        return Material.COBWEB;
    }

    @Override
    public void onGain(Player player) {
        applyHealthPenalty(player);
    }

    @Override
    public void onLose(Player player) {
        removeHealthPenalty(player);
        showWebs(player);
    }

    @Override
    public void tick(Player player, int lives) {
        // something else (like /attribute) could have stripped it
        applyHealthPenalty(player);
    }

    @Override
    public void shutdown() {
        Bukkit.getOnlinePlayers().forEach(this::showWebs);
    }

    /// the server side of it - without this the server would still treat them as stuck (and break their fall)
    @EventHandler(ignoreCancelled = true)
    public void onInsideWeb(EntityInsideBlockEvent event) {
        if (event.getEntity() instanceof Player player && event.getBlock().getType() == Material.COBWEB && has(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // the modifier is saved with the player, so it's still there if they lost the vow while offline
        if (!has(event.getPlayer())) {
            removeHealthPenalty(event.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // their client forgets the fake blocks anyway
        showWebs(event.getPlayer());
    }

    /// runs before the swing that goes with it, so onSwing knows to leave the webs alone
    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent event) {
        if (has(event.getPlayer())) {
            lastAttackTick.put(event.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
        }
    }

    /// swinging at a hidden web (to break it) - also keeps it real while they're still mining it
    @EventHandler
    public void onSwing(PlayerArmSwingEvent event) {
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !has(player)) return;
        // they hit someone standing in or behind a web - hiding it is what let them
        if (lastAttackTick.getOrDefault(player.getUniqueId(), -1) == Bukkit.getCurrentTick()) return;
        revealTargetedWeb(player);
    }

    /// right-clicking a hidden web with a block, to build against it
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || !item.getType().isBlock() || !has(event.getPlayer())) return;
        revealTargetedWeb(event.getPlayer());
    }

    /// if they're looking at a web within reach, makes it real for them for the next REVEAL_TICKS
    private void revealTargetedWeb(Player player) {
        AttributeInstance range = player.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        Location eye = player.getEyeLocation();
        // not ignoring passable blocks, so webs (no hitbox) stop the ray the way they stop a crosshair
        RayTraceResult hit = player.getWorld().rayTraceBlocks(eye, eye.getDirection(),
                range == null ? 4.5 : range.getValue(), FluidCollisionMode.NEVER, false);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlock().getType() != Material.COBWEB) return;

        UUID id = player.getUniqueId();
        Location web = hit.getHitBlock().getLocation();
        revealed.computeIfAbsent(id, k -> new HashMap<>()).put(web, Bukkit.getCurrentTick() + REVEAL_TICKS);

        Map<Location, BlockDisplay> mine = hidden.get(id);
        BlockDisplay display = mine == null ? null : mine.remove(web);
        if (display != null) {
            display.remove();
            // right away, so the rest of this click lands on it
            player.sendBlockChange(web, COBWEB);
        }
    }

    private void hideWebs() {
        int now = Bukkit.getCurrentTick();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!has(player)) continue;
            UUID id = player.getUniqueId();

            Set<Location> webs = websAround(player);
            Map<Location, Integer> shown = revealed.get(id);
            if (shown != null) {
                shown.values().removeIf(until -> until <= now);
                if (shown.isEmpty()) revealed.remove(id);
                webs.removeAll(shown.keySet());
            }

            Map<Location, BlockDisplay> mine = hidden.computeIfAbsent(id, k -> new HashMap<>());
            Map<Location, BlockData> changes = new HashMap<>();
            // out of range, revealed, broken, or in a world they've left
            for (Iterator<Map.Entry<Location, BlockDisplay>> it = mine.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Location, BlockDisplay> entry = it.next();
                Location old = entry.getKey();
                if (webs.contains(old)) continue;
                entry.getValue().remove();
                if (old.getWorld().equals(player.getWorld())) changes.put(old, old.getBlock().getBlockData());
                it.remove();
            }
            for (Location web : webs) {
                // re-sent every tick, so a web the server re-sends (placed again, chunk reloaded) is hidden right away
                changes.put(web, AIR);
                BlockDisplay display = mine.get(web);
                // a display is dropped with its chunk, since it isn't saved
                if (display == null || !display.isValid()) mine.put(web, spawnDisplay(player, web));
            }

            if (!changes.isEmpty()) player.sendMultiBlockChange(changes);
            if (mine.isEmpty()) hidden.remove(id);
        }
    }

    /// a cobweb only this player can see, filling the block exactly like the real one
    private BlockDisplay spawnDisplay(Player player, Location web) {
        BlockDisplay display = web.getWorld().spawn(web, BlockDisplay.class, d -> {
            d.setBlock(COBWEB);
            d.setVisibleByDefault(false);
            // never saved, so a crash can't leave them lying around
            d.setPersistent(false);
        });
        player.showEntity(plugin, display);
        return display;
    }

    /// every cobweb in their hitbox grown by MARGIN, stretched ahead in the direction they're moving
    private Set<Location> websAround(Player player) {
        Location now = player.getLocation();
        Location last = lastLocation.put(player.getUniqueId(), now);
        Vector motion = last != null && last.getWorld().equals(now.getWorld())
                ? now.toVector().subtract(last.toVector())
                : new Vector();
        if (motion.length() > MAX_MOVE_PER_TICK) motion.zero();

        BoundingBox box = player.getBoundingBox().expand(MARGIN).expandDirectional(motion.multiply(LOOKAHEAD_TICKS));
        World world = player.getWorld();
        int minY = Math.max(world.getMinHeight(), (int) Math.floor(box.getMinY()));
        int maxY = Math.min(world.getMaxHeight() - 1, (int) Math.floor(box.getMaxY()));

        Set<Location> webs = new HashSet<>();
        for (int x = (int) Math.floor(box.getMinX()); x <= (int) Math.floor(box.getMaxX()); x++) {
            for (int z = (int) Math.floor(box.getMinZ()); z <= (int) Math.floor(box.getMaxZ()); z++) {
                // getBlockAt would load the chunk
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = minY; y <= maxY; y++) {
                    if (world.getBlockAt(x, y, z).getType() == Material.COBWEB) {
                        webs.add(new Location(world, x, y, z));
                    }
                }
            }
        }
        return webs;
    }

    /// puts back every web hidden from them and clears everything tracked for them
    private void showWebs(Player player) {
        UUID id = player.getUniqueId();
        lastLocation.remove(id);
        revealed.remove(id);
        lastAttackTick.remove(id);
        Map<Location, BlockDisplay> mine = hidden.remove(id);
        if (mine == null) return;

        Map<Location, BlockData> changes = new HashMap<>();
        mine.forEach((web, display) -> {
            display.remove();
            if (web.getWorld().equals(player.getWorld())) changes.put(web, web.getBlock().getBlockData());
        });
        if (!changes.isEmpty() && player.isOnline()) player.sendMultiBlockChange(changes);
    }

    private void applyHealthPenalty(Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth == null || maxHealth.getModifier(healthKey) != null) return;
        maxHealth.addModifier(new AttributeModifier(healthKey, HEALTH_PENALTY, AttributeModifier.Operation.ADD_NUMBER));
    }

    private void removeHealthPenalty(Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            maxHealth.removeModifier(healthKey);
        }
    }
}
