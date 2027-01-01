package us.dingl.VowSMPPlugin.Commands.Admin;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import us.dingl.VowSMPPlugin.Commands.Vow.CommandUtil;
import us.dingl.VowSMPPlugin.Commands.Vow.SubCommand;
import us.dingl.VowSMPPlugin.Culling.CullingManager;
import us.dingl.VowSMPPlugin.Culling.CullingState;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.UUID;
import java.util.function.BiFunction;

/// /vow admin culling - everything the Culling Games page of the panel does, plus setting the webhook
public class CullingAdminCommand implements SubCommand {

    private final VowSMPPlugin plugin;

    public CullingAdminCommand(VowSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("culling")
                .then(Commands.literal("start").executes(ctx -> result(sender(ctx), manager().start(),
                        "The Culling Games have started.", "Already running, or fewer than 2 players have a tier.")))
                .then(Commands.literal("stop").executes(ctx -> result(sender(ctx), manager().stop(),
                        "Stopped.", "The Culling Games aren't running.")))
                .then(Commands.literal("pause").executes(ctx -> result(sender(ctx), manager().setPaused(true),
                        "Paused.", "Not running, or already paused.")))
                .then(Commands.literal("resume").executes(ctx -> result(sender(ctx), manager().setPaused(false),
                        "Resumed.", "Not running, or not paused.")))
                .then(Commands.literal("status").executes(this::status))
                .then(Commands.literal("tier").then(playerArg("player")
                        .then(Commands.argument("tier", IntegerArgumentType.integer(0, CullingManager.TIERS))
                                .executes(ctx -> withPlayer(ctx, "player", (sender, id) -> {
                                    int tier = IntegerArgumentType.getInteger(ctx, "tier");
                                    manager().setTier(id, tier);
                                    return result(sender, true, plugin.getPlayerName(id)
                                            + (tier == 0 ? " has no tier now." : " is tier " + tier + "."), "");
                                })))))
                .then(Commands.literal("points").then(playerArg("player")
                        .then(Commands.argument("change", IntegerArgumentType.integer())
                                .executes(ctx -> withPlayer(ctx, "player", (sender, id) -> {
                                    boolean changed = manager().addPoints(id, IntegerArgumentType.getInteger(ctx, "change"));
                                    CullingState.Entry entry = manager().state().get(id);
                                    return result(sender, changed,
                                            plugin.getPlayerName(id) + " has " + (entry == null ? 0 : entry.points()) + " points.",
                                            "Nothing changed. Are they in the event?");
                                })))))
                .then(Commands.literal("revive").then(playerArg("player")
                        .executes(ctx -> withPlayer(ctx, "player", (sender, id) -> result(sender, manager().revive(id),
                                plugin.getPlayerName(id) + " is back in with 0 points.", "They aren't out.")))))
                .then(Commands.literal("eliminate").then(playerArg("player")
                        .executes(ctx -> withPlayer(ctx, "player", (sender, id) -> eliminate(sender, id, null)))
                        .then(playerArg("pointsto").executes(ctx -> withPlayer(ctx, "player", (sender, id) ->
                                withPlayer(ctx, "pointsto", (s, recipient) -> eliminate(s, id, recipient)))))))
                .then(Commands.literal("webhook")
                        .then(Commands.literal("test").executes(ctx -> {
                            boolean set = manager().webhook().isSet();
                            if (set) manager().webhook().send("Culling Games webhook test.");
                            return result(sender(ctx), set, "Sent. Check the channel, or the console if nothing shows.",
                                    "No webhook is set.");
                        }))
                        .then(Commands.literal("set").then(Commands.argument("url", StringArgumentType.greedyString())
                                .executes(ctx -> result(sender(ctx),
                                        manager().setWebhook(StringArgumentType.getString(ctx, "url").trim()),
                                        "Webhook saved.", "That isn't a Discord webhook URL.")))))
                .then(Commands.literal("villager")
                        .then(Commands.literal("spawn").executes(ctx -> {
                            if (!(sender(ctx) instanceof Player player)) {
                                return result(sender(ctx), false, "", "Only a player can do that.");
                            }
                            plugin.getCullingShop().spawnVillager(player.getLocation());
                            return result(player, true, "Spawned a shop villager.", "");
                        }))
                        .then(Commands.literal("remove").executes(ctx -> {
                            int removed = plugin.getCullingShop().removeVillagers();
                            return result(sender(ctx), removed > 0, "Removed " + removed + " shop villager(s).",
                                    "No shop villagers in loaded chunks.");
                        })))
                .then(LeaderboardCommands.build("board", "Culling Games board", plugin.getCullingLeaderboard()));
    }

    private CullingManager manager() {
        return plugin.getCullingManager();
    }

    private static CommandSender sender(CommandContext<CommandSourceStack> ctx) {
        return ctx.getSource().getSender();
    }

    private int eliminate(CommandSender sender, UUID id, UUID recipient) {
        return result(sender, manager().eliminate(id, recipient), plugin.getPlayerName(id) + " is out.",
                "Both players have to be in the event.");
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> playerArg(String name) {
        return Commands.argument(name, StringArgumentType.word())
                .suggests((ctx, builder) -> {
                    plugin.getLoggedPlayers().forEach(id -> builder.suggest(plugin.getPlayerName(id)));
                    return builder.buildFuture();
                });
    }

    /// looks the named player up, then runs {@code then} with them
    private int withPlayer(CommandContext<CommandSourceStack> ctx, String argument,
                           BiFunction<CommandSender, UUID, Integer> then) {
        CommandSender sender = sender(ctx);
        String name = StringArgumentType.getString(ctx, argument);
        CommandUtil.lookupUuid(plugin, name, id -> {
            if (id == null) {
                result(sender, false, "", "No player named " + name);
            } else {
                then.apply(sender, id);
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private static int result(CommandSender sender, boolean success, String done, String failed) {
        sender.sendMessage(success
                ? Component.text(done, NamedTextColor.GOLD)
                : Component.text(failed, NamedTextColor.RED));
        return Command.SINGLE_SUCCESS;
    }

    private int status(CommandContext<CommandSourceStack> ctx) {
        CullingState state = manager().state();
        CommandSender sender = sender(ctx);
        sender.sendMessage(Component.text("Culling Games: "
                + (!state.isActive() ? "not running" : state.isPaused() ? "paused" : "running")
                + ", webhook " + (manager().webhook().isSet() ? "set" : "not set"), NamedTextColor.YELLOW));
        state.entries().forEach((id, entry) -> sender.sendMessage(plugin.getPlayerName(id)
                + ": tier " + entry.tier()
                + (entry.playing() ? (entry.out() ? ", out" : ", " + entry.points() + " points") : "")));
        return Command.SINGLE_SUCCESS;
    }
}
