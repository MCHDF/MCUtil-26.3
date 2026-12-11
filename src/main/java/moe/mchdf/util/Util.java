package moe.mchdf.util;

import moe.mchdf.util.command.HomeCommand;
import moe.mchdf.util.command.InvSeeCommand;
import moe.mchdf.util.command.NickCommand;
import moe.mchdf.util.command.RestartCommand;
import moe.mchdf.util.command.TpaCommand;
import moe.mchdf.util.command.VanishCommand;
import moe.mchdf.util.listener.CommandHideListener;
import moe.mchdf.util.listener.EnchantAnnounceListener;
import moe.mchdf.util.listener.InvSeeGuardListener;
import moe.mchdf.util.listener.MotdListener;
import moe.mchdf.util.listener.OpSleepListener;
import moe.mchdf.util.listener.OpStealthListener;
import moe.mchdf.util.listener.OreAlertListener;
import moe.mchdf.util.listener.ServerIconListener;
import moe.mchdf.util.listener.SidebarListener;
import moe.mchdf.util.offline.OfflineInventoryManager;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public final class Util extends JavaPlugin {

    private OfflineInventoryManager offlineInventories;
    private SidebarListener sidebar;
    private OpSleepListener opSleep;
    private RestartCommand restart;

    @Override
    public void onEnable() {
        OpStealthListener stealth = new OpStealthListener(this);
        registerEvents(stealth);
        // Re-sync visibility every second so OP status changes apply immediately.
        getServer().getScheduler().runTaskTimer(this, stealth::syncVisibility, 20L, 20L);
        registerCommand("vanish", new VanishCommand(stealth));

        opSleep = new OpSleepListener();
        registerEvents(opSleep);
        opSleep.syncAll();
        getServer().getScheduler().runTaskTimer(this, opSleep::syncAll, 20L, 20L);

        NickCommand nick = new NickCommand();
        registerCommand("nick", nick);
        registerEvents(nick);

        registerEvents(new CommandHideListener());
        registerEvents(new ServerIconListener(this));
        registerEvents(new MotdListener());
        registerEvents(new OreAlertListener(this));
        registerEvents(new EnchantAnnounceListener(this));

        sidebar = new SidebarListener();
        registerEvents(sidebar);
        sidebar.showToAll();
        // Every 5 ticks (0.25s) so the coordinates follow the player smoothly.
        getServer().getScheduler().runTaskTimer(this, sidebar::update, 5L, 5L);

        offlineInventories = new OfflineInventoryManager(this);
        registerEvents(offlineInventories);
        registerCommand("isee", new InvSeeCommand(InvSeeCommand.Kind.INVENTORY, offlineInventories));
        registerCommand("esee", new InvSeeCommand(InvSeeCommand.Kind.ENDER_CHEST, offlineInventories));
        registerEvents(new InvSeeGuardListener());

        TpaCommand tpa = new TpaCommand(this);
        registerCommand("tpa", tpa);
        registerCommand("tpaccept", tpa);
        registerCommand("tpdeny", tpa);
        registerEvents(tpa);

        HomeCommand home = new HomeCommand();
        registerCommand("sethome", home);
        registerCommand("home", home);

        restart = new RestartCommand(this);
        registerCommand("restart", restart);
        registerEvents(restart);
    }

    @Override
    public void onDisable() {
        if (restart != null) {
            restart.stop();
        }
        if (opSleep != null) {
            opSleep.resetAll();
        }
        if (sidebar != null) {
            sidebar.hideFromAll();
        }
        if (offlineInventories != null) {
            offlineInventories.closeAll();
        }
    }

    private void registerEvents(Listener listener) {
        getServer().getPluginManager().registerEvents(listener, this);
    }

    private <T extends CommandExecutor & TabCompleter> void registerCommand(String name, T handler) {
        PluginCommand command = Objects.requireNonNull(getCommand(name), name);
        command.setExecutor(handler);
        command.setTabCompleter(handler);
    }
}
