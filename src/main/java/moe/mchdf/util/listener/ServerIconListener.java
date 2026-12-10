package moe.mchdf.util.listener;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.CachedServerIcon;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.logging.Level;

/**
 * Sends the bundled 64x64 server-icon.png in the multiplayer server list,
 * overriding any server-icon.png in the server folder.
 */
public final class ServerIconListener implements Listener {

    private final CachedServerIcon icon;

    public ServerIconListener(Plugin plugin) {
        this.icon = load(plugin);
    }

    private static CachedServerIcon load(Plugin plugin) {
        try (InputStream in = plugin.getResource("server-icon.png")) {
            if (in == null) {
                plugin.getLogger().warning("server-icon.png is missing from the plugin jar.");
                return null;
            }
            BufferedImage image = ImageIO.read(in);
            return Bukkit.loadServerIcon(image);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load server icon", e);
            return null;
        }
    }

    @EventHandler
    public void onPing(ServerListPingEvent event) {
        if (icon != null) {
            event.setServerIcon(icon);
        }
    }
}
