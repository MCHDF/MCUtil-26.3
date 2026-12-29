package moe.mchdf.util;

import moe.mchdf.util.command.HomeCommand;
import moe.mchdf.util.command.InvSeeCommand;
import moe.mchdf.util.command.NickCommand;
import moe.mchdf.util.command.RestartCommand;
import moe.mchdf.util.command.ShopCommand;
import moe.mchdf.util.command.StopCommand;
import moe.mchdf.util.command.TpaCommand;
import moe.mchdf.util.command.VanishCommand;
import moe.mchdf.util.command.GachaCommand;
import moe.mchdf.util.command.CharmCommand;
import moe.mchdf.util.command.ClaimCommand;
import moe.mchdf.util.command.DungeonCommand;
import moe.mchdf.util.command.MaintenanceCommand;
import moe.mchdf.util.command.ShardCommand;
import moe.mchdf.util.custom.BackpackListener;
import moe.mchdf.util.custom.BindingListener;
import moe.mchdf.util.custom.CharmListener;
import moe.mchdf.util.custom.GuardianSpirit;
import moe.mchdf.util.custom.ItemGuardListener;
import moe.mchdf.util.custom.ToolListener;
import moe.mchdf.util.custom.UsableItemListener;
import moe.mchdf.util.dungeon.DungeonManager;
import moe.mchdf.util.store.PlayerStore;
import moe.mchdf.util.gacha.GachaManager;
import moe.mchdf.util.listener.CommandHideListener;
import moe.mchdf.util.listener.EnchantAnnounceListener;
import moe.mchdf.util.listener.InvSeeGuardListener;
import moe.mchdf.util.listener.MotdListener;
import moe.mchdf.util.listener.OpSleepListener;
import moe.mchdf.util.listener.OpStealthListener;
import moe.mchdf.util.listener.OreAlertListener;
import moe.mchdf.util.listener.ServerIconListener;
import moe.mchdf.util.listener.SidebarListener;
import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.offline.OfflineInventoryManager;
import moe.mchdf.util.shop.ChatPrompt;
import moe.mchdf.util.shop.ShopManager;
import moe.mchdf.util.shop.ShopMenus;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;
import java.util.logging.Level;

public final class Util extends JavaPlugin {

    private OfflineInventoryManager offlineInventories;
    private SidebarListener sidebar;
    private OpSleepListener opSleep;
    private RestartCommand restart;
    private ShopManager shops;
    private CharmListener charms;
    private BackpackListener backpacks;
    private GuardianSpirit guardians;
    private DungeonManager dungeons;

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

        HomeCommand home = new HomeCommand();  // costs a return feather; see HomeCommand
        registerCommand("sethome", home);
        registerCommand("home", home);

        restart = new RestartCommand(this);
        registerCommand("restart", restart);
        registerEvents(restart);
        registerCommand("stop", new StopCommand(restart));

        enableShops();

        saveDefaultConfig();
        PlayerStore store = new PlayerStore(this);

        // Gacha items: binding and guards first, then what each item does.
        registerEvents(new BindingListener(this, store));
        registerEvents(new ItemGuardListener(this, shops));
        registerEvents(new UsableItemListener(this, store));
        charms = new CharmListener(this, store);
        registerEvents(charms);
        registerCommand("charm", new CharmCommand(charms));
        registerEvents(new ToolListener(this));
        backpacks = new BackpackListener(this, store);
        registerEvents(backpacks);
        guardians = new GuardianSpirit(this);
        registerEvents(guardians);
        ShardCommand shard = new ShardCommand(this, store);
        registerEvents(shard);
        registerCommand("shard", shard);
        ClaimCommand claim = new ClaimCommand(this, store);
        registerEvents(claim);
        registerCommand("claim", claim);

        GachaManager gacha = new GachaManager(this, store);
        registerEvents(gacha);
        registerCommand("gacha", new GachaCommand(gacha, store));

        registerEvents(ModLink.open(this));
        dungeons = new DungeonManager(this, store);
        registerEvents(dungeons);
        registerCommand("dungeon", new DungeonCommand(dungeons));

        Maintenance.load(this);
        registerCommand("maintenance", new MaintenanceCommand(shops, shard, dungeons));
    }

    /** Shops depend on shops.db; if it can't be opened, the rest of the plugin still runs. */
    private void enableShops() {
        try {
            shops = new ShopManager(this);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Shops are disabled: could not open shops.db", e);
            return;
        }
        registerEvents(shops);
        shops.sweepOrphans();
        ChatPrompt prompt = new ChatPrompt(this);
        registerEvents(prompt);
        ShopMenus shopMenus = new ShopMenus(this, shops, prompt);
        registerEvents(shopMenus);
        shops.onAdminSneakClick(shopMenus::openEditor);
        registerCommand("shop", new ShopCommand(shops, shopMenus));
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
        if (dungeons != null) {
            dungeons.shutdown();
        }
        if (guardians != null) {
            guardians.shutdown();
        }
        if (backpacks != null) {
            backpacks.shutdown();
        }
        if (charms != null) {
            charms.shutdown();
        }
        if (shops != null) {
            shops.close();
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
