package us.dingl.VowSMPPlugin.Guis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import us.dingl.VowSMPPlugin.Culling.CullingManager;
import us.dingl.VowSMPPlugin.Culling.CullingShop;
import us.dingl.VowSMPPlugin.Culling.CullingState;
import us.dingl.VowSMPPlugin.Guis.AdminMenus.UiSound;
import us.dingl.VowSMPPlugin.VowSMPPlugin;
import us.dingl.paperGUI.api.PaperGUIApi;
import us.dingl.paperGUI.api.menu.Button;
import us.dingl.paperGUI.api.menu.ClickContext;
import us.dingl.paperGUI.api.menu.ClickKind;
import us.dingl.paperGUI.api.menu.Menu;
import us.dingl.paperGUI.api.menu.MenuContext;
import us.dingl.paperGUI.api.menu.Pagination;
import us.dingl.paperGUI.api.menu.Slots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/// the Culling Games pages of the admin panel
final class CullingMenus {

    private static final String TARGET = "target";
    private static final String LISTING = "listing";
    private static final int DEFAULT_PRICE = 10;

    private final VowSMPPlugin plugin;
    private final AdminMenus admin;
    private final Menu recipientPicker;
    private final Menu player;
    private final Menu players;
    private final Menu tiers;
    private final Menu listing;
    private final Menu stock;
    private final Menu main;

    CullingMenus(VowSMPPlugin plugin, AdminMenus admin) {
        this.plugin = plugin;
        this.admin = admin;
        this.recipientPicker = buildRecipientPicker();
        this.player = buildPlayer();
        this.players = buildPlayers();
        this.tiers = buildTiers();
        this.listing = buildListing();
        this.stock = buildStock();
        this.main = buildMain();
    }

    Menu main() {
        return main;
    }

    private CullingManager manager() {
        return plugin.getCullingManager();
    }

    private CullingShop shop() {
        return plugin.getCullingShop();
    }

    private Menu buildMain() {
        return Menu.builder("vow_admin_culling")
                .rows(4)
                .title("Culling Games")
                .updateInterval(20)
                .pattern(
                        "#########",
                        "#S#P#L#T#",
                        "#H#O#V#W#",
                        "B########")
                .bind('#', AdminMenus.filler())
                .bind('B', admin.backButton())
                .bind('S', startButton())
                .bind('P', pauseButton())
                .bind('L', Button.of(AdminMenus.item(Material.PLAYER_HEAD, "<gold><b>Players",
                        "<gray>Tiers, points, eliminate and revive"), ctx -> admin.navigate(ctx, players)))
                .bind('T', Button.of(AdminMenus.item(Material.GOLD_INGOT, "<yellow><b>Tier Points",
                        "<gray>How many points each tier starts with"), ctx -> admin.navigate(ctx, tiers)))
                .bind('H', admin.leaderboardButton(plugin.getCullingLeaderboard(), "Culling Board", Material.OAK_SIGN))
                .bind('O', Button.of(AdminMenus.item(Material.EMERALD, "<green><b>Shop Stock",
                        "<gray>What's for sale and what it costs"), ctx -> admin.navigate(ctx, stock)))
                .bind('V', villagerButton())
                .bind('W', Button.of(ctx -> manager().webhook().isSet()
                        ? AdminMenus.item(Material.BELL, "<green><b>Webhook: Set", "<gray>Click to send a test message")
                        : AdminMenus.item(Material.BELL, "<red><b>Webhook: Not Set", "<gray>Nobody gets alerted until you run",
                                "<white>/vow admin culling webhook set <url>"), ctx -> {
                    if (manager().webhook().isSet()) {
                        manager().webhook().send("Culling Games webhook test.");
                        UiSound.SUCCESS.play(ctx.player());
                    } else {
                        UiSound.ERROR.play(ctx.player());
                    }
                }))
                .build();
    }

