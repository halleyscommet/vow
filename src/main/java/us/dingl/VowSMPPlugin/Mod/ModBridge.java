package us.dingl.VowSMPPlugin.Mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import us.dingl.VowSMPPlugin.Guis.KitMenu;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.CooldownAbility;
import us.dingl.VowSMPPlugin.Items.PlayerTracker;
import us.dingl.VowSMPPlugin.Mythics.MythicManager.Mythic;
import us.dingl.VowSMPPlugin.Permissions;
import us.dingl.VowSMPPlugin.VowSMPPlugin;
import us.dingl.VowSMPPlugin.Vows.TrustingVow;
import us.dingl.VowSMPPlugin.Vows.Vow;

import java.nio.charset.StandardCharsets;
import java.util.*;

/// feeds the client mod (a separate project, "Vow SMP Mod"). Players
/// running it listen on CHANNEL and get a JSON snapshot twice a
/// second. Everything in it has to be something that player could already find out without op: their own
/// lives, vows and cooldowns, plus what's public (mythic holders, bounty tags, enabled leaderboards).
/// Another player's lives, vows and the like only go in the "admin" section, sent to vow.admin alone.
/// The mod's admin buttons just run /vow admin commands, so this never changes anything itself.
public final class ModBridge {

    /// the mod has the same name - change both together
    public static final String CHANNEL = "vowsmp:state";
    private static final long INTERVAL_TICKS = 10L;

    private final VowSMPPlugin plugin;
    private final CooldownAbility itemCooldowns;
    private final PlayerTracker tracker;
    private final KitMenu kitMenu;
    /// looking up an offline player's name reads their data file, so only do it once
    private final Map<UUID, String> names = new HashMap<>();

    public ModBridge(VowSMPPlugin plugin, CooldownAbility itemCooldowns, PlayerTracker tracker, KitMenu kitMenu) {
        this.plugin = plugin;
        this.itemCooldowns = itemCooldowns;
        this.tracker = tracker;
        this.kitMenu = kitMenu;
    }

    public void start() {
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        Bukkit.getScheduler().runTaskTimer(plugin, this::send, INTERVAL_TICKS, INTERVAL_TICKS);
    }

