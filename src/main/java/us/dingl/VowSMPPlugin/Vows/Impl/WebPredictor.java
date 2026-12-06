package us.dingl.VowSMPPlugin.Vows.Impl;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/// guesses which cobwebs a player is about to touch, for BigghastVow.
///
/// Each tick it estimates their velocity from the last few positions (one tick on its own is noisy - move packets
/// arrive bunched up, so a player can look stopped one tick and twice as fast the next), then plays that movement
/// forward far enough to cover their ping, with gravity if they're falling. Where they'll be gets less certain the
/// further ahead it looks, so each predicted spot comes with a radius that grows over time. A web scores 1 if a
/// predicted hitbox touches it, falling to 0 at that spot's radius, and keeps its best score over the whole path.
/// Webs at or above {@link #CONFIDENCE} count as likely.
final class WebPredictor {

    /// positions kept for the velocity estimate - this many ticks of movement get averaged
    private static final int VELOCITY_WINDOW = 4;
    /// fewest ticks to look ahead
    private static final int MIN_LOOKAHEAD = 5;
    /// most ticks to look ahead, however bad their ping is
    private static final int MAX_LOOKAHEAD = 15;
    /// extra ticks on top of their ping - our packet goes out at the end of a tick, and their game reacts a tick later
    private static final int LOOKAHEAD_PADDING = 2;
    /// how far off the prediction can be right now, in blocks
    private static final double BASE_UNCERTAINTY = 1.0;
    /// how much further off it can get for each tick ahead - turning, stopping, sprinting
    private static final double UNCERTAINTY_PER_TICK = 0.3;
    /// how high a jump gets them by each tick, for players on the ground who could jump at any moment
    private static final double JUMP_RISE_PER_TICK = 0.42;
    private static final double JUMP_HEIGHT = 1.25;
    /// vanilla player gravity and air drag, per tick
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    /// faster than this between two ticks was a teleport, not movement
    private static final double MAX_MOVE_PER_TICK = 4.0;
    /// a web needs at least this score to count as likely
    static final double CONFIDENCE = 0.2;

    private final Map<UUID, Deque<Location>> history = new HashMap<>();

    /// call once a tick per player - records where they are, then returns the block locations of every
    /// cobweb they're likely to touch over the next few ticks
    Set<Location> likelyWebs(Player player) {
        Vector velocity = recordAndEstimate(player);
        int ticks = lookahead(player);
        boolean onGround = player.isOnGround();
        boolean falls = fallsNormally(player);
        if (onGround) velocity.setY(0);

        // where their hitbox should be each tick, and how far off that could be
        BoundingBox start = player.getBoundingBox();
        BoundingBox[] path = new BoundingBox[ticks + 1];
        double[] radius = new double[ticks + 1];
        BoundingBox area = start.clone();
        Vector offset = new Vector();
        Vector step = velocity.clone();
        for (int t = 0; t <= ticks; t++) {
            BoundingBox at = start.clone().shift(offset);
            // standing still or walking, they could jump into a web above them
            if (onGround) at.expand(0, 0, 0, 0, Math.min(JUMP_HEIGHT, JUMP_RISE_PER_TICK * t), 0);
            path[t] = at;
            radius[t] = BASE_UNCERTAINTY + UNCERTAINTY_PER_TICK * t;
            area.union(at.clone().expand(radius[t]));

            offset.add(step);
            if (falls) step.setY((step.getY() - GRAVITY) * DRAG);
        }

        World world = player.getWorld();
        int minY = Math.max(world.getMinHeight(), (int) Math.floor(area.getMinY()));
        int maxY = Math.min(world.getMaxHeight() - 1, (int) Math.floor(area.getMaxY()));
        Set<Location> webs = new HashSet<>();
        for (int x = (int) Math.floor(area.getMinX()); x <= (int) Math.floor(area.getMaxX()); x++) {
            for (int z = (int) Math.floor(area.getMinZ()); z <= (int) Math.floor(area.getMaxZ()); z++) {
                // getBlockAt would load the chunk
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = minY; y <= maxY; y++) {
                    if (world.getBlockAt(x, y, z).getType() != Material.COBWEB) continue;
                    // a web slows anyone whose hitbox overlaps its block at all
                    BoundingBox cell = new BoundingBox(x, y, z, x + 1, y + 1, z + 1);
                    if (score(cell, path, radius) >= CONFIDENCE) webs.add(new Location(world, x, y, z));
                }
            }
        }
        return webs;
    }

    void forget(UUID id) {
        history.remove(id);
    }

    /// best score along the path: 1 touching a predicted hitbox, down to 0 at that tick's radius
    private static double score(BoundingBox cell, BoundingBox[] path, double[] radius) {
        double best = 0;
        for (int t = 0; t < path.length; t++) {
            best = Math.max(best, 1 - distance(path[t], cell) / radius[t]);
            if (best >= 1) break;
        }
        return best;
    }

    /// gap between two boxes, 0 if they touch or overlap
    private static double distance(BoundingBox a, BoundingBox b) {
        double dx = Math.max(0, Math.max(a.getMinX() - b.getMaxX(), b.getMinX() - a.getMaxX()));
        double dy = Math.max(0, Math.max(a.getMinY() - b.getMaxY(), b.getMinY() - a.getMaxY()));
        double dz = Math.max(0, Math.max(a.getMinZ() - b.getMaxZ(), b.getMinZ() - a.getMaxZ()));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /// adds their position to the history and returns their average movement per tick over it
    private Vector recordAndEstimate(Player player) {
        Location now = player.getLocation();
        Deque<Location> past = history.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>());
        Location previous = past.peekLast();
        // a new world or a teleport - the old positions say nothing about where they're going
        if (previous != null && (!previous.getWorld().equals(now.getWorld())
                || previous.distanceSquared(now) > MAX_MOVE_PER_TICK * MAX_MOVE_PER_TICK)) {
            past.clear();
        }
        past.addLast(now);
        while (past.size() > VELOCITY_WINDOW + 1) past.removeFirst();

        if (past.size() < 2) return new Vector();
        return now.toVector().subtract(past.peekFirst().toVector()).multiply(1.0 / (past.size() - 1));
    }

    /// enough ticks to cover the round trip: their position reaches us late, and our blocks reach them late
    private static int lookahead(Player player) {
        int pingTicks = (int) Math.ceil(player.getPing() / 50.0);
        return Math.clamp(pingTicks + LOOKAHEAD_PADDING, MIN_LOOKAHEAD, MAX_LOOKAHEAD);
    }

    /// in the air and pulled down by normal gravity - otherwise their vertical movement is played forward as is
    private static boolean fallsNormally(Player player) {
        return !player.isOnGround() && !player.isFlying() && !player.isGliding() && !player.isSwimming()
                && !player.isInWater() && !player.isInsideVehicle() && !player.isClimbing()
                && !player.hasPotionEffect(PotionEffectType.LEVITATION)
                && !player.hasPotionEffect(PotionEffectType.SLOW_FALLING);
    }
}