    private Button startButton() {
        return Button.builder()
                .item(ctx -> {
                    if (manager().state().isActive()) {
                        return AdminMenus.item(Material.REDSTONE_BLOCK, "<red><b>Stop Event",
                                "<gray>" + manager().state().alive().size() + " players still in",
                                "<gray>Shift right click: <red>stop");
                    }
                    long tiered = manager().state().entries().values().stream().filter(entry -> entry.tier() > 0).count();
                    return AdminMenus.item(Material.EMERALD_BLOCK, "<green><b>Start Event",
                            "<gray>" + tiered + " players have a tier",
                            "<gray>Everyone with one starts over with",
                            "<gray>their tier's points",
                            "<gray>Shift right click: <green>start");
                })
                // shift right click both ways, so a stray click can't start or wipe an event
                .on(ClickKind.SHIFT_RIGHT, ctx -> {
                    boolean ok = manager().state().isActive() ? manager().stop() : manager().start();
                    (ok ? UiSound.SUCCESS : UiSound.ERROR).play(ctx.player());
                    if (!ok) ctx.player().sendMessage(Component.text("Give at least 2 players a tier first.", NamedTextColor.RED));
                    ctx.refresh();
                })
                .build();
    }

    private Button pauseButton() {
        return Button.builder()
                .item(ctx -> {
                    CullingState state = manager().state();
                    if (!state.isActive()) return AdminMenus.item(Material.CLOCK, "<gray><b>Not Running");
                    return state.isPaused()
                            ? AdminMenus.item(Material.CLOCK, "<yellow><b>Paused",
                                    "<gray>Kills don't count right now", "<gray>Click to resume")
                            : AdminMenus.item(Material.CLOCK, "<green><b>Running",
                                    "<gray>Pauses itself at 2 players", "<gray>Click to pause");
                })
                .onClick(ctx -> {
                    boolean pause = !manager().state().isPaused();
                    (manager().setPaused(pause) ? (pause ? UiSound.OFF : UiSound.ON) : UiSound.ERROR).play(ctx.player());
                    ctx.refresh();
                })
                .build();
    }

    private Button villagerButton() {
        return Button.builder()
                .item(AdminMenus.item(Material.VILLAGER_SPAWN_EGG, "<green><b>Shop Villager",
                        "<gray>Left click: <white>spawn one where you stand",
                        "<gray>Shift right click: <red>remove all nearby"))
                .on(ClickKind.LEFT, ctx -> {
                    shop().spawnVillager(ctx.player().getLocation());
                    UiSound.SUCCESS.play(ctx.player());
                })
                .on(ClickKind.SHIFT_RIGHT, ctx -> {
                    (shop().removeVillagers() > 0 ? UiSound.REMOVE : UiSound.ERROR).play(ctx.player());
                })
                .build();
    }

    // players

    private Menu buildPlayers() {
        return admin.listMenu("vow_admin_culling_players", "Culling Games Players", Pagination.builder("players")
                .slots(Slots.range(0, 44))
                .items(ctx -> {
                    Set<UUID> ids = new LinkedHashSet<>(manager().state().entries().keySet());
                    ids.addAll(plugin.getLoggedPlayers());
                    Bukkit.getOnlinePlayers().stream().map(Entity::getUniqueId).forEach(ids::add);
                    return ids.stream()
                            .sorted(Comparator.comparing(id -> plugin.getPlayerName(id).toLowerCase()))
                            .map(id -> Button.of(c -> playerHead(id, "<gray>Click to change"),
                                    click -> openFor(click, player, id)))
                            .toList();
                })
                .build());
    }

    private ItemStack playerHead(UUID id, String... extraLore) {
        CullingState.Entry entry = manager().state().get(id);
        List<Component> lore = new ArrayList<>();
        lore.add(AdminMenus.text(entry == null || entry.tier() == 0
                ? "<dark_gray>No tier" : "<yellow>Tier " + entry.tier()));
        if (entry != null && entry.playing()) {
            lore.add(AdminMenus.text(entry.out() ? "<red>Out" : "<green>In with " + entry.points() + " points"));
        }
        for (String line : extraLore) lore.add(AdminMenus.text(line));
        return plugin.getHeadCache().head(id, AdminMenus.text("<white>" + plugin.getPlayerName(id)), lore);
    }

