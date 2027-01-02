package moe.mchdf.util.mod;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.lang.module.ModuleDescriptor.Version;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * The connection to players who have the MCUtil mod (MCHDF/MCUtil-mod). The mod says hello when it sees the
 * plugin's channel; from then on {@link #has} is true for that player and the dungeon shows them its state through
 * {@link Wire} messages. For everyone else nothing is ever sent, and they keep the display made of vanilla parts.
 * Whoever greets with a mod from before {@link #NEEDED} is asked in chat to update it.
 *
 * <p>Main thread only.
 */
public final class ModLink implements Listener {

    /** The first version of the mod that has everything the plugin uses. */
    private static final String NEEDED = "1.4.0";
    private static final String DOWNLOAD_URL = "https://github.com/MCHDF/MCUtil-mod/releases/latest";

    /** The last state message of each type a player was sent, for {@link #state}. An entry means: has the mod. */
    private static final Map<UUID, Map<Class<?>, Object>> PLAYERS = new HashMap<>();
    /** The version of the mod each player greeted with, also of one the plugin cannot talk to. */
    private static final Map<UUID, String> VERSIONS = new HashMap<>();
    /** What each player's mod can draw all by itself ({@link Wire.Hello#draws}). */
    private static final Map<UUID, List<String>> DRAWS = new HashMap<>();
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

    /**
     * Whether the player's mod has said that it draws the thing of this name all by itself. What is left to the mod
     * like that nobody else may meet: they would be hurt by what they cannot see.
     */
    public static boolean draws(Player player, String id) {
        return has(player) && DRAWS.getOrDefault(player.getUniqueId(), List.of()).contains(id);
    }

    /**
     * Whether the player has the mod, but one from before this version. A beta comes before its release, and a mod
     * whose version cannot be read before all of them.
     */
    public static boolean isOlder(Player player, String version) {
        String mod = VERSIONS.get(player.getUniqueId());
        if (mod == null) {
            return false;
        }
        try {
            // Version would take what follows a + for a beta, but that only names the build.
            return Version.parse(mod.replaceFirst("\\+.*", "")).compareTo(Version.parse(version)) < 0;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /**
     * Sends the message, or does nothing if the player does not have the mod. Nor while the plugin shuts down, when it
     * may send nothing any more: whoever puts things in order then need not care.
     */
    public static void send(Player player, Wire.Message message) {
        if (has(player) && plugin.isEnabled()) {
            player.sendPluginMessage(plugin, Wire.CHANNEL, Wire.write(message));
        }
    }

    /** Sends a state message unless the player was already sent an equal one. */
    public static void state(Player player, Wire.Message message) {
        state(player, message, message);
    }

    /**
     * Sends a state message unless the last one of its type had an equal {@code key}: whatever in it is worth a new
     * message. Leave out of the key what the mod counts on by itself, such as a time running down. Returns whether
     * the message went out.
     */
    public static boolean state(Player player, Wire.Message message, Object key) {
        Map<Class<?>, Object> sent = PLAYERS.get(player.getUniqueId());
        if (sent == null || key.equals(sent.put(message.getClass(), key))) {
            return false;
        }
        send(player, message);
        return true;
    }

    /** Whether the player was sent any state of this type since their mod said hello, or since {@link #forget}. */
    public static boolean told(Player player, Class<? extends Wire.Message> type) {
        Map<Class<?>, Object> sent = PLAYERS.get(player.getUniqueId());
        return sent != null && sent.containsKey(type);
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
                // Mods from before that field say nothing about it.
                DRAWS.put(player.getUniqueId(), Objects.requireNonNullElse(hello.draws(), List.of()));
            }
            player.sendPluginMessage(plugin, Wire.CHANNEL,
                    Wire.write(new Wire.Welcome(Wire.VERSION, plugin.getPluginMeta().getVersion())));
            String mod = Objects.requireNonNullElse(hello.mod(), "");
            // Once per connection, however often the mod greets before it hears the answer.
            if (VERSIONS.put(player.getUniqueId(), mod) == null && isOlder(player, NEEDED)) {
                askToUpdate(player, mod);
            }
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

    private static void askToUpdate(Player player, String version) {
        player.sendMessage(Component.text("[MCUtil 모드] ", NamedTextColor.GOLD)
                .append(Component.text("지금 모드(" + version + ")는 구버전이라 비도가 간단한 모습으로만 보이고, 공허의 여왕이나 일부 유물, 보스 등장 장면도 나오지 않을 수 있어요. " + NEEDED
                        + " 이상으로 업데이트해 주세요. ", NamedTextColor.YELLOW))
                .append(Component.text("[새 버전 받기]", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.openUrl(DOWNLOAD_URL))
                        .hoverEvent(HoverEvent.showText(Component.text("클릭하면 다운로드 페이지를 열어요\n" + DOWNLOAD_URL,
                                NamedTextColor.GRAY)))));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PLAYERS.remove(event.getPlayer().getUniqueId());
        VERSIONS.remove(event.getPlayer().getUniqueId());
        DRAWS.remove(event.getPlayer().getUniqueId());
    }
}
