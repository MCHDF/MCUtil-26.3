package moe.mchdf.util;

import moe.mchdf.util.listener.OpStealthListener;
import org.bukkit.plugin.java.JavaPlugin;

public final class Util extends JavaPlugin {

    @Override
    public void onEnable() {
        OpStealthListener stealth = new OpStealthListener(this);
        getServer().getPluginManager().registerEvents(stealth, this);
        // Re-sync visibility every second so OP status changes apply immediately.
        getServer().getScheduler().runTaskTimer(this, stealth::syncVisibility, 20L, 20L);
    }

    @Override
    public void onDisable() {
    }
}