    private Menu buildPlayer() {
        Menu.Builder builder = Menu.builder("vow_admin_culling_player")
                .rows(5)
                .title(ctx -> Component.text(plugin.getPlayerName(target(ctx))))
                .updateInterval(20)
                .pattern(
                        "####H####",
                        "#########",
                        "#01234###",
                        "##P###S##",
                        "B########")
                .bind('#', AdminMenus.filler())
                .bind('B', admin.backButton())
                .bind('H', Button.of(ctx -> playerHead(target(ctx)), ctx -> { }))
                .bind('P', pointsButton())
                .bind('S', statusButton());
        for (int tier = 0; tier <= CullingManager.TIERS; tier++) {
            builder.bind((char) ('0' + tier), tierButton(tier));
        }
        return builder.build();
    }

    private Button tierButton(int tier) {
        Material material = tier == 0 ? Material.BARRIER : switch (tier) {
            case 1 -> Material.NETHERITE_INGOT;
            case 2 -> Material.DIAMOND;
            case 3 -> Material.GOLD_INGOT;
            default -> Material.IRON_INGOT;
        };
        return Button.builder()
                .item(ctx -> {
                    CullingState.Entry entry = manager().state().get(target(ctx));
                    boolean current = (entry == null ? 0 : entry.tier()) == tier;
                    ItemStack item = AdminMenus.item(material,
                            tier == 0 ? "<red><b>No Tier" : "<yellow><b>Tier " + tier,
                            tier == 0 ? "<gray>Doesn't join the next event"
                                    : "<gray>Starts with " + manager().getTierPoints(tier) + " points",
                            current ? "<green>Their tier" : "<gray>Click to pick");
                    if (current) item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
                    return item;
                })
                .onClick(ctx -> {
                    manager().setTier(target(ctx), tier);
                    UiSound.SUCCESS.play(ctx.player());
                    ctx.refresh();
                })
                .build();
    }

    private Button pointsButton() {
        return Button.builder()
                .item(ctx -> {
                    CullingState.Entry entry = manager().state().get(target(ctx));
                    if (entry == null || !entry.playing()) {
                        return AdminMenus.item(Material.SUNFLOWER, "<gray><b>No Points", "<gray>They haven't joined the event");
                    }
                    return AdminMenus.item(Material.SUNFLOWER, "<gold><b>Points: " + entry.points(),
                            "<gray>Left click: <green>+1 <gray>Shift: <green>+10",
                            "<gray>Right click: <red>-1 <gray>Shift: <red>-10");
                })
                .on(ClickKind.LEFT, ctx -> changePoints(ctx, 1))
                .on(ClickKind.SHIFT_LEFT, ctx -> changePoints(ctx, 10))
                .on(ClickKind.RIGHT, ctx -> changePoints(ctx, -1))
                .on(ClickKind.SHIFT_RIGHT, ctx -> changePoints(ctx, -10))
                .build();
    }

    private void changePoints(ClickContext ctx, int change) {
        UiSound sound = !manager().addPoints(target(ctx), change) ? UiSound.ERROR : change > 0 ? UiSound.UP : UiSound.DOWN;
        sound.play(ctx.player());
        ctx.refresh();
    }

    /// eliminate someone who's in, or bring back someone who's out
    private Button statusButton() {
        return Button.builder()
                .item(ctx -> {
                    UUID id = target(ctx);
                    if (manager().state().isIn(id)) {
                        return AdminMenus.item(Material.TOTEM_OF_UNDYING, "<green><b>Still In",
                                "<gray>Click to eliminate them");
                    }
                    if (manager().state().isOut(id)) {
                        return AdminMenus.item(Material.SKELETON_SKULL, "<red><b>Out",
                                "<gray>Click to add them back in", "<gray>(with 0 points)");
                    }
                    return AdminMenus.item(Material.GRAY_DYE, "<gray><b>Not Playing",
                            "<gray>Give them a tier and start the event");
                })
                .onClick(ctx -> {
                    UUID id = target(ctx);
                    if (manager().state().isIn(id)) {
                        openFor(ctx, recipientPicker, id);
                        return;
                    }
                    (manager().revive(id) ? UiSound.SUCCESS : UiSound.ERROR).play(ctx.player());
                    ctx.refresh();
                })
                .build();
    }

