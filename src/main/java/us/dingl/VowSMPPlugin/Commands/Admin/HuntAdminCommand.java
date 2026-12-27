package us.dingl.VowSMPPlugin.Commands.Admin;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import us.dingl.VowSMPPlugin.Commands.Vow.CommandUtil;
import us.dingl.VowSMPPlugin.Commands.Vow.SubCommand;
import us.dingl.VowSMPPlugin.Hunt.HuntManager;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.UUID;

/// /vow admin hunt roll|on|off|clear|list, /vow admin hunt set <player> <target>, /vow admin hunt unset <player> -
/// the event where everyone tracks another player
public class HuntAdminCommand implements SubCommand {

    private final VowSMPPlugin plugin;

    public HuntAdminCommand(VowSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("hunt")
                .then(Commands.literal("roll").executes(ctx -> result(ctx, plugin.getHuntManager().roll(),
                        "Rolled everyone online a new target.",
                        "Needs at least 2 players online, and the compasses turned off.")))
                .then(Commands.literal("on").executes(ctx -> result(ctx, plugin.getHuntManager().setActive(true),
                        "Everyone with a target has a compass now.", "Already on, or nobody has a target yet.")))
                .then(Commands.literal("off").executes(ctx -> result(ctx, plugin.getHuntManager().setActive(false),
                        "Took the compasses back.", "The compasses are already off.")))
                .then(Commands.literal("clear").executes(ctx -> result(ctx, plugin.getHuntManager().clear(),
                        "Nobody has a target now.", "Nobody has a target, or the compasses are still on.")))
                .then(Commands.literal("list").executes(this::list))
                .then(Commands.literal("set").then(playerArg("player").then(playerArg("target").executes(this::set))))
                .then(Commands.literal("unset").then(playerArg("player").executes(this::unset)));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> playerArg(String name) {
        return Commands.argument(name, StringArgumentType.word())
                .suggests((ctx, builder) -> {
                    plugin.getLoggedPlayers().forEach(id -> builder.suggest(plugin.getPlayerName(id)));
                    return builder.buildFuture();
                });
    }

    private int result(CommandContext<CommandSourceStack> ctx, boolean success, String done, String failed) {
        ctx.getSource().getSender().sendMessage(success
                ? Component.text(done, NamedTextColor.GOLD)
                : Component.text(failed, NamedTextColor.RED));
        return Command.SINGLE_SUCCESS;
    }

    private int set(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        String hunterName = StringArgumentType.getString(ctx, "player");
        String targetName = StringArgumentType.getString(ctx, "target");

        CommandUtil.lookupUuid(plugin, hunterName, hunter -> CommandUtil.lookupUuid(plugin, targetName, target -> {
            if (hunter == null || target == null) {
                sender.sendMessage(Component.text("No player named " + (hunter == null ? hunterName : targetName),
                        NamedTextColor.RED));
            } else if (hunter.equals(target)) {
                sender.sendMessage(Component.text("They can't track themselves.", NamedTextColor.RED));
            } else {
                setTarget(plugin, sender, hunter, target);
            }
        }));
        return Command.SINGLE_SUCCESS;
    }

    private int unset(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        CommandUtil.lookupUuid(plugin, name, id -> {
            if (id == null) {
                sender.sendMessage(Component.text("No player named " + name, NamedTextColor.RED));
            } else {
                setTarget(plugin, sender, id, null);
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    /// changes a target and tells the admin, including anyone else who had to be moved. Shared with the panel.
    public static void setTarget(VowSMPPlugin plugin, CommandSender sender, UUID hunter, UUID target) {
        var others = plugin.getHuntManager().setTarget(hunter, target);
        sender.sendMessage(describe(plugin, hunter));
        for (UUID other : others) {
            sender.sendMessage(Component.text("To avoid overlap: ", NamedTextColor.GRAY).append(describe(plugin, other)));
        }
    }

    private static Component describe(VowSMPPlugin plugin, UUID hunter) {
        UUID target = plugin.getHuntManager().getTarget(hunter);
        return target == null
                ? Component.text(plugin.getPlayerName(hunter) + " has no target now", NamedTextColor.YELLOW)
                : Component.text(plugin.getPlayerName(hunter) + " is tracking " + plugin.getPlayerName(target), NamedTextColor.GOLD);
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        HuntManager hunt = plugin.getHuntManager();
        sender.sendMessage(Component.text("Compasses are " + (hunt.isActive() ? "on" : "off")
                + (hunt.getTargets().isEmpty() ? ", and nobody has a target." : ":"), NamedTextColor.YELLOW));
        hunt.getTargets().keySet().forEach(hunter -> sender.sendMessage(describe(plugin, hunter)));
        return Command.SINGLE_SUCCESS;
    }
}
