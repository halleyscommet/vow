package us.dingl.VowSMPPlugin.Commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.entity.Player;
import us.dingl.VowSMPPlugin.Items.PlayerTracker;

/// /tracker - hands out a PlayerTracker book. Anyone not on its list doesn't see the command at all.
public final class TrackerCommand {

    private final PlayerTracker tracker;

    public TrackerCommand(PlayerTracker tracker) {
        this.tracker = tracker;
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("tracker")
                .requires(source -> source.getSender() instanceof Player player && PlayerTracker.isAllowed(player))
                .executes(ctx -> {
                    Player player = (Player) ctx.getSource().getSender();
                    player.getInventory().addItem(tracker.createBook(0)).values()
                            .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
                    return Command.SINGLE_SUCCESS;
                });
    }
}
