package us.dingl.VowSMPPlugin.Vows;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

/// base for "you can't use X" downsides that several vows share, like {@link TurtleMasterBan}.
///
/// Each ban has its own marker interface, and a vow takes the ban on by implementing it. The ban itself
/// is one Listener registered in VowSMPPlugin - its handlers check {@link #isBanned} and call {@link #denied}.
public abstract class VowBan implements Listener {

    protected final VowSMPPlugin plugin;
    private final Class<?> marker;
    private final Component deniedMessage;

    /// {@code marker} is the interface vows implement to take this ban; {@code thing} finishes "You can't use ..."
    protected VowBan(VowSMPPlugin plugin, Class<?> marker, String thing) {
        this.plugin = plugin;
        this.marker = marker;
        this.deniedMessage = Component.text("You can't use " + thing, NamedTextColor.RED);
    }

    /// true if this is a player holding at least one vow with this ban
    protected boolean isBanned(Entity entity) {
        return entity instanceof Player player && plugin.getVowManager().getVows(player.getUniqueId()).stream()
                .anyMatch(marker::isInstance);
    }

    /// tells them why nothing happened
    protected void denied(Player player) {
        player.sendActionBar(deniedMessage);
    }
}