    /// who gets an eliminated player's points, e.g. whoever they combat logged on
    private Menu buildRecipientPicker() {
        return admin.listMenu("vow_admin_culling_recipient", "Give Their Points To", Pagination.builder("recipients")
                .slots(Slots.range(0, 44))
                .items(ctx -> {
                    UUID victim = target(ctx);
                    List<Button> buttons = new ArrayList<>();
                    buttons.add(Button.of(AdminMenus.item(Material.BARRIER, "<red><b>Nobody",
                            "<gray>Eliminate them and", "<gray>throw the points away"), click -> eliminate(click, null)));
                    manager().state().alive().stream()
                            .filter(id -> !id.equals(victim))
                            .sorted(Comparator.comparing(id -> plugin.getPlayerName(id).toLowerCase()))
                            .forEach(id -> buttons.add(Button.of(c -> playerHead(id, "<gray>Click to eliminate"),
                                    click -> eliminate(click, id))));
                    return buttons;
                })
                .build());
    }

    private void eliminate(ClickContext ctx, UUID recipient) {
        (manager().eliminate(target(ctx), recipient) ? UiSound.REMOVE : UiSound.ERROR).play(ctx.player());
        ctx.back();
    }

    // tiers

    private Menu buildTiers() {
        Menu.Builder builder = Menu.builder("vow_admin_culling_tiers")
                .rows(3)
                .title("Tier Points")
                .updateInterval(20)
                .pattern(
                        "#########",
                        "#1#2#3#4#",
                        "B########")
                .bind('#', AdminMenus.filler())
                .bind('B', admin.backButton());
        for (int tier = 1; tier <= CullingManager.TIERS; tier++) {
            int t = tier;
            builder.bind((char) ('0' + tier), Button.builder()
                    .item(ctx -> AdminMenus.item(Material.GOLD_INGOT,
                            "<yellow><b>Tier " + t + ": " + manager().getTierPoints(t) + " points",
                            "<gray>Left click: <green>+1 <gray>Shift: <green>+10",
                            "<gray>Right click: <red>-1 <gray>Shift: <red>-10",
                            "<dark_gray>Doesn't change anyone already playing"))
                    .on(ClickKind.LEFT, ctx -> changeTier(ctx, t, 1))
                    .on(ClickKind.SHIFT_LEFT, ctx -> changeTier(ctx, t, 10))
                    .on(ClickKind.RIGHT, ctx -> changeTier(ctx, t, -1))
                    .on(ClickKind.SHIFT_RIGHT, ctx -> changeTier(ctx, t, -10))
                    .build());
        }
        return builder.build();
    }

    private void changeTier(ClickContext ctx, int tier, int change) {
        manager().setTierPoints(tier, manager().getTierPoints(tier) + change);
        (change > 0 ? UiSound.UP : UiSound.DOWN).play(ctx.player());
        ctx.refresh();
    }

    // shop stock

    private Menu buildStock() {
        return admin.listMenu("vow_admin_culling_stock", "Shop Stock", Pagination.builder("stock")
                .slots(Slots.range(0, 44))
                .items(ctx -> shop().getListings().stream()
                        .map(entry -> Button.of(c -> listingItem(entry.id(), "<gray>Click to change"), click -> {
                            UiSound.CLICK.play(click.player());
                            PaperGUIApi.get().open(click.player(), listing, Map.of(LISTING, entry.id()));
                        }))
                        .toList())
                .build())
                .toBuilder()
                .button(49, Button.builder()
                        .item(AdminMenus.item(Material.HOPPER, "<green><b>Add Held Item",
                                "<gray>Sells a copy of what's in your main hand,",
                                "<gray>stack size and all, for " + DEFAULT_PRICE + " points to start"))
                        .priority(1) // above the filler in that slot
                        .onClick(ctx -> {
                            Player viewer = ctx.player();
                            if (shop().add(viewer.getInventory().getItemInMainHand(), DEFAULT_PRICE)) {
                                UiSound.SUCCESS.play(viewer);
                            } else {
                                UiSound.ERROR.play(viewer);
                                viewer.sendMessage(Component.text("Hold an item that isn't mythic or soulbound.",
                                        NamedTextColor.RED));
                            }
                            ctx.refresh();
                        })
                        .build())
                .build();
    }

