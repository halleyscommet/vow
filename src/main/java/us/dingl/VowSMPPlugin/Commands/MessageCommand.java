package us.dingl.VowSMPPlugin.Commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.help.HelpTopic;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import us.dingl.VowSMPPlugin.Messages.PrivateMessages;
import us.dingl.VowSMPPlugin.Messages.PublicMessages;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/// /c public <message> floats it above the sender, /c private <player> <message> types it in that player's
/// action bar. Anyone not in ALLOWED doesn't see the command at all.
public final class MessageCommand implements Listener {

    private static final Set<String> ALLOWED = Set.of("_wolfhaley", "ishkabibily");
    /// same trick as GearMenu: Paper shows every command in /help, so the help topics are tied to a
    /// permission that's off for everyone and handed only to ALLOWED
    private static final String HELP_PERMISSION = "vow.c";
    private static final List<String> HELP_TOPICS = List.of("/c", "/vowsmpplugin:c");

    private final VowSMPPlugin plugin;
    private final PrivateMessages privateMessages;
    private final PublicMessages publicMessages;

    public MessageCommand(VowSMPPlugin plugin, PrivateMessages privateMessages, PublicMessages publicMessages) {
        this.plugin = plugin;
        this.privateMessages = privateMessages;
        this.publicMessages = publicMessages;

        PluginManager pm = plugin.getServer().getPluginManager();
        if (pm.getPermission(HELP_PERMISSION) == null) {
            pm.addPermission(new Permission(HELP_PERMISSION, PermissionDefault.FALSE));
        }
        Bukkit.getOnlinePlayers().forEach(this::grantHelp);
        // help topics are built once the server finishes starting, so wait a tick
        Bukkit.getScheduler().runTask(plugin, () -> HELP_TOPICS.forEach(name -> {
            HelpTopic topic = Bukkit.getHelpMap().getHelpTopic(name);
            if (topic != null) topic.amendCanSee(HELP_PERMISSION);
        }));
    }

    private static boolean isAllowed(Player player) {
        return ALLOWED.contains(player.getName().toLowerCase(Locale.ROOT));
    }

    private void grantHelp(Player player) {
        if (isAllowed(player)) player.addAttachment(plugin, HELP_PERMISSION, true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        grantHelp(event.getPlayer());
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("c")
                .requires(source -> source.getSender() instanceof Player player && isAllowed(player))
                .then(Commands.literal("public")
                        .then(Commands.argument("message", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    publicMessages.show((Player) ctx.getSource().getSender(),
                                            StringArgumentType.getString(ctx, "message"));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("private")
                        // string() takes the name with or without quotes
                        .then(Commands.argument("player", StringArgumentType.string())
                                .suggests((ctx, builder) -> {
                                    String typed = builder.getRemainingLowerCase().replace("\"", "");
                                    Bukkit.getOnlinePlayers().stream().map(Player::getName)
                                            .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(typed))
                                            .forEach(builder::suggest);
                                    return builder.buildFuture();
                                })
                                .then(Commands.argument("message", StringArgumentType.greedyString())
                                        .executes(ctx -> sendPrivate((Player) ctx.getSource().getSender(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "message"))))));
    }

    private int sendPrivate(Player sender, String targetName, String message) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            sender.sendMessage(Component.text(targetName + " isn't online.", NamedTextColor.RED));
            return 0;
        }
        privateMessages.send(target, message);
        sender.sendMessage(Component.text("To " + target.getName() + ": ", NamedTextColor.GRAY)
                .append(Component.text(message, NamedTextColor.WHITE)));
        return Command.SINGLE_SUCCESS;
    }
}
