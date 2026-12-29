package moe.mchdf.util.mod;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * The connection to players who have the MCUtil mod (MCHDF/MCUtil-mod). The mod says hello when it sees the
 * plugin's channel; from then on {@link #has} is true for that player and the dungeon shows them its state through
 * {@link Wire} messages. For everyone else nothing is ever sent, and they keep the display made of vanilla parts.
 *
 * <p>Main thread only.
 */
public final class ModLink implements Listener {

    /** The last state message of each type a player was sent, for {@link #state}. An entry means: has the mod. */
    private static final Map<UUID, Map<Class<?>, Object>> PLAYERS = new HashMap<>();
    private static final Map<Class<?>, List<BiConsumer<Player, Wire.Message>>> LISTENERS = new HashMap<>();
    private static Plugin plugin;

    private ModLink() {
    }

    /** Opens the channel. Called once when the plugin starts. */
    public static ModLink open(Plugin plugin) {
        ModLink.plugin = plugin;
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, Wire.CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, Wire.CHANNEL,
                (channel, player, bytes) -> receive(player, Wire.read(bytes)));
        return new ModLink();
    }

    /** Whether the player's client has the mod in a version this plugin can talk to. */
    public static boolean has(Player player) {
        return PLAYERS.containsKey(player.getUniqueId());
    }

    /** Sends the message, or does nothing if the player does not have the mod. */
    public static void send(Player player, Wire.Message message) {
        if (has(player)) {
            player.sendPluginMessage(plugin, Wire.CHANNEL, Wire.write(message));
        }
    }

    /** Sends a state message unless the player was already sent an equal one. */
    public static void state(Player player, Wire.Message message) {
        state(player, message, message);
    }

    /**
     * Sends a state message unless the last one of its type had an equal {@code key}: whatever in it is worth a new
     * message. Leave out of the key what the mod counts on by itself, such as a time running down.
     */
    public static void state(Player player, Wire.Message message, Object key) {
        Map<Class<?>, Object> sent = PLAYERS.get(player.getUniqueId());
        if (sent != null && !key.equals(sent.put(message.getClass(), key))) {
            send(player, message);
        }
    }

    /** Forgets what the player was sent, so the next {@link #state} of every type goes out again. */
    public static void forget(Player player) {
        Map<Class<?>, Object> sent = PLAYERS.get(player.getUniqueId());
        if (sent != null) {
            sent.clear();
        }
    }

    /**
     * Calls the listener for every message of this type from a player with the mod. A client can send anything at
     * any time: the listener checks that the player may do this right now, as it would for a click.
     */
    public static <T extends Wire.Message> void on(Class<T> type, BiConsumer<Player, T> listener) {
        LISTENERS.computeIfAbsent(type, key -> new ArrayList<>())
                .add((player, message) -> listener.accept(player, type.cast(message)));
    }

    private static void receive(Player player, Wire.Message message) {
        if (message instanceof Wire.Hello hello) {
            // A mod greets again until it hears the answer, and has heard nothing else before that either. The answer
            // goes out to any version: a mod of another one tells its player about it.
            if (hello.version() == Wire.VERSION) {
                PLAYERS.put(player.getUniqueId(), new HashMap<>());
            }
            player.sendPluginMessage(plugin, Wire.CHANNEL,
                    Wire.write(new Wire.Welcome(Wire.VERSION, plugin.getPluginMeta().getVersion())));
            return;
        }
        if (message == null || !has(player)) {
            return;
        }
        for (BiConsumer<Player, Wire.Message> listener : LISTENERS.getOrDefault(message.getClass(), List.of())) {
            try {
                listener.accept(player, message);
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Could not handle " + message + " from " + player.getName(), e);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PLAYERS.remove(event.getPlayer().getUniqueId());
    }
}
