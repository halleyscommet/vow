package us.dingl.VowSMPPlugin.Messages;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerActionBar;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSystemChatMessage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/// Types messages out in a player's action bar, then holds them there long enough to read.
/// While one is showing, every other action bar packet to that player (ours, vanilla's or another plugin's)
/// is dropped, so nothing can cover it. Ours are sent silently, which skips packet listeners.
public final class PrivateMessages extends PacketListenerAbstract {

    /// the action bar is a single line that runs off the screen, so longer messages are shown in parts
    private static final int MAX_LINE_LENGTH = 50;
    /// how long a finished line stays up: a base, plus reading time for each character
    private static final int HOLD_BASE_TICKS = 3 * 20;
    private static final double HOLD_TICKS_PER_CHAR = 1.2;
    /// clients start fading the action bar after 2 seconds, so a finished line is resent before that
    private static final int RESEND_TICKS = 10;

    private final VowSMPPlugin plugin;
    /// messages that arrive while one is still showing wait their turn
    private final Map<UUID, Deque<Line>> queues = new HashMap<>();
    /// players with a message showing. Read on the netty thread, so it has to be concurrent.
    private final Set<UUID> showing = ConcurrentHashMap.newKeySet();
    private BukkitTask task;

    private static final class Line {
        final String text;
        final int length;
        final int endTick;
        int tick;

        Line(String text) {
            this.text = text;
            this.length = text.codePointCount(0, text.length());
            this.endTick = length + HOLD_BASE_TICKS + (int) (length * HOLD_TICKS_PER_CHAR);
        }

        /// what to send this tick, or null if the client already has it: one more character each tick, then the whole line
        String next() {
            tick++;
            if (tick <= length) return text.substring(0, text.offsetByCodePoints(0, tick));
            return (tick - length) % RESEND_TICKS == 0 ? text : null;
        }

        boolean isDone() {
            return tick >= endTick;
        }
    }

    public PrivateMessages(VowSMPPlugin plugin) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
    }

    public void start() {
        PacketEvents.getAPI().getEventManager().registerListener(this);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        PacketEvents.getAPI().getEventManager().unregisterListener(this);
        queues.clear();
        showing.clear();
    }

    public void send(Player target, String message) {
        Deque<Line> queue = queues.computeIfAbsent(target.getUniqueId(), id -> new ArrayDeque<>());
        split(message).forEach(line -> queue.add(new Line(line)));
        showing.add(target.getUniqueId());
    }

    private void tick() {
        for (Iterator<Map.Entry<UUID, Deque<Line>>> it = queues.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Deque<Line>> entry = it.next();
            UUID id = entry.getKey();
            Deque<Line> queue = entry.getValue();
            Player player = Bukkit.getPlayer(id);
            if (player == null) { // logged off
                it.remove();
                showing.remove(id);
                continue;
            }

            Line line = queue.getFirst();
            String text = line.next();
            if (text != null) {
                PacketEvents.getAPI().getPlayerManager().sendPacketSilently(player,
                        new WrapperPlayServerActionBar(Component.text(text, NamedTextColor.WHITE)));
            }
            if (!line.isDone()) continue;

            queue.removeFirst();
            if (queue.isEmpty()) {
                it.remove();
                showing.remove(id);
                plugin.getLivesActionBar().update(id); // anything else fades out on its own
            }
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (showing.isEmpty()) return;
        UUID id = event.getUser().getUUID();
        if (id == null || !showing.contains(id)) return;

        if (event.getPacketType() == PacketType.Play.Server.ACTION_BAR) {
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Server.SYSTEM_CHAT_MESSAGE
                && new WrapperPlayServerSystemChatMessage(event).isOverlay()) {
            event.setCancelled(true); // vanilla's own, like "You can only sleep at night"
        }
    }

    /// breaks a message into lines that fit, between words unless a single word is too long
    private static List<String> split(String message) {
        List<String> lines = new ArrayList<>();
        String rest = message.strip();
        while (rest.length() > MAX_LINE_LENGTH) {
            int cut = rest.lastIndexOf(' ', MAX_LINE_LENGTH);
            if (cut <= 0) {
                cut = MAX_LINE_LENGTH;
                if (Character.isHighSurrogate(rest.charAt(cut - 1))) cut--; // don't cut an emoji in half
            }
            lines.add(rest.substring(0, cut).strip());
            rest = rest.substring(cut).strip();
        }
        if (!rest.isEmpty()) lines.add(rest);
        return lines;
    }
}
