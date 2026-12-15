package moe.mchdf.util.listener;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;

/**
 * Shows the server MOTD in the multiplayer server list:
 * bold text with a white to sky-blue gradient. A server started with {@code -Dmcutil.test=true}
 * (the Gradle {@code runServer} task sets it) gets a second line marking it as a test server.
 */
public final class MotdListener implements Listener {

    private static final Component MOTD = MiniMessage.miniMessage()
            .deserialize("<bold><gradient:#FFFFFF:#55CCFF>로겜동 야생 서버</gradient></bold>"
                    + (Boolean.getBoolean("mcutil.test") ? "<newline><yellow>테스트 서버</yellow>" : ""));

    @EventHandler
    public void onPing(ServerListPingEvent event) {
        event.motd(MOTD);
    }
}
