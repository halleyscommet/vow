package us.dingl.VowSMPPlugin.Culling;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import us.dingl.VowSMPPlugin.ConfigKey;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// the Culling Games: admins give players a tier, which sets their starting points. Killing another player who's
/// still in takes all their points and knocks them out. Dying any other way does nothing. It pauses itself at 2.
public final class CullingManager implements Listener {

    public static final int TIERS = 4;
    private static final int[] DEFAULT_TIER_POINTS = {40, 30, 20, 10};

    private final VowSMPPlugin plugin;
    private final CullingState state = new CullingState();
    private final DiscordWebhook webhook;

    public CullingManager(VowSMPPlugin plugin) {
        this.plugin = plugin;
        this.webhook = new DiscordWebhook(plugin);
        load();
    }

    /// for reading - change things through the methods here so they get saved
    public CullingState state() {
        return state;
    }

    public DiscordWebhook webhook() {
        return webhook;
    }

    /// false if it doesn't look like a Discord webhook
    public boolean setWebhook(String url) {
        if (!url.matches("https://(?:\\w+\\.)?discord(?:app)?\\.com/api/webhooks/\\d+/[\\w-]+")) return false;
        plugin.getConfig().set(ConfigKey.CULLING_WEBHOOK.getPath(), url);
        plugin.saveConfig();
        return true;
    }

    // tiers

    public int getTierPoints(int tier) {
        if (tier < 1 || tier > TIERS) return 0;
        return Math.max(0, plugin.getConfig().getInt(ConfigKey.CULLING_TIER_POINTS.getPath() + "." + tier,
                DEFAULT_TIER_POINTS[tier - 1]));
    }

    public int setTierPoints(int tier, int points) {
        int updated = Math.max(0, points);
        plugin.getConfig().set(ConfigKey.CULLING_TIER_POINTS.getPath() + "." + tier, updated);
        plugin.saveConfig();
        plugin.getCullingLeaderboard().refresh();
        return updated;
    }

    public void setTier(UUID id, int tier) {
        boolean wasPlaying = state.get(id) != null && state.get(id).playing();
        state.setTier(id, Math.min(tier, TIERS), this::getTierPoints);
        changed();
        if (!wasPlaying && state.isIn(id)) tellJoined(id);
    }

    // running the event

    public boolean start() {
        if (!state.start(this::getTierPoints)) return false;
        changed();
        broadcast("The Culling Games have begun!", NamedTextColor.DARK_RED);
        state.alive().forEach(this::tellJoined);
        playToAll(Sound.ENTITY_WITHER_SPAWN);
        return true;
    }

    public boolean stop() {
        if (!state.stop()) return false;
        changed();
        broadcast("The Culling Games have been stopped.", NamedTextColor.YELLOW);
        return true;
    }

    public boolean setPaused(boolean pause) {
        if (!state.setPaused(pause)) return false;
        changed();
        broadcast(pause ? "The Culling Games are paused." : "The Culling Games have resumed!", NamedTextColor.YELLOW);
        return true;
    }

    public boolean revive(UUID id) {
        if (!state.revive(id)) return false;
        changed();
        broadcast(plugin.getPlayerName(id) + " is back in the Culling Games!", NamedTextColor.GREEN);
        return true;
    }

    /// an admin taking someone out, e.g. for combat logging. recipient gets their points, or nobody if null
    public boolean eliminate(UUID victim, UUID recipient) {
        int points = state.eliminate(victim, recipient);
        if (points < 0) return false;
        broadcast(plugin.getPlayerName(victim) + " is out of the Culling Games!"
                + (recipient == null ? "" : " " + plugin.getPlayerName(recipient) + " takes " + points + " points."),
                NamedTextColor.RED);
        finishElimination();
        return true;
    }

    public boolean addPoints(UUID id, int change) {
        if (!state.addPoints(id, change)) return false;
        changed();
        return true;
    }

    /// for the shop
    public boolean spend(UUID id, int price) {
        if (!state.spend(id, price)) return false;
        changed();
        return true;
    }

