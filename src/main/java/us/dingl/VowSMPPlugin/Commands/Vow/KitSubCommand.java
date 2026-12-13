package us.dingl.VowSMPPlugin.Commands.Vow;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.entity.Player;
import us.dingl.VowSMPPlugin.Guis.KitMenu;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

/// /vow kit - opens KitMenu. Anyone not on its list doesn't see the command at all.
public class KitSubCommand implements SubCommand {

    private final VowSMPPlugin plugin;

    public KitSubCommand(VowSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("kit")
                .requires(source -> source.getSender() instanceof Player player && KitMenu.isAllowed(player))
                .executes(ctx -> {
                    plugin.getKitMenu().open((Player) ctx.getSource().getSender());
                    return Command.SINGLE_SUCCESS;
                });
    }
}
