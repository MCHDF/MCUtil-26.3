package moe.mchdf.util;

import moe.mchdf.util.command.InvSeeCommand;
import moe.mchdf.util.listener.MotdListener;
import moe.mchdf.util.listener.OpStealthListener;
import moe.mchdf.util.listener.ServerIconListener;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public final class Util extends JavaPlugin {

    @Override
    public void onEnable() {
        OpStealthListener stealth = new OpStealthListener(this);
        getServer().getPluginManager().registerEvents(stealth, this);
        // Re-sync visibility every second so OP status changes apply immediately.
        getServer().getScheduler().runTaskTimer(this, stealth::syncVisibility, 20L, 20L);

        getServer().getPluginManager().registerEvents(new ServerIconListener(this), this);
        getServer().getPluginManager().registerEvents(new MotdListener(), this);

        InvSeeCommand invSee = new InvSeeCommand();
        PluginCommand isee = Objects.requireNonNull(getCommand("isee"));
        isee.setExecutor(invSee);
        isee.setTabCompleter(invSee);
        getServer().getPluginManager().registerEvents(invSee, this);
    }

    @Override
    public void onDisable() {
    }
}