    private ItemStack listingItem(String id, String extra) {
        CullingShop.Listing entry = shop().getListing(id);
        if (entry == null) return AdminMenus.item(Material.BARRIER, "<red>Removed");
        ItemStack item = entry.item().clone();
        item.editMeta(meta -> {
            List<Component> lore = new ArrayList<>(meta.hasLore() ? meta.lore() : List.of());
            lore.add(Component.empty());
            lore.add(AdminMenus.text("<gold>" + entry.price() + " points"));
            if (!extra.isEmpty()) lore.add(AdminMenus.text(extra));
            meta.lore(lore);
        });
        return item;
    }

    private Menu buildListing() {
        return Menu.builder("vow_admin_culling_listing")
                .rows(3)
                .title("Shop Item")
                .updateInterval(20)
                .pattern(
                        "####I####",
                        "##-#P#+#R",
                        "B########")
                .bind('#', AdminMenus.filler())
                .bind('B', admin.backButton())
                .bind('I', Button.of(ctx -> listingItem(listingId(ctx), ""), ctx -> { }))
                .bind('P', Button.of(ctx -> {
                    CullingShop.Listing entry = shop().getListing(listingId(ctx));
                    return AdminMenus.item(Material.SUNFLOWER,
                            "<gold><b>Price: " + (entry == null ? "-" : entry.price() + " points"),
                            "<gray>Shift click the buttons for 10");
                }, ctx -> { }))
                .bind('-', priceButton("ui_minus", Material.RED_CONCRETE, "<red><b>-1 Point", -1))
                .bind('+', priceButton("ui_plus", Material.LIME_CONCRETE, "<green><b>+1 Point", 1))
                .bind('R', Button.builder()
                        .item(AdminMenus.item(Material.LAVA_BUCKET, "<red><b>Remove", "<gray>Shift right click"))
                        .on(ClickKind.SHIFT_RIGHT, ctx -> {
                            shop().remove(listingId(ctx));
                            UiSound.REMOVE.play(ctx.player());
                            ctx.back();
                        })
                        .build())
                .build();
    }

    private Button priceButton(String model, Material material, String name, int step) {
        return Button.builder()
                .item(AdminMenus.ui(model, AdminMenus.item(material, name)))
                .on(ClickKind.LEFT, ctx -> changePrice(ctx, step))
                .on(ClickKind.RIGHT, ctx -> changePrice(ctx, step))
                .on(ClickKind.SHIFT_LEFT, ctx -> changePrice(ctx, step * 10))
                .on(ClickKind.SHIFT_RIGHT, ctx -> changePrice(ctx, step * 10))
                .build();
    }

    private void changePrice(ClickContext ctx, int change) {
        CullingShop.Listing entry = shop().getListing(listingId(ctx));
        if (entry == null) {
            UiSound.ERROR.play(ctx.player());
            return;
        }
        shop().setPrice(entry.id(), entry.price() + change);
        (change > 0 ? UiSound.UP : UiSound.DOWN).play(ctx.player());
        ctx.refresh();
    }

    // shared

    private void openFor(ClickContext ctx, Menu menu, UUID id) {
        UiSound.CLICK.play(ctx.player());
        PaperGUIApi.get().open(ctx.player(), menu, Map.of(TARGET, id));
    }

    private static UUID target(MenuContext ctx) {
        return (UUID) ctx.session().var(TARGET);
    }

    private static String listingId(MenuContext ctx) {
        return (String) ctx.session().var(LISTING);
    }
}
