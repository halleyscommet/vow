package us.dingl.VowSMPPlugin.Vows.Impl;

import io.papermc.paper.event.entity.EntityInsideBlockEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import us.dingl.VowSMPPlugin.VowSMPPlugin;
import us.dingl.VowSMPPlugin.Vows.TntMinecartBan;
import us.dingl.VowSMPPlugin.Vows.TurtleMasterBan;
import us.dingl.VowSMPPlugin.Vows.Vow;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/// moves through cobwebs at full speed. In exchange, 8 hearts instead of 10, and no Turtle Master
/// (see TurtleMasterBan) or TNT minecarts (see TntMinecartBan).
///
/// Players move client-side, so cancelling the slowdown on the server isn't enough - their own game would still
/// slow them. So cobwebs they're likely to touch soon (see WebPredictor) are sent to their client as air, with a
/// cobweb block display (that only they can see) in the same spot so they still look like webs. Everyone else sees
/// the real webs.
///
/// Displays can't be clicked, so swinging at a hidden web, or right-clicking one with a block, turns it back into a
/// real web for them - they can break it or build against it. It's hidden again a couple of seconds after they stop.
/// While they hold a block, each hidden web also gets an interaction entity (a clickable hitbox nothing collides with),
/// so their crosshair stops on it like a real web and their game never tries to place a block inside it. Only while
/// holding a block, because the hitbox also swallows right-clicks - eating or throwing pearls at a web would fail.
public class BigghastVow extends Vow implements TurtleMasterBan.Banned, TntMinecartBan.Banned {

    private static final double HEALTH_PENALTY = -4.0;
    /// a hidden web stays hidden this long after it last looked likely, so a wobble in the prediction
    /// doesn't flick it back to a real web just as they reach it
    private static final int HOLD_TICKS = 10;
    /// how long a web they swung at or clicked stays real for them after the last swing or click
    private static final int REVEAL_TICKS = 40;
    private static final BlockData AIR = Material.AIR.createBlockData();
    private static final BlockData COBWEB = Material.COBWEB.createBlockData();

    private final NamespacedKey healthKey;
    private final WebPredictor predictor = new WebPredictor();
    /// webs each holder currently sees as air
    private final Map<UUID, Map<Location, HiddenWeb>> hidden = new HashMap<>();
    /// webs each holder swung at or clicked, and the tick they get hidden again
    private final Map<UUID, Map<Location, Integer>> revealed = new HashMap<>();
    /// the tick each holder last hit an entity - that swing was at the entity, not a web
    private final Map<UUID, Integer> lastAttackTick = new HashMap<>();

    /// a web shown to its holder as air, with the display standing in for it
    private static final class HiddenWeb {
        BlockDisplay display;
        /// only while they're holding a block, otherwise null
        Interaction hitbox;
        /// the tick it stops being hidden unless it looks likely again before then
        int keepUntil;

        void discard() {
            if (display != null) display.remove();
            if (hitbox != null) hitbox.remove();
        }
    }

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

