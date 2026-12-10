package moe.mchdf.util.offline;

import moe.mchdf.util.command.InvSeeCommand.Kind;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Opens an offline player's inventory or ender chest from their .dat file as an editable chest.
 * Changes are written back when a viewer closes it. If the player tries to join while a view is
 * open, the view is closed and saved first so they load the edited data.
 *
 * Inventory layout (5 rows): rows 1-4 = slots 0-35 (row 1 is the hotbar),
 * row 5 = head, chest, legs, feet, off-hand, then locked filler.
 */
public final class OfflineInventoryManager implements Listener {

    private static final int INVENTORY_SIZE = 45;
    private static final int EQUIPMENT_START = PlayerDataFile.MAIN_SIZE; // 36
    private static final int FILLER_START = EQUIPMENT_START + PlayerDataFile.EQUIPMENT_KEYS.length; // 41

    private record Key(UUID id, Kind kind) {
    }

    private final class Session implements InventoryHolder {
        final Key key;
        final Path path;
        final Inventory inventory;

        Session(Key key, Path path, String name) {
            this.key = key;
            this.path = path;
            Component title = Component.text(name + "의 " + key.kind().label + " (오프라인)");
            this.inventory = key.kind() == Kind.INVENTORY
                    ? Bukkit.createInventory(this, INVENTORY_SIZE, title)
                    : Bukkit.createInventory(this, PlayerDataFile.ENDER_SIZE, title);
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final Plugin plugin;
    private final Map<Key, Session> sessions = new ConcurrentHashMap<>();

    public OfflineInventoryManager(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Opens the view, or tells the viewer why it can't. */
    public void open(Player viewer, OfflinePlayer target, Kind kind) {
        Key key = new Key(target.getUniqueId(), kind);
        Session session = sessions.get(key);
        if (session == null) {
            Path path = PlayerDataFile.locate(target.getUniqueId());
            if (path == null) {
                viewer.sendMessage("저장된 플레이어 데이터가 없습니다: " + target.getName());
                return;
            }
            try {
                PlayerDataFile file = PlayerDataFile.read(path);
                if (!file.isCurrentVersion()) {
                    viewer.sendMessage("이전 버전에서 저장된 데이터라 열 수 없습니다. 플레이어가 한 번 접속한 뒤 다시 시도하세요.");
                    return;
                }
                session = new Session(key, path, target.getName());
                fill(session, file);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed to read player data " + path, e);
                viewer.sendMessage("플레이어 데이터를 읽지 못했습니다. 콘솔을 확인하세요.");
                return;
            }
            sessions.put(key, session);
        }
        viewer.openInventory(session.inventory);
    }

    private static void fill(Session session, PlayerDataFile file) throws IOException {
        Inventory inv = session.inventory;
        if (session.key.kind() == Kind.ENDER_CHEST) {
            inv.setContents(file.enderChest());
            return;
        }
        ItemStack[] main = file.mainInventory();
        for (int i = 0; i < main.length; i++) {
            inv.setItem(i, main[i]);
        }
        ItemStack[] equipment = file.equipment();
        for (int i = 0; i < equipment.length; i++) {
            inv.setItem(EQUIPMENT_START + i, equipment[i]);
        }
        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        filler.editMeta(meta -> meta.displayName(
                Component.text("← 머리 · 가슴 · 다리 · 발 · 왼손", NamedTextColor.GRAY)));
        for (int i = FILLER_START; i < INVENTORY_SIZE; i++) {
            inv.setItem(i, filler);
        }
    }

    private void save(Session session) {
        try {
            PlayerDataFile file = PlayerDataFile.read(session.path);
            if (!file.isCurrentVersion()) {
                plugin.getLogger().warning("Skipped saving " + session.path + ": data version changed.");
                return;
            }
            Inventory inv = session.inventory;
            if (session.key.kind() == Kind.ENDER_CHEST) {
                file.setEnderChest(inv.getContents());
            } else {
                ItemStack[] main = new ItemStack[PlayerDataFile.MAIN_SIZE];
                for (int i = 0; i < main.length; i++) {
                    main[i] = inv.getItem(i);
                }
                ItemStack[] equipment = new ItemStack[PlayerDataFile.EQUIPMENT_KEYS.length];
                for (int i = 0; i < equipment.length; i++) {
                    equipment[i] = inv.getItem(EQUIPMENT_START + i);
                }
                file.setMainInventory(main);
                file.setEquipment(equipment);
            }
            file.save();
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save player data " + session.path, e);
            for (HumanEntity viewer : session.inventory.getViewers()) {
                viewer.sendMessage(Component.text("오프라인 데이터 저장에 실패했습니다. 콘솔을 확인하세요.", NamedTextColor.RED));
            }
        }
    }

    /** Closes every view of the player's data (saving it) and forgets the sessions. */
    private void closeSessions(UUID id) {
        for (Kind kind : Kind.values()) {
            Session session = sessions.remove(new Key(id, kind));
            if (session != null) {
                for (HumanEntity viewer : new ArrayList<>(session.inventory.getViewers())) {
                    viewer.closeInventory();
                    viewer.sendMessage(Component.text("대상 플레이어가 접속해서 오프라인 창을 닫았습니다.", NamedTextColor.YELLOW));
                }
                save(session);
            }
        }
    }

    public void closeAll() {
        for (Key key : List.copyOf(sessions.keySet())) {
            closeSessions(key.id());
        }
    }

    // ---- events ----------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Session session
                && session.key.kind() == Kind.INVENTORY
                && event.getRawSlot() >= FILLER_START && event.getRawSlot() < INVENTORY_SIZE) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Session session
                && session.key.kind() == Kind.INVENTORY
                && event.getRawSlots().stream().anyMatch(s -> s >= FILLER_START && s < INVENTORY_SIZE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Session session)) {
            return;
        }
        if (sessions.get(session.key) != session) {
            return; // already closed and saved by closeSessions
        }
        save(session);
        // Drop the session once nobody is looking at it any more.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (session.inventory.getViewers().isEmpty()) {
                sessions.remove(session.key, session);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        UUID id = event.getUniqueId();
        if (sessions.keySet().stream().noneMatch(key -> key.id().equals(id))) {
            return;
        }
        try {
            // Save on the main thread before the server loads this player's data.
            Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                closeSessions(id);
                return null;
            }).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save offline view before login of " + id, e);
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("서버가 데이터를 저장하는 중입니다. 잠시 후 다시 접속해 주세요."));
        }
    }
}
