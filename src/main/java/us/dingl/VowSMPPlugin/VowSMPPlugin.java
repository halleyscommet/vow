package us.dingl.VowSMPPlugin;

import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.*;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import us.dingl.VowSMPPlugin.Bounty.BountyManager;
import us.dingl.VowSMPPlugin.Culling.CullingManager;
import us.dingl.VowSMPPlugin.Culling.CullingShop;
import us.dingl.VowSMPPlugin.Culling.CullingWatch;
import us.dingl.VowSMPPlugin.Commands.GearCommand;
import us.dingl.VowSMPPlugin.Commands.TrackerCommand;
import us.dingl.VowSMPPlugin.Commands.LivesCommand;
import us.dingl.VowSMPPlugin.Commands.MessageCommand;
import us.dingl.VowSMPPlugin.Commands.ShopCommand;
import us.dingl.VowSMPPlugin.Commands.Vow.MythicsSubCommand;
import us.dingl.VowSMPPlugin.Commands.Vow.BlinkSubCommand;
import us.dingl.VowSMPPlugin.Commands.Vow.StunSubCommand;
import us.dingl.VowSMPPlugin.Commands.Vow.SwapSubCommand;
import us.dingl.VowSMPPlugin.Commands.Vow.VowCommand;
import us.dingl.VowSMPPlugin.Commands.WithdrawCommand;
import us.dingl.VowSMPPlugin.Guis.AdminMenus;
import us.dingl.VowSMPPlugin.Guis.GearMenu;
import us.dingl.VowSMPPlugin.Guis.HeadCache;
import us.dingl.VowSMPPlugin.Guis.KitMenu;
import us.dingl.VowSMPPlugin.Guis.LivesActionBar;
import us.dingl.VowSMPPlugin.Hunt.HuntManager;
import us.dingl.VowSMPPlugin.Items.LifeItem;
import us.dingl.VowSMPPlugin.Items.PlayerTracker;
import us.dingl.VowSMPPlugin.Items.RitualItem;
import us.dingl.VowSMPPlugin.Leaderboard.Leaderboard;
import us.dingl.VowSMPPlugin.Messages.PrivateMessages;
import us.dingl.VowSMPPlugin.Messages.PublicMessages;
import us.dingl.VowSMPPlugin.Mythics.MythicManager;
import us.dingl.VowSMPPlugin.Mod.ModBridge;
import us.dingl.VowSMPPlugin.Listeners.ClaimLifeListener;
import us.dingl.VowSMPPlugin.Listeners.DeathListener;
import us.dingl.VowSMPPlugin.Listeners.LoginListener;
import us.dingl.VowSMPPlugin.Listeners.MaceCooldownListener;
import us.dingl.VowSMPPlugin.Listeners.ResourcePackListener;
import us.dingl.VowSMPPlugin.Listeners.Ritual.AltarClickListener;
import us.dingl.VowSMPPlugin.Listeners.Ritual.StormConfinementListener;
import us.dingl.VowSMPPlugin.Ritual.Altar;
import us.dingl.VowSMPPlugin.Ritual.Storm;
import us.dingl.VowSMPPlugin.Update.Updater;
import us.dingl.VowSMPPlugin.Vows.Impl.AuroraVow;
import us.dingl.VowSMPPlugin.Vows.Impl.BigghastVow;
import us.dingl.VowSMPPlugin.Vows.Impl.CharlotteVow;
import us.dingl.VowSMPPlugin.Vows.Impl.ColleraVow;
import us.dingl.VowSMPPlugin.Vows.Impl.GoodwyllVow;
import us.dingl.VowSMPPlugin.Vows.Impl.Guru2Vow;
import us.dingl.VowSMPPlugin.Vows.Impl.GuruVow;
import us.dingl.VowSMPPlugin.Vows.Impl.HaleyVow;
import us.dingl.VowSMPPlugin.Vows.Impl.HarperVow;
import us.dingl.VowSMPPlugin.Vows.Impl.HazelVow;
import us.dingl.VowSMPPlugin.Vows.Impl.IceVow;
import us.dingl.VowSMPPlugin.Vows.Impl.JaxVow;
import us.dingl.VowSMPPlugin.Vows.Impl.KarmaVow;
import us.dingl.VowSMPPlugin.Vows.Impl.TwoLifeDeathVow;
import us.dingl.VowSMPPlugin.Vows.Impl.Whimply2Vow;
import us.dingl.VowSMPPlugin.Vows.Impl.WhimplyVow;
import us.dingl.VowSMPPlugin.Vows.Impl.Ice2Vow;
import us.dingl.VowSMPPlugin.Vows.TntMinecartBan;
import us.dingl.VowSMPPlugin.Vows.TurtleMasterBan;
import us.dingl.VowSMPPlugin.Vows.VowManager;
import us.dingl.VowSMPPlugin.Items.Abilities.AbilityManager;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.CooldownAbility;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.DashAbility;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.HeldEffectsAbility;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.InventoryEffectsAbility;
import us.dingl.VowSMPPlugin.Items.Abilities.ItemEffects;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.InfiniteUseAbility;
import us.dingl.VowSMPPlugin.Items.Abilities.Impl.SparkAbility;
import us.dingl.paperGUI.api.PaperGUIApi;
import us.dingl.paperGUI.builtin.Builtins;
import us.dingl.paperGUI.internal.GuiManager;
import us.dingl.paperGUI.internal.PaperGUIApiImpl;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class VowSMPPlugin extends JavaPlugin {

    public static final int DEFAULT_LIVES = 5;
    public static final int MAX_LIVES = 7;

    private Leaderboard leaderboard;
    private Leaderboard killsLeaderboard;
    private Leaderboard cullingLeaderboard;
    private CullingManager cullingManager;
    private CullingShop cullingShop;
    private Storm storm;
    private VowManager vowManager;
    private MythicManager mythicManager;
    private AbilityManager abilityManager;
    private Updater updater;
    private ResourcePackListener resourcePackListener;
    private MaceCooldownListener maceCooldown;
    private BountyManager bountyManager;
    private HuntManager huntManager;
    private PlayerTracker playerTracker;
    private KitMenu kitMenu;
    private PrivateMessages privateMessages;
    private PublicMessages publicMessages;
    private MessageCommand messageCommand;

    private GuiManager guiManager;
    private HeadCache headCache;
    private AdminMenus adminMenus;

    private final Set<UUID> livesShown = ConcurrentHashMap.newKeySet();
    private LivesActionBar livesActionBar;

    @Override
    public void onEnable() {
        // copies resources/config.yml on first run. getConfig() also falls back to
        // the jar's copy for any key missing from the server's file.
        saveDefaultConfig();
        loadLivesShown();
        livesActionBar = new LivesActionBar(this);
        livesActionBar.start();

        Permissions.register(getServer().getPluginManager());

        leaderboard = Leaderboard.immortals(this);
        killsLeaderboard = Leaderboard.kills(this);
        cullingLeaderboard = Leaderboard.culling(this);
        storm = new Storm(this);
        LifeItem.init(this);
        RitualItem.init(this);

        vowManager = new VowManager(this);
        registerVows();
        vowManager.start();

        mythicManager = new MythicManager(this);
        mythicManager.start();

        abilityManager = new AbilityManager(this);
        registerAbilities();

        bountyManager = new BountyManager(this);
        huntManager = new HuntManager(this);
        cullingManager = new CullingManager(this);
        cullingShop = new CullingShop(this, cullingManager);

        updater = new Updater(this, getFile());
        playerTracker = new PlayerTracker(this);
        kitMenu = new KitMenu(this);
        privateMessages = new PrivateMessages(this);
        publicMessages = new PublicMessages(this);
        messageCommand = new MessageCommand(this, privateMessages, publicMessages);

        registerCommands();
        registerListeners();

        playerTracker.start();
        huntManager.start();
        privateMessages.start();
        startGuis();
        headCache = new HeadCache(this);
        adminMenus = new AdminMenus(this);
        headCache.start();
        new ModBridge(this, (CooldownAbility) abilityManager.getAbility("cooldown"), playerTracker, kitMenu).start();

        // worlds might not exist yet during onEnable, so spawn the leaderboards next tick
        getServer().getScheduler().runTask(this, () -> {
            leaderboard.refresh();
            killsLeaderboard.refresh();
            cullingLeaderboard.refresh();
            cullingShop.removeOldVillagers();
            bountyManager.start();
        });

        // register recipe
        NamespacedKey curtanaKey = new NamespacedKey(this, "curtana");
        ItemStack curtanaItem = RitualItem.create(1);
        ShapedRecipe curtanaRecipe = new ShapedRecipe(curtanaKey, curtanaItem);

        curtanaRecipe.shape(
                "ALN",
                "LWL",
                "NLA"
        );
        curtanaRecipe.setIngredient('A', Material.ENCHANTED_GOLDEN_APPLE);
        curtanaRecipe.setIngredient('L', LifeItem.create(1));
        curtanaRecipe.setIngredient('N', Material.NETHERITE_INGOT);
        curtanaRecipe.setIngredient('W', Material.WAXED_WEATHERED_CUT_COPPER_STAIRS);

        getServer().addRecipe(curtanaRecipe);

        // a heavy core breaks back down into breeze rods
        ShapelessRecipe breezeRodRecipe = new ShapelessRecipe(new NamespacedKey(this, "heavy_core_to_breeze_rods"),
                new ItemStack(Material.BREEZE_ROD, 32));
        breezeRodRecipe.addIngredient(Material.HEAVY_CORE);
        getServer().addRecipe(breezeRodRecipe);

        // 4 wind charges craft back into a breeze rod
        NamespacedKey windChargeKey = new NamespacedKey(this, "wind_charges_to_breeze_rod");
        getServer().removeRecipe(windChargeKey);
        ShapelessRecipe windChargeRecipe = new ShapelessRecipe(windChargeKey, new ItemStack(Material.BREEZE_ROD));
        windChargeRecipe.addIngredient(4, Material.WIND_CHARGE);
        getServer().addRecipe(windChargeRecipe);

        // an enchanted golden apple breaks down into golden apples. exact choice so only a plain
        // vanilla notch apple matches, not mythic items built on one.
        NamespacedKey notchAppleKey = new NamespacedKey(this, "enchanted_golden_apple_to_golden_apples");
        getServer().removeRecipe(notchAppleKey);
        ShapelessRecipe notchAppleRecipe = new ShapelessRecipe(notchAppleKey, new ItemStack(Material.GOLDEN_APPLE, 32));
        notchAppleRecipe.addIngredient(new org.bukkit.inventory.RecipeChoice.ExactChoice(new ItemStack(Material.ENCHANTED_GOLDEN_APPLE)));
        getServer().addRecipe(notchAppleRecipe);

        // make altar if it doesn't exist
        new Altar(this).spawn();

        getLogger().info("Vow SMP Plugin has been enabled!");
    }

    @Override
    public void onDisable() {
        if (cullingShop != null) {
            cullingShop.closeAll();
        }
        if (storm != null) {
            storm.shutdown();
        }
        if (vowManager != null) {
            vowManager.stop();
        }
        if (playerTracker != null) {
            playerTracker.stop();
        }
        if (huntManager != null) {
            huntManager.stop();
        }
        if (privateMessages != null) {
            privateMessages.stop();
        }
        if (publicMessages != null) {
            publicMessages.stop();
        }
        if (headCache != null) {
            headCache.stop();
        }
        if (livesActionBar != null) {
            livesActionBar.stop();
        }
        if (guiManager != null) {
            guiManager.shutdown();
        }
        getLogger().info("Vow SMP Plugin has been disabled!");
    }

    /// PaperGUI is shaded in rather than installed as its own plugin, so boot its menu runtime here -
    /// the same setup its plugin does, minus the /papergui command, web editor and file menus.
    /// The api is registered as a service so PaperGUIApi.get() still finds it.
    private void startGuis() {
        guiManager = new GuiManager(this);
        guiManager.clickCooldown(2);
        PaperGUIApiImpl api = new PaperGUIApiImpl(this, guiManager);
        getServer().getServicesManager().register(PaperGUIApi.class, api, this, ServicePriority.Normal);
        Builtins.register(this, api);
        getServer().getPluginManager().registerEvents(guiManager, this);
        guiManager.start();
    }

    /// config.yml holds every player's lives and vows, so never write it in place - a crash mid-write
    /// would leave it half written. Write a temp file, flush it to disk, then swap it in all at once.
    @Override
    public void saveConfig() {
        Path target = getDataFolder().toPath().resolve("config.yml");
        Path temp = target.resolveSibling("config.yml.tmp");
        ByteBuffer data = ByteBuffer.wrap(getConfig().saveToString().getBytes(StandardCharsets.UTF_8));

        try {
            Files.createDirectories(target.getParent());
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                while (data.hasRemaining()) {
                    channel.write(data);
                }
                channel.force(true); // so a power cut can't swap in a file whose contents never hit the disk
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not save " + target, e);
        }
    }

    public AdminMenus getAdminMenus() {
        return adminMenus;
    }

    public HeadCache getHeadCache() {
        return headCache;
    }

    public KitMenu getKitMenu() {
        return kitMenu;
    }

    public Storm getStorm() {
        return storm;
    }

    public MythicManager getMythicManager() {
        return mythicManager;
    }

    public MaceCooldownListener getMaceCooldown() {
        return maceCooldown;
    }

    public BountyManager getBountyManager() {
        return bountyManager;
    }

    public HuntManager getHuntManager() {
        return huntManager;
    }

    public CullingManager getCullingManager() {
        return cullingManager;
    }

    public CullingShop getCullingShop() {
        return cullingShop;
    }

    public Leaderboard getCullingLeaderboard() {
        return cullingLeaderboard;
    }

    public AbilityManager getAbilityManager() {
        return abilityManager;
    }

    public VowManager getVowManager() {
        return vowManager;
    }

    public ResourcePackListener getResourcePackListener() {
        return resourcePackListener;
    }

    public Updater getUpdater() {
        return updater;
    }

    public LivesActionBar getLivesActionBar() {
        return livesActionBar;
    }

    public Leaderboard getLeaderboard() {
        return leaderboard;
    }

    public Leaderboard getKillsLeaderboard() {
        return killsLeaderboard;
    }

    // players / lives

    public String getPlayerName(UUID id) {
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name != null ? name : id.toString();
    }

    public List<UUID> getLoggedPlayers() {
        return readUuidList(ConfigKey.LOGGED_PLAYERS);
    }

    public List<UUID> getKilledPlayers() {
        return readUuidList(ConfigKey.KILLED_PLAYERS);
    }

    public List<UUID> getPlayersNotYetKilled() {
        Set<UUID> killed = new HashSet<>(getKilledPlayers());
        return getLoggedPlayers().stream().filter(id -> !killed.contains(id)).toList();
    }

    public void addPlayerToLog(UUID id) {
        String uuid = id.toString();
        boolean changed = false;

        List<String> logged = new ArrayList<>(getConfig().getStringList(ConfigKey.LOGGED_PLAYERS.getPath()));
        if (!logged.contains(uuid)) {
            logged.add(uuid);
            getConfig().set(ConfigKey.LOGGED_PLAYERS.getPath(), logged);
            changed = true;
        }

        String livesPath = ConfigKey.PLAYER_LIVES.getPath() + "." + uuid;
        if (!getConfig().isSet(livesPath)) {
            getConfig().set(livesPath, DEFAULT_LIVES);
            changed = true;
        }

        if (changed) {
            saveConfig();
            leaderboard.refresh();
        }
    }

    /// returns true if this was the player's FIRST death
    public boolean addPlayerToKilled(UUID id) {
        String uuid = id.toString();
        List<String> killed = new ArrayList<>(getConfig().getStringList(ConfigKey.KILLED_PLAYERS.getPath()));
        if (killed.contains(uuid)) {
            return false;
        }

        killed.add(uuid);
        getConfig().set(ConfigKey.KILLED_PLAYERS.getPath(), killed);
        saveConfig();
        leaderboard.refresh();
        return true;
    }

    /// puts a player back on the immortals list. Returns false if they were already on it.
    public boolean revivePlayer(UUID id) {
        boolean wasImmortal = getPlayersNotYetKilled().contains(id);
        addPlayerToLog(id);

        List<String> killed = new ArrayList<>(getConfig().getStringList(ConfigKey.KILLED_PLAYERS.getPath()));
        if (killed.remove(id.toString())) {
            getConfig().set(ConfigKey.KILLED_PLAYERS.getPath(), killed);
            saveConfig();
            leaderboard.refresh();
        }
        return !wasImmortal;
    }

    private void loadLivesShown() {
        livesShown.clear();
        livesShown.addAll(readUuidList(ConfigKey.LIVES_SHOWN)); // skips invalid UUIDs with a warning
    }

    public boolean isPlayerLivesShown(UUID id) {
        return livesShown.contains(id);
    }

    /// read-only live view, no copying or parsing
    public Set<UUID> getPlayerLivesShown() {
        return Collections.unmodifiableSet(livesShown);
    }

    public void setPlayerLivesShown(UUID id, boolean enabled) {
        boolean changed = enabled ? livesShown.add(id) : livesShown.remove(id);
        if (!changed) return; // nothing to write

        getConfig().set(ConfigKey.LIVES_SHOWN.getPath(),
                livesShown.stream().map(UUID::toString).toList());
        saveConfig();
    }

    public int getPlayerLives(UUID id) {
        return getConfig().getInt(ConfigKey.PLAYER_LIVES.getPath() + "." + id, 0);
    }

    public Map<UUID, Integer> getPlayerLives() {
        return readUuidIntMap(ConfigKey.PLAYER_LIVES);
    }

    /// applies the change, clamped to 0<->MAX_LIVES, and returns the new life count.
    /// a missing entry counts as 0, same as getPlayerLives - new players get DEFAULT_LIVES in addPlayerToLog.
    public int updatePlayerLifeCounter(UUID id, int change) {
        String path = ConfigKey.PLAYER_LIVES.getPath() + "." + id;
        int current = getConfig().getInt(path, 0);
        int updated = Math.clamp((long) current + change, 0, MAX_LIVES);

        if (updated != current || !getConfig().isSet(path)) {
            getConfig().set(path, updated);
            saveConfig();
        }

        if (updated != current && livesActionBar != null) {
            livesActionBar.update(id);
        }

        // losing lives can lose vow slots
        if (updated < current && vowManager != null) {
            vowManager.enforceSlots(id);
        }

        return updated;
    }

    // kills

    public int getPlayerKills(UUID id) {
        return getConfig().getInt(ConfigKey.PLAYER_KILLS.getPath() + "." + id, 0);
    }

    public Map<UUID, Integer> getPlayerKills() {
        return readUuidIntMap(ConfigKey.PLAYER_KILLS);
    }

    /// sets a player's kill count (never below 0) and updates the kills leaderboard.
    /// returns the new count.
    public int setPlayerKills(UUID id, int kills) {
        int updated = Math.max(0, kills);
        if (updated == getPlayerKills(id)) return updated;

        // 0 kills = no entry, so they drop off the board and out of the file
        getConfig().set(ConfigKey.PLAYER_KILLS.getPath() + "." + id, updated == 0 ? null : updated);
        saveConfig();
        killsLeaderboard.refresh();
        return updated;
    }

    private Map<UUID, Integer> readUuidIntMap(ConfigKey key) {
        Map<UUID, Integer> result = new LinkedHashMap<>();
        var section = getConfig().getConfigurationSection(key.getPath());
        if (section == null) {
            return result;
        }
        for (String k : section.getKeys(false)) {
            try {
                result.put(UUID.fromString(k), section.getInt(k));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Ignoring invalid UUID in " + key.getPath() + ": " + k);
            }
        }
        return result;
    }

    private List<UUID> readUuidList(ConfigKey key) {
        List<UUID> result = new ArrayList<>();
        for (String s : getConfig().getStringList(key.getPath())) {
            try {
                result.add(UUID.fromString(s));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Ignoring invalid UUID in " + key.getPath() + ": " + s);
            }
        }
        return result;
    }

    // registration

    private void registerVows() {
        vowManager.register(new GoodwyllVow(this));
        vowManager.register(new CharlotteVow(this));
        vowManager.register(new ColleraVow(this));
        vowManager.register(new HaleyVow(this));
        vowManager.register(new HarperVow(this));
        vowManager.register(new KarmaVow(this));
        vowManager.register(new AuroraVow(this));
        vowManager.register(new GuruVow(this));
        vowManager.register(new IceVow(this));
        vowManager.register(new WhimplyVow(this));
        vowManager.register(new HazelVow(this));
        vowManager.register(new TwoLifeDeathVow(this));
        vowManager.register(new JaxVow(this));
        vowManager.register(new Whimply2Vow(this));
        vowManager.register(new Ice2Vow(this));
        vowManager.register(new Guru2Vow(this));
        vowManager.register(new BigghastVow(this));
        // new vows go here
    }

    /// abilities admins can put on items in the item builder
    private void registerAbilities() {
        abilityManager.register(new InfiniteUseAbility(this));
        CooldownAbility cooldown = new CooldownAbility(this);
        abilityManager.register(cooldown);
        ItemEffects effects = new ItemEffects(this);
        abilityManager.register(new HeldEffectsAbility(this, effects));
        abilityManager.register(new InventoryEffectsAbility(this, effects));
        abilityManager.register(new DashAbility(this, cooldown));
        abilityManager.register(new SparkAbility(this, cooldown));
        // new abilities go here
    }

    private void registerCommands() {
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands registrar = event.registrar();
            registrar.register(new VowCommand(this).build(), "Vow SMP commands");
            registrar.register(new WithdrawCommand(this).build().build(), "Withdraw lives as items");
            registrar.register(new LivesCommand(this).build().build(), "Get lives or show an actionbar");
            registrar.register(new BlinkSubCommand(this).build().build(), "Use the Karma vow's blink");
            registrar.register(new StunSubCommand(this).build().build(), "Use the Jax vow's stun");
            registrar.register(new SwapSubCommand(this).build().build(), "Use the Whimply 2 vow's swap");
            registrar.register(new MythicsSubCommand(this).build().build(), "See who holds each mythic item");
            registrar.register(new ShopCommand(this).build().build(), "Spend Culling Games points");
            registrar.register(new GearCommand().build().build());
            registrar.register(new TrackerCommand(playerTracker).build().build());
            registrar.register(messageCommand.build().build());
        });
    }

    private void registerListeners() {
        resourcePackListener = new ResourcePackListener(this);
        maceCooldown = new MaceCooldownListener(this);
        registerListeners(
                new LoginListener(this),
                new DeathListener(this),
                resourcePackListener,
                new StormConfinementListener(this, storm),
                new ClaimLifeListener(this),
                //new CombatLogListener(),
                new AltarClickListener(this),
                new TurtleMasterBan(this),
                new TntMinecartBan(this),
                new GearMenu(this),
                playerTracker,
                kitMenu,
                messageCommand,
                maceCooldown,
                bountyManager,
                huntManager,
                cullingManager,
                new CullingWatch(cullingManager),
                cullingShop
        );
    }

    private void registerListeners(Listener... listeners) {
        for (Listener listener : listeners) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
    }
}