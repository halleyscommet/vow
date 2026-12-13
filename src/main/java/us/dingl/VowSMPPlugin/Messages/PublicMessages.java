package us.dingl.VowSMPPlugin.Messages;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/// Messages that float up out of a player and grow, hang in the air for everyone nearby to read, then fade out.
public final class PublicMessages {

    private static final int RISE_TICKS = 30;
    private static final int FADE_TICKS = 30;
    /// how long it hangs there: time for people to notice it, plus reading time for each character
    private static final int HOLD_BASE_TICKS = 8 * 20;
    private static final double HOLD_TICKS_PER_CHAR = 1.5;

    /// heights above the player's feet. The end clears their name tag
    private static final double START_HEIGHT = 1.0;
    private static final double END_HEIGHT = 2.8;
    private static final float START_SCALE = 0.05f;
    private static final float END_SCALE = 1.5f;
    /// kept free above the text so a low ceiling doesn't swallow it
    private static final double CEILING_GAP = 0.5;

    private static final int BACKGROUND_ALPHA = 0x60;
    /// older clients draw text fainter than this fully solid, so it's gone by then
    private static final int MIN_TEXT_ALPHA = 26;

    private final Plugin plugin;
    private final Set<TextDisplay> displays = new HashSet<>();

    public PublicMessages(Plugin plugin) {
        this.plugin = plugin;
    }

    public void stop() {
        displays.forEach(TextDisplay::remove);
        displays.clear();
    }

    public void show(Player sender, String message) {
        Location feet = sender.getLocation();
        feet.setRotation(0, 0); // the billboard turns it to each viewer
        Location start = feet.clone().add(0, START_HEIGHT, 0);
        double rise = riseRoom(start);

        TextDisplay display = start.getWorld().spawn(start, TextDisplay.class, entity -> {
            entity.setPersistent(false); // never left behind by a restart
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setBrightness(new Display.Brightness(15, 15)); // readable in the dark
            entity.setBackgroundColor(Color.fromARGB(BACKGROUND_ALPHA, 0, 0, 0));
            entity.text(Component.text(message, NamedTextColor.WHITE));
            entity.setTransformation(scaled(START_SCALE));
            // smooths over each tick's step while it rises
            entity.setTeleportDuration(2);
            entity.setInterpolationDuration(2);
        });
        displays.add(display);

        int holdTicks = HOLD_BASE_TICKS + (int) (message.length() * HOLD_TICKS_PER_CHAR);
        new BukkitRunnable() {
            private int tick;

            @Override
            public void run() {
                tick++;
                int fadeTick = tick - RISE_TICKS - holdTicks;
                if (!display.isValid() || fadeTick >= FADE_TICKS) {
                    display.remove();
                    displays.remove(display);
                    cancel();
                    return;
                }

                if (tick <= RISE_TICKS) {
                    double left = 1 - (double) tick / RISE_TICKS;
                    double progress = 1 - left * left * left; // fast at first, settling into place
                    display.teleport(start.clone().add(0, rise * progress, 0));
                    display.setInterpolationDelay(0);
                    display.setTransformation(scaled((float) (START_SCALE + (END_SCALE - START_SCALE) * progress)));
                } else if (fadeTick >= 0) {
                    // the client would blend the opacity as a signed byte, which flickers, so step it instead
                    display.setInterpolationDuration(0);
                    double left = 1 - (double) fadeTick / FADE_TICKS;
                    display.setTextOpacity((byte) (int) (MIN_TEXT_ALPHA + (255 - MIN_TEXT_ALPHA) * left));
                    display.setBackgroundColor(Color.fromARGB((int) (BACKGROUND_ALPHA * left), 0, 0, 0));
                }
            }
        }.runTaskTimer(plugin, 2L, 1L); // clients need to see it small first
    }

    /// how far up it can float before the ceiling
    private static double riseRoom(Location start) {
        double rise = END_HEIGHT - START_HEIGHT;
        RayTraceResult hit = start.getWorld().rayTraceBlocks(start, new Vector(0, 1, 0), rise + CEILING_GAP,
                FluidCollisionMode.NEVER, true);
        if (hit == null) return rise;
        return Math.max(0, hit.getHitPosition().getY() - start.getY() - CEILING_GAP);
    }

    private static Transformation scaled(float scale) {
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale), new Quaternionf());
    }
}
