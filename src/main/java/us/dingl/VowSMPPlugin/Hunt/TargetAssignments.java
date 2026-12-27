package us.dingl.VowSMPPlugin.Hunt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/// who is tracking who. Nobody ever has themselves, and no two hunters ever share a target.
final class TargetAssignments {

    /// hunter -> target
    private final Map<UUID, UUID> targets = new LinkedHashMap<>();

    Map<UUID, UUID> view() {
        return Collections.unmodifiableMap(targets);
    }

    UUID targetOf(UUID hunter) {
        return targets.get(hunter);
    }

    /// null if nobody is tracking them
    UUID hunterOf(UUID target) {
        for (Map.Entry<UUID, UUID> entry : targets.entrySet()) {
            if (entry.getValue().equals(target)) return entry.getKey();
        }
        return null;
    }

    void clear() {
        targets.clear();
    }

    boolean remove(UUID hunter) {
        return targets.remove(hunter) != null;
    }

    /// replaces everything. The players are shuffled into one big loop and each gets the next one along,
    /// so everyone has exactly one target and is exactly one person's target. Needs at least 2 players.
    void roll(Collection<UUID> players) {
        if (players.size() < 2) throw new IllegalArgumentException("Need at least 2 players");
        List<UUID> order = new ArrayList<>(players);
        Collections.shuffle(order);
        targets.clear();
        for (int i = 0; i < order.size(); i++) {
            targets.put(order.get(i), order.get((i + 1) % order.size()));
        }
    }

    /// gives hunter this target. If someone else had it, they're moved to another target where possible,
    /// otherwise they end up without one. Returns the other hunters whose target changed.
    Set<UUID> assign(UUID hunter, UUID target) {
        if (hunter.equals(target)) throw new IllegalArgumentException("Can't track themselves");
        UUID old = targets.get(hunter);
        if (target.equals(old)) return Set.of();

        UUID displaced = hunterOf(target);
        targets.put(hunter, target);
        if (displaced == null) return Set.of();
        targets.remove(displaced);

        if (old != null && !old.equals(displaced)) {
            targets.put(displaced, old); // plain swap
            return Set.of(displaced);
        }

        // no swap possible, so give them any hunter who isn't being tracked (like one who's new to this)
        for (UUID free : targets.keySet()) {
            if (hunterOf(free) == null) {
                targets.put(displaced, free);
                return Set.of(displaced);
            }
        }

        // the only one left untracked is displaced themselves, so trade with a third hunter
        for (UUID third : targets.keySet()) {
            if (third.equals(hunter)) continue;
            targets.put(displaced, targets.put(third, displaced));
            return Set.of(displaced, third);
        }
        return Set.of(displaced);
    }
}