    private void send() {
        List<Player> listening = Bukkit.getOnlinePlayers().stream()
                .filter(p -> p.getListeningPluginChannels().contains(CHANNEL))
                .map(p -> (Player) p)
                .toList();
        if (listening.isEmpty()) return;

        Bukkit.getOnlinePlayers().forEach(p -> names.put(p.getUniqueId(), p.getName()));
        JsonObject shared = shared();
        for (Player player : listening) {
            JsonObject state = shared.deepCopy();
            addOwn(player, state);
            player.sendPluginMessage(plugin, CHANNEL, state.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /// the same for everyone
    private JsonObject shared() {
        JsonObject state = new JsonObject();
        state.add("bounty", names(plugin.getBountyManager().getHolders()));
        if (plugin.getLeaderboard().isEnabled()) {
            state.add("immortals", names(plugin.getPlayersNotYetKilled()));
            state.add("fallen", names(plugin.getKilledPlayers()));
        }
        if (plugin.getKillsLeaderboard().isEnabled()) {
            JsonArray kills = new JsonArray();
            plugin.getPlayerKills().entrySet().stream()
                    .filter(e -> e.getValue() > 0)
                    .sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed())
                    .forEach(e -> {
                        JsonObject line = new JsonObject();
                        line.addProperty("name", name(e.getKey()));
                        line.addProperty("kills", e.getValue());
                        kills.add(line);
                    });
            state.add("kills", kills);
        }
        return state;
    }

    private void addOwn(Player player, JsonObject state) {
        UUID id = player.getUniqueId();

        if (player.hasPermission(Permissions.LIVES)) {
            state.addProperty("lives", plugin.getPlayerLives(id));
            state.addProperty("maxLives", VowSMPPlugin.MAX_LIVES);
        }

        JsonArray vows = new JsonArray();
        Set<UUID> trusted = new LinkedHashSet<>();
        for (Vow vow : plugin.getVowManager().getVows(id)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", vow.id());
            entry.addProperty("name", vow.name());
            entry.addProperty("description", vow.description());
            Component status = vow.actionBarStatus(player);
            if (status != null) entry.add("status", json(status));
            vows.add(entry);
            if (vow instanceof TrustingVow trusting) trusted.addAll(trusting.trustList().getTrusted(id));
        }
        state.add("vows", vows);
        state.addProperty("vowSlots", plugin.getVowManager().getSlots(id));
        state.add("trusted", names(trusted));

        if (player.hasPermission(Permissions.MYTHICS)) {
            JsonArray mythics = new JsonArray();
            for (Mythic mythic : plugin.getMythicManager().getMythics()) {
                JsonObject entry = new JsonObject();
                entry.add("name", json(mythic.name()));
                if (mythic.holder() != null) entry.addProperty("holder", name(mythic.holder()));
                entry.addProperty("yours", id.equals(mythic.holder()));
                mythics.add(entry);
            }
            state.add("mythics", mythics);
        }

        state.add("cooldowns", cooldowns(player));
        if (player.hasPermission(Permissions.ADMIN)) state.add("admin", admin());

        // the target event: who they're after, and where only while the compass is in hand, same as in game
        var hunt = plugin.getHuntManager();
        UUID target = hunt.isActive() ? hunt.getTarget(id) : null;
        if (target != null) {
            state.addProperty("target", name(target));
            Player online = Bukkit.getPlayer(target);
            if (online != null && hunt.isHoldingCompass(player)) {
                state.addProperty("targetAt", online.getLocation().getBlockX() + ", "
                        + online.getLocation().getBlockY() + ", " + online.getLocation().getBlockZ());
            }
        }
    }

    /// what the admin screen shows - ops only
    private JsonObject admin() {
        Set<UUID> ids = new LinkedHashSet<>();
        Bukkit.getOnlinePlayers().forEach(p -> ids.add(p.getUniqueId()));
        ids.addAll(plugin.getLoggedPlayers());

        JsonArray players = new JsonArray();
        for (UUID id : ids) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", name(id));
            entry.addProperty("online", Bukkit.getPlayer(id) != null);
            entry.addProperty("lives", plugin.getPlayerLives(id));
            entry.addProperty("kills", plugin.getPlayerKills(id));
            entry.addProperty("bounty", plugin.getBountyManager().has(id));
            entry.addProperty("slots", plugin.getVowManager().getSlots(id));
            JsonArray held = new JsonArray();
            plugin.getVowManager().getVows(id).forEach(vow -> held.add(vow.id()));
            entry.add("vows", held);
            players.add(entry);
        }

        JsonArray vows = new JsonArray();
        for (Vow vow : plugin.getVowManager().getVows()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", vow.id());
            entry.addProperty("name", vow.name());
            vows.add(entry);
        }

        JsonObject admin = new JsonObject();
        admin.add("players", players);
        admin.add("vows", vows);
        admin.addProperty("huntActive", plugin.getHuntManager().isActive());
        admin.addProperty("stormActive", plugin.getStorm().isActive());
        admin.addProperty("maceCooldown", plugin.getMaceCooldown().getSeconds());
        return admin;
    }

    /// the item cooldowns they can see on their own items
    private JsonArray cooldowns(Player player) {
        JsonArray list = new JsonArray();
        Set<String> seen = new HashSet<>();
        for (ItemStack item : player.getInventory().getContents()) {
            if (item == null || item.isEmpty()) continue;
            boolean mythic = plugin.getMythicManager().getMythic(item) != null;

            OptionalInt ticks = itemCooldowns.remainingTicks(player, item);
            if (ticks.isPresent()) {
                list.add(cooldown(item.effectiveName(), ticks.getAsInt(), mythic));
            } else if (item.getType() == Material.MACE && !mythic
                    && player.getCooldown(item) > 0 && seen.add("mace")) {
                list.add(cooldown(Component.text("Mace"), player.getCooldown(item), false));
            }
        }

        tracker.remainingTicks(player).ifPresent(ticks ->
                list.add(cooldown(Component.text("Player Tracker"), ticks, false)));
        if (KitMenu.isAllowed(player)) {
            list.add(cooldown(Component.text("Kit"), kitMenu.remainingTicks(player), false));
        }
        return list;
    }

    private JsonObject cooldown(Component name, int ticks, boolean mythic) {
        JsonObject entry = new JsonObject();
        entry.add("name", json(name));
        entry.addProperty("seconds", (ticks + 19) / 20);
        entry.addProperty("mythic", mythic);
        return entry;
    }

    private static com.google.gson.JsonElement json(Component component) {
        return JsonParser.parseString(GsonComponentSerializer.gson().serialize(component));
    }

    private String name(UUID id) {
        return names.computeIfAbsent(id, plugin::getPlayerName);
    }

    private JsonArray names(Collection<UUID> ids) {
        JsonArray array = new JsonArray();
        ids.forEach(id -> array.add(name(id)));
        return array;
    }
}
