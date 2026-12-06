package us.dingl.VowSMPPlugin.Vows;

import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.EntityPlaceEvent;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

/// players with a vow that implements {@link Banned} can't put TNT minecarts down.
/// Unlike Turtle Master there's nothing to block from other people - being immune to their carts would be a buff.
public final class TntMinecartBan extends VowBan {

    /// marker for vows that come with the ban
    public interface Banned {}

    public TntMinecartBan(VowSMPPlugin plugin) {
        super(plugin, Banned.class, "TNT minecarts");
    }

    /// they keep the minecart instead of losing it
    @EventHandler(ignoreCancelled = true)
    public void onPlace(EntityPlaceEvent event) {
        if (event.getEntity() instanceof ExplosiveMinecart && event.getPlayer() != null && isBanned(event.getPlayer())) {
            event.setCancelled(true);
            denied(event.getPlayer());
        }
    }
}
