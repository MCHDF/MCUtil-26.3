package moe.mchdf.util.custom;

import io.papermc.paper.event.entity.EntityCompostItemEvent;
import moe.mchdf.util.shop.ShopManager;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Crafter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.BrewingStandFuelEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * Keeps custom items (anything with the {@code mcutil:custom_item} tag, bound or not) out of vanilla uses of the
 * item they look like: crafting, anvil, grindstone, enchanting, brewing, smelting, smithing, stonecutter, loom,
 * cartography, beacon payment, composter, villager trades, dispensers, hoppers, and being placed as a block.
 * This plugin's own shop window is not a villager trade and is let through.
 *
 * The one upgrade allowed is netherite for the miner's hammer and the lumber axe. Vanilla has no smithing recipe
 * for an iron tool (the table won't even take it), so the plugin does it by hand: with a netherite upgrade
 * template and a netherite ingot in the table, clicking the middle slot with the tool on the cursor upgrades it.
 */
public final class ItemGuardListener implements Listener {

    /** Windows a custom item can't be put into. The player's own 2×2 grid is covered by the craft result check. */
    private static final Set<InventoryType> WORKSTATIONS = EnumSet.of(InventoryType.WORKBENCH, InventoryType.CRAFTER,
            InventoryType.ANVIL, InventoryType.GRINDSTONE, InventoryType.ENCHANTING, InventoryType.BREWING,
            InventoryType.FURNACE, InventoryType.BLAST_FURNACE, InventoryType.SMOKER, InventoryType.SMITHING,
            InventoryType.STONECUTTER, InventoryType.LOOM, InventoryType.CARTOGRAPHY, InventoryType.BEACON,
            InventoryType.MERCHANT, InventoryType.DISPENSER, InventoryType.DROPPER);
    /** Blocks that take the held item on a right-click, where anyone could take it back out. */
    private static final Set<Material> ITEM_TAKING_BLOCKS = EnumSet.of(Material.COMPOSTER, Material.CHISELED_BOOKSHELF,
            Material.DECORATED_POT);
    private static final int SMITHING_TEMPLATE_SLOT = 0;
    private static final int SMITHING_BASE_SLOT = 1;
    private static final int SMITHING_MINERAL_SLOT = 2;
    private static final Sound SMITH_SOUND = Sound.sound(Key.key("block.smithing_table.use"), Sound.Source.BLOCK, 1f, 1f);

    private final Plugin plugin;
    private final @Nullable ShopManager shops;

    public ItemGuardListener(Plugin plugin, @Nullable ShopManager shops) {
        this.plugin = plugin;
        this.shops = shops;
    }

    private static boolean custom(@Nullable ItemStack item) {
        return CustomItem.of(item) != null;
    }

    // ---- windows ---------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (!guarded(top.getType(), player)) {
            return;
        }
        boolean inTop = event.getClickedInventory() == top;
        if (top.getType() == InventoryType.SMITHING && inTop && event.getSlot() == SMITHING_BASE_SLOT
                && Durability.isTool(event.getCursor())) {
            event.setCancelled(true);
            upgrade(player, top, event);
            return;
        }
        boolean entering;
        if (inTop) {
            ItemStack swapped = event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0
                    ? player.getInventory().getItem(event.getHotbarButton())
                    : event.getClick() == ClickType.SWAP_OFFHAND ? player.getInventory().getItemInOffHand() : null;
            entering = custom(event.getCursor()) || custom(swapped);
        } else {
            entering = event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY && custom(event.getCurrentItem());
        }
        if (entering) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("가챠 전용 아이템은 여기에 쓸 수 없어요.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !custom(event.getOldCursor())) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (!guarded(top.getType(), player)) {
            return;
        }
        for (int raw : event.getRawSlots()) {
            if (raw < top.getSize()) {
                event.setCancelled(true);
                return;
            }
        }
    }

    private boolean guarded(InventoryType type, Player player) {
        if (!WORKSTATIONS.contains(type)) {
            return false;
        }
        // The plugin's shop is a merchant window too; bound seals and shards are paid there.
        return type != InventoryType.MERCHANT || shops == null || !shops.isOpen(player);
    }

    /** The netherite upgrade of the hammer and the axe: uses up one template and one ingot from the table. */
    private void upgrade(Player player, Inventory table, InventoryClickEvent event) {
        ItemStack tool = event.getCursor();
        Material upgraded = switch (tool.getType()) {
            case IRON_PICKAXE, DIAMOND_PICKAXE -> Material.NETHERITE_PICKAXE;
            case IRON_AXE, DIAMOND_AXE -> Material.NETHERITE_AXE;
            default -> null;
        };
        if (upgraded == null) {
            player.sendActionBar(Component.text("이미 네더라이트 등급이에요.", NamedTextColor.YELLOW));
            return;
        }
        ItemStack template = table.getItem(SMITHING_TEMPLATE_SLOT);
        ItemStack mineral = table.getItem(SMITHING_MINERAL_SLOT);
        if (template == null || template.getType() != Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE
                || mineral == null || mineral.getType() != Material.NETHERITE_INGOT || custom(template) || custom(mineral)) {
            player.sendMessage(Component.text("네더라이트 강화 대장장이 형판과 네더라이트 주괴를 먼저 양쪽 칸에 넣은 뒤, "
                    + "가운데 칸을 도구로 클릭하세요.", NamedTextColor.YELLOW));
            return;
        }
        template.subtract();
        mineral.subtract();
        table.setItem(SMITHING_TEMPLATE_SLOT, template.isEmpty() ? null : template);
        table.setItem(SMITHING_MINERAL_SLOT, mineral.isEmpty() ? null : mineral);
        // Same item, new material: the tag, owner, durability, name and lore all stay.
        ItemStack result = tool.withType(upgraded);
        CustomItem.refreshLore(result);
        event.getView().setCursor(result);
        player.playSound(SMITH_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("네더라이트 등급으로 강화했어요.", NamedTextColor.GREEN));
        plugin.getLogger().info(player.getName() + " upgraded a " + CustomItem.of(result) + " to netherite");
    }

    // ---- results (in case an item is in the window anyway) ---------------------------

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (custom(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafterCraft(CrafterCraftEvent event) {
        if (event.getBlock().getState(false) instanceof Crafter crafter) {
            for (ItemStack item : crafter.getInventory().getContents()) {
                if (custom(item)) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (custom(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (custom(event.getInventory().getFirstItem()) || custom(event.getInventory().getSecondItem())) {
            event.setResult(null);
        }
    }

    @EventHandler
    public void onPrepareGrindstone(PrepareGrindstoneEvent event) {
        if (custom(event.getInventory().getUpperItem()) || custom(event.getInventory().getLowerItem())) {
            event.setResult(null);
        }
    }

    @EventHandler
    public void onPrepareEnchant(PrepareItemEnchantEvent event) {
        if (custom(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEnchant(EnchantItemEvent event) {
        if (custom(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        for (ItemStack item : event.getContents().getContents()) {
            if (custom(item)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrewFuel(BrewingStandFuelEvent event) {
        if (custom(event.getFuel())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(FurnaceBurnEvent event) {
        if (custom(event.getFuel())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSmelt(FurnaceSmeltEvent event) {
        if (custom(event.getSource())) {
            event.setCancelled(true);
        }
    }

    // ---- blocks and machines ---------------------------------------------------------

    /** Hoppers and hopper minecarts neither pick a custom item up nor move it between containers. */
    @EventHandler(ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (custom(event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (custom(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (custom(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCompost(EntityCompostItemEvent event) {
        if (custom(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /** The composter, bookshelf, pot and shelves would swallow the held item on a right-click. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || !custom(event.getItem())) {
            return;
        }
        Material type = block.getType();
        if (ITEM_TAKING_BLOCKS.contains(type) || type.name().endsWith("_SHELF")) {
            event.setCancelled(true);
        }
    }

    /** An anvil, glow berries, an end crystal... a custom item is never placed as what it looks like. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onPlace(BlockPlaceEvent event) {
        if (custom(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onEntityPlace(EntityPlaceEvent event) {
        Player player = event.getPlayer();
        if (player != null && custom(player.getInventory().getItem(event.getHand()))) {
            event.setCancelled(true);
        }
    }
}