    // deaths. MONITOR so vows that cancel the death have had their say first

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getPlayer();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim) || !state.isIn(victim.getUniqueId())) return;

        UUID victimId = victim.getUniqueId();
        UUID killerId = killer.getUniqueId();

        // they keep their points and stay in, and the admins hear about it
        if (state.isOut(killerId)) {
            webhook.send(":rotating_light: **" + DiscordWebhook.escape(killer.getName())
                    + "** is out of the Culling Games but killed **" + DiscordWebhook.escape(victim.getName())
                    + "**, who is still in. They keep their points.");
            victim.sendMessage(Component.text(killer.getName() + " is out of the Culling Games, so you're still in. "
                    + "An admin has been told.", NamedTextColor.YELLOW));
            return;
        }
        if (!state.countsAsKill(victimId, killerId)) return;

        int points = state.eliminate(victimId, killerId);
        broadcast(killer.getName() + " eliminated " + victim.getName() + " and took " + points + " points! "
                + state.alive().size() + " players left.", NamedTextColor.RED);
        playToAll(Sound.ENTITY_LIGHTNING_BOLT_THUNDER);
        finishElimination();
    }

    private void finishElimination() {
        CullingState.Outcome outcome = state.afterElimination();
        changed();

        List<String> left = state.entries().entrySet().stream()
                .filter(entry -> entry.getValue().playing() && !entry.getValue().out())
                .map(entry -> plugin.getPlayerName(entry.getKey()) + " (" + entry.getValue().points() + " points)")
                .toList();
        String names = DiscordWebhook.escape(String.join(" and ", left));

        if (outcome == CullingState.Outcome.PAUSED) {
            broadcast("Only 2 players remain. The Culling Games are paused!", NamedTextColor.GOLD);
            webhook.send(":pause_button: **Only 2 players remain in the Culling Games:** " + names
                    + ". The event is paused until an admin resumes it.");
        } else if (outcome == CullingState.Outcome.WINNER) {
            broadcast(plugin.getPlayerName(state.entries().entrySet().stream()
                    .filter(entry -> entry.getValue().playing() && !entry.getValue().out())
                    .findFirst().orElseThrow().getKey()) + " has won the Culling Games!", NamedTextColor.GOLD);
            webhook.send(":trophy: **" + names + " has won the Culling Games!**");
            playToAll(Sound.UI_TOAST_CHALLENGE_COMPLETE);
        }
    }

    private void tellJoined(UUID id) {
        Player player = Bukkit.getPlayer(id);
        if (player == null) return;
        player.sendMessage(Component.text("You're in the Culling Games with " + state.get(id).points()
                + " points. Die to another player who's in and you're out.", NamedTextColor.GOLD));
    }

    private static void broadcast(String message, NamedTextColor color) {
        Bukkit.broadcast(Component.text(message, color, TextDecoration.BOLD));
    }

    private static void playToAll(Sound sound) {
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.playSound(online, sound, SoundCategory.MASTER, 0.6f, 1f);
        }
    }

    // config

    private void changed() {
        save();
        plugin.getCullingLeaderboard().refresh();
    }

    private void load() {
        String path = ConfigKey.CULLING_PLAYERS.getPath();
        ConfigurationSection players = plugin.getConfig().getConfigurationSection(path);
        if (players != null) {
            for (String key : players.getKeys(false)) {
                try {
                    state.restore(UUID.fromString(key), players.getInt(key + ".tier"),
                            players.getBoolean(key + ".playing"), players.getInt(key + ".points"),
                            players.getBoolean(key + ".out"));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("Ignoring invalid UUID in " + path + ": " + key);
                }
            }
        }
        state.restore(plugin.getConfig().getBoolean(ConfigKey.CULLING_ACTIVE.getPath()),
                plugin.getConfig().getBoolean(ConfigKey.CULLING_PAUSED.getPath()));
    }

    private void save() {
        Map<String, Object> players = new LinkedHashMap<>();
        state.entries().forEach((id, entry) -> {
            Map<String, Object> saved = new LinkedHashMap<>();
            saved.put("tier", entry.tier());
            saved.put("playing", entry.playing());
            saved.put("points", entry.points());
            saved.put("out", entry.out());
            players.put(id.toString(), saved);
        });
        plugin.getConfig().set(ConfigKey.CULLING_ACTIVE.getPath(), state.isActive());
        plugin.getConfig().set(ConfigKey.CULLING_PAUSED.getPath(), state.isPaused());
        plugin.getConfig().createSection(ConfigKey.CULLING_PLAYERS.getPath(), players);
        plugin.saveConfig();
    }
}