    /// runs before the swing that goes with it, so onSwing knows to leave the webs alone.
    /// Hitting a web's hitbox means they're starting to break the web.
    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Player player = event.getPlayer();
        if (!has(player)) return;
        Location web = webWithHitbox(player, event.getAttacked());
        if (web != null) {
            event.setCancelled(true);
            reveal(player, web);
            return;
        }
        lastAttackTick.put(player.getUniqueId(), Bukkit.getCurrentTick());
    }

    /// right-clicking a web's hitbox - makes it real so their next click builds against it
    @EventHandler
    public void onInteractHitbox(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (!has(player)) return;
        Location web = webWithHitbox(player, event.getRightClicked());
        if (web != null) {
            event.setCancelled(true);
            reveal(player, web);
        }
    }

    /// the web this entity is the hitbox of, if it's one of this player's
    private Location webWithHitbox(Player player, Entity entity) {
        if (!(entity instanceof Interaction)) return null;
        Map<Location, HiddenWeb> mine = hidden.get(player.getUniqueId());
        if (mine == null) return null;
        for (Map.Entry<Location, HiddenWeb> entry : mine.entrySet()) {
            if (entity.equals(entry.getValue().hitbox)) return entry.getKey();
        }
        return null;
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

    /// if they're looking at a web within reach, makes it real for them
    private void revealTargetedWeb(Player player) {
        AttributeInstance range = player.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        Location eye = player.getEyeLocation();
        // not ignoring passable blocks, so webs (no hitbox) stop the ray the way they stop a crosshair
        RayTraceResult hit = player.getWorld().rayTraceBlocks(eye, eye.getDirection(),
                range == null ? 4.5 : range.getValue(), FluidCollisionMode.NEVER, false);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlock().getType() != Material.COBWEB) return;
        reveal(player, hit.getHitBlock().getLocation());
    }

    /// makes this web real for them for the next REVEAL_TICKS
    private void reveal(Player player, Location web) {
        UUID id = player.getUniqueId();
        revealed.computeIfAbsent(id, k -> new HashMap<>()).put(web, Bukkit.getCurrentTick() + REVEAL_TICKS);

        Map<Location, HiddenWeb> mine = hidden.get(id);
        HiddenWeb was = mine == null ? null : mine.remove(web);
        if (was != null) {
            was.discard();
            // right away, so the rest of this click lands on it
            player.sendBlockChange(web, COBWEB);
        }
    }

    private void hideWebs() {
        int now = Bukkit.getCurrentTick();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!has(player)) continue;
            UUID id = player.getUniqueId();

            Map<Location, Integer> shown = revealed.get(id);
            if (shown != null) {
                shown.values().removeIf(until -> until <= now);
                if (shown.isEmpty()) revealed.remove(id);
            }

            Map<Location, HiddenWeb> mine = hidden.computeIfAbsent(id, k -> new HashMap<>());
            for (Location web : predictor.likelyWebs(player)) {
                if (shown != null && shown.containsKey(web)) continue;
                HiddenWeb entry = mine.computeIfAbsent(web, k -> new HiddenWeb());
                // a display is dropped with its chunk, since it isn't saved
                if (entry.display == null || !entry.display.isValid()) entry.display = spawnDisplay(player, web);
                entry.keepUntil = now + HOLD_TICKS;
            }

            boolean holdingBlock = isBlock(player.getInventory().getItemInMainHand())
                    || isBlock(player.getInventory().getItemInOffHand());
            Map<Location, BlockData> changes = new HashMap<>();
            for (Iterator<Map.Entry<Location, HiddenWeb>> it = mine.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Location, HiddenWeb> entry = it.next();
                Location web = entry.getKey();
                boolean sameWorld = web.getWorld().equals(player.getWorld());
                // still wanted, and still a web (not broken, chunk still there)
                if (sameWorld && entry.getValue().keepUntil > now && (shown == null || !shown.containsKey(web))
                        && web.isChunkLoaded() && web.getBlock().getType() == Material.COBWEB) {
                    // re-sent every tick, so a web the server re-sends (placed again, chunk reloaded) is hidden right away
                    changes.put(web, AIR);
                    updateHitbox(player, web, entry.getValue(), holdingBlock);
                    continue;
                }
                entry.getValue().discard();
                if (sameWorld) changes.put(web, web.getBlock().getBlockData());
                it.remove();
            }

            if (!changes.isEmpty()) player.sendMultiBlockChange(changes);
            if (mine.isEmpty()) hidden.remove(id);
        }
    }

    /// gives the web a hitbox while they hold a block, and takes it away when they don't
    private void updateHitbox(Player player, Location web, HiddenWeb entry, boolean holdingBlock) {
        boolean has = entry.hitbox != null && entry.hitbox.isValid();
        if (holdingBlock && !has) {
            entry.hitbox = spawnHitbox(player, web);
        } else if (!holdingBlock && entry.hitbox != null) {
            entry.hitbox.remove();
            entry.hitbox = null;
        }
    }

    /// a 1x1x1 hitbox filling the web's block, only this player can see (and so click)
    private Interaction spawnHitbox(Player player, Location web) {
        // interactions sit on the bottom middle of their box
        Interaction hitbox = web.getWorld().spawn(web.clone().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(1);
            i.setInteractionHeight(1);
            i.setVisibleByDefault(false);
            i.setPersistent(false);
        });
        player.showEntity(plugin, hitbox);
        return hitbox;
    }

    private static boolean isBlock(ItemStack item) {
        return !item.getType().isAir() && item.getType().isBlock();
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

    /// puts back every web hidden from them and clears everything tracked for them
    private void showWebs(Player player) {
        UUID id = player.getUniqueId();
        predictor.forget(id);
        revealed.remove(id);
        lastAttackTick.remove(id);
        Map<Location, HiddenWeb> mine = hidden.remove(id);
        if (mine == null) return;

        Map<Location, BlockData> changes = new HashMap<>();
        mine.forEach((web, entry) -> {
            entry.discard();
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
