package us.dingl.VowSMPPlugin.Culling;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntUnaryOperator;

/// the rules of the Culling Games, with no Bukkit in them. CullingManager handles saving and telling people.
public final class CullingState {

    /// one player. tier is set by an admin (0 = none), the rest only means something once they're playing
    public static final class Entry {
        int tier;
        boolean playing;
        int points;
        boolean out;

        public int tier() {
            return tier;
        }

        /// joined the event, whether or not they're still in it
        public boolean playing() {
            return playing;
        }

        public int points() {
            return points;
        }

        public boolean out() {
            return out;
        }
    }

    /// what an elimination led to
    public enum Outcome { NONE, PAUSED, WINNER }

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private boolean active;
    private boolean paused;

    public boolean isActive() {
        return active;
    }

    public boolean isPaused() {
        return paused;
    }

    public Map<UUID, Entry> entries() {
        return Collections.unmodifiableMap(entries);
    }

    /// null if they've never been given a tier
    public Entry get(UUID id) {
        return entries.get(id);
    }

    /// playing and not out yet
    public boolean isIn(UUID id) {
        Entry entry = entries.get(id);
        return active && entry != null && entry.playing && !entry.out;
    }

    public boolean isOut(UUID id) {
        Entry entry = entries.get(id);
        return active && entry != null && entry.playing && entry.out;
    }

    public List<UUID> alive() {
        return entries.keySet().stream().filter(this::isIn).toList();
    }

    /// for loading saved data
    void restore(UUID id, int tier, boolean playing, int points, boolean out) {
        Entry entry = new Entry();
        entry.tier = tier;
        entry.playing = playing;
        entry.points = Math.max(0, points);
        entry.out = out;
        entries.put(id, entry);
    }

    void restore(boolean active, boolean paused) {
        this.active = active;
        this.paused = active && paused;
    }

    /// 0 removes their tier. Someone given a tier mid-event joins it then, with that tier's points.
    /// Changing the tier of someone already playing doesn't touch their points
    public void setTier(UUID id, int tier, IntUnaryOperator startingPoints) {
        Entry entry = entries.get(id);
        if (entry == null) {
            if (tier <= 0) return;
            entry = new Entry();
            entries.put(id, entry);
        }
        entry.tier = Math.max(0, tier);

        if (active && !entry.playing && entry.tier > 0) {
            entry.playing = true;
            entry.out = false;
            entry.points = startingPoints.applyAsInt(entry.tier);
        } else if (!active && entry.tier == 0) {
            entries.remove(id);
        }
    }

    /// everyone with a tier joins with fresh points. False if it's already running or under 2 players have a tier
    public boolean start(IntUnaryOperator startingPoints) {
        if (active || entries.values().stream().filter(entry -> entry.tier > 0).count() < 2) return false;
        entries.values().removeIf(entry -> entry.tier == 0);
        for (Entry entry : entries.values()) {
            entry.playing = true;
            entry.out = false;
            entry.points = startingPoints.applyAsInt(entry.tier);
        }
        active = true;
        paused = false;
        return true;
    }

    public boolean stop() {
        if (!active) return false;
        active = false;
        paused = false;
        return true;
    }

    public boolean setPaused(boolean pause) {
        if (!active || paused == pause) return false;
        paused = pause;
        return true;
    }

    /// a kill only counts between two players who are both still in, while it isn't paused
    public boolean countsAsKill(UUID victim, UUID killer) {
        return !paused && killer != null && !killer.equals(victim) && isIn(victim) && isIn(killer);
    }

    /// takes someone out, handing their points to {@code recipient} (null = the points are gone).
    /// Returns the points they had, or -1 if they weren't in or the recipient isn't
    public int eliminate(UUID victim, UUID recipient) {
        if (!isIn(victim) || (recipient != null && (recipient.equals(victim) || !isIn(recipient)))) return -1;
        Entry entry = entries.get(victim);
        int points = entry.points;
        if (recipient != null) entries.get(recipient).points += points;
        entry.points = 0;
        entry.out = true;
        return points;
    }

    /// checked after every elimination. Down to 2 pauses it, down to 1 ends it
    public Outcome afterElimination() {
        int left = alive().size();
        if (left == 1) {
            active = false;
            paused = false;
            return Outcome.WINNER;
        }
        if (left == 2 && !paused) {
            paused = true;
            return Outcome.PAUSED;
        }
        return Outcome.NONE;
    }

    /// back in with no points - an admin adds whatever they should have
    public boolean revive(UUID id) {
        if (!isOut(id)) return false;
        Entry entry = entries.get(id);
        entry.out = false;
        entry.points = 0;
        return true;
    }

    /// never below 0. Returns false if they aren't playing or nothing changed
    public boolean addPoints(UUID id, int change) {
        Entry entry = entries.get(id);
        if (entry == null || !entry.playing) return false;
        int updated = (int) Math.clamp((long) entry.points + change, 0, Integer.MAX_VALUE);
        if (updated == entry.points) return false;
        entry.points = updated;
        return true;
    }

    /// false if they're out or can't afford it
    public boolean spend(UUID id, int price) {
        if (!isIn(id) || entries.get(id).points < price) return false;
        entries.get(id).points -= price;
        return true;
    }
}
