package moe.mchdf.util.command;

import moe.mchdf.util.dungeon.Dungeons;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * /claim (/수령함): the items that didn't fit in the player's inventory when they were given (gacha prizes,
 * dungeon rewards, bound items sent back to their owner). Clicking an entry moves it to the inventory;
 * nothing can be put in.
 */
public final class ClaimCommand implements TabExecutor, Listener {

    private static final int PAGE_SIZE = 45;
    private static final int PREVIOUS_SLOT = 45;
    private static final int INFO_SLOT = 49;
    private static final int NEXT_SLOT = 53;

    private final Plugin plugin;
    private final PlayerStore store;

    public ClaimCommand(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    private static final class ClaimMenu implements InventoryHolder {
        private Inventory inventory;
        private int page;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        if (Dungeons.inDungeon(player)) {
            player.sendMessage(Component.text("던전 안에서는 수령함을 열 수 없어요.", NamedTextColor.RED));
            return true;
        }
        if (store.claims(player.getUniqueId()).isEmpty()) {
            player.sendMessage(Component.text("수령함이 비어 있어요.", NamedTextColor.GRAY));
            return true;
        }
        ClaimMenu menu = new ClaimMenu();
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("수령함"));
        draw(player, menu);
        player.openInventory(menu.inventory);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }

    private void draw(Player player, ClaimMenu menu) {
        List<ItemStack> claims = store.claims(player.getUniqueId());
        int pages = Math.max(1, (claims.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        Inventory inventory = menu.inventory;
        inventory.clear();
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = menu.page * PAGE_SIZE + i;
            if (index < claims.size()) {
                inventory.setItem(i, claims.get(index));
            }
        }
        for (int slot = PAGE_SIZE; slot < 54; slot++) {
            inventory.setItem(slot, button(Material.GRAY_STAINED_GLASS_PANE, " "));
        }
        if (menu.page > 0) {
            inventory.setItem(PREVIOUS_SLOT, button(Material.ARROW, "이전 쪽"));
        }
        if (menu.page < pages - 1) {
            inventory.setItem(NEXT_SLOT, button(Material.ARROW, "다음 쪽"));
        }
        inventory.setItem(INFO_SLOT, button(Material.CHEST, "수령함 · " + claims.size() + "개 · " + (menu.page + 1) + "/" + pages
                + "쪽 · 아이템을 클릭하면 받아요"));
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof ClaimMenu menu)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        int raw = event.getRawSlot();
        if (raw == PREVIOUS_SLOT || raw == NEXT_SLOT) {
            menu.page += raw == NEXT_SLOT ? 1 : -1;
            draw(player, menu);
            return;
        }
        if (raw < 0 || raw >= PAGE_SIZE) {
            return;
        }
        // Take it from the stored list, not from the window: the list is the truth.
        List<ItemStack> claims = store.claims(player.getUniqueId());
        int index = menu.page * PAGE_SIZE + raw;
        ItemStack shown = menu.inventory.getItem(raw);
        if (index >= claims.size() || shown == null || !shown.equals(claims.get(index))) {
            draw(player, menu);
            return;
        }
        ItemStack item = claims.get(index);
        Map<Integer, ItemStack> rest = player.getInventory().addItem(item.clone());
        if (rest.isEmpty()) {
            claims.remove(index);
        } else {
            ItemStack left = rest.values().iterator().next();
            if (left.getAmount() == item.getAmount()) {
                player.sendActionBar(Component.text("인벤토리에 빈 자리가 없어요.", NamedTextColor.RED));
                return;
            }
            claims.set(index, left);
        }
        store.setClaims(player.getUniqueId(), claims);
        if (claims.isEmpty()) {
            player.closeInventory();
            player.sendMessage(Component.text("수령함을 모두 비웠어요.", NamedTextColor.GREEN));
        } else {
            draw(player, menu);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof ClaimMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            int waiting = store.claims(player.getUniqueId()).size();
            if (waiting > 0) {
                player.sendMessage(Component.text("수령함에 받지 않은 아이템이 " + waiting + "개 있어요. ", NamedTextColor.YELLOW)
                        .append(Component.text("[/수령함]", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/claim"))));
            }
        }, 60L);
    }

    private static ItemStack button(Material material, String name) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> meta.displayName(Component.text(name, NamedTextColor.YELLOW)
                .decoration(TextDecoration.ITALIC, false)));
        return item;
    }
}
