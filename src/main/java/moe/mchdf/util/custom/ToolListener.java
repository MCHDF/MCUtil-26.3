package moe.mchdf.util.custom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The miner's hammer (3×3), the lumber axe (whole trees) and the harvest sickle (3×3 of ripe crops).
 *
 * The hammer and the axe are recognised by their tag, so they keep working after the netherite upgrade. They
 * are unbreakable to vanilla and count their own durability ({@link Durability}): one point per mining action,
 * however many blocks it takes. At 0 the tool is broken and works as a plain pickaxe or axe.
 */
public final class ToolListener implements Listener {

    private static final int LUMBER_MAX = 64;
    private static final Sound BREAK_SOUND = Sound.sound(Key.key("entity.item.break"), Sound.Source.PLAYER, 0.8f, 0.9f);
    private static final Sound HARVEST_SOUND = Sound.sound(Key.key("block.crop.break"), Sound.Source.PLAYER, 1f, 1f);

    private final Plugin plugin;
    /** Players whose hammer or axe is breaking the extra blocks, so those breaks don't spread or cost again. */
    private final Set<UUID> chainBreaking = new HashSet<>();
    /** The tick of a player's last sickle swing, so one click that fires for a block and a break counts once. */
    private final Map<UUID, Integer> lastHarvest = new HashMap<>();

    public ToolListener(Plugin plugin) {
        this.plugin = plugin;
    }

    // ---- hammer and axe ---------------------------------------------------------------

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        CustomItem custom = CustomItem.of(tool);
        if (custom == CustomItem.HARVEST_SICKLE) {
            sickleBreak(event, player, tool);
            return;
        }
        if ((custom != CustomItem.MINER_HAMMER && custom != CustomItem.LUMBER_AXE)
                || chainBreaking.contains(player.getUniqueId()) || Bound.isOthers(tool, player)
                || Durability.isBroken(tool)) {
            return;
        }
        Block block = event.getBlock();
        // Blocks that break at a touch (grass, torches) are not mining.
        if (block.getType().getHardness() <= 0) {
            return;
        }
        List<Block> extra = List.of();
        if (!player.isSneaking()) {
            if (custom == CustomItem.MINER_HAMMER) {
                extra = hammerArea(player, block, tool);
            } else if (Tag.LOGS.isTagged(block.getType())) {
                extra = naturalTree(block);
            }
        }
        wear(player, tool);
        if (!extra.isEmpty()) {
            List<Block> rest = extra;
            // Break the rest after this event finishes, so the first block goes first.
            Bukkit.getScheduler().runTask(plugin, () -> breakAll(player, custom, rest));
        }
    }

    /** One point off the tool in the player's main hand, shown in the action bar. */
    private void wear(Player player, ItemStack tool) {
        Durability.set(tool, Durability.get(tool) - 1);
        player.getInventory().setItemInMainHand(tool);
        boolean broken = Durability.isBroken(tool);
        player.sendActionBar(Component.text(Durability.describe(tool), broken ? NamedTextColor.RED : NamedTextColor.GRAY));
        if (broken) {
            player.playSound(BREAK_SOUND, Sound.Emitter.self());
            player.sendMessage(Component.text(CustomItem.of(tool).label + "이(가) 고장 났어요. 수리 키트나 장인의 은총으로 고칠 때까지 "
                    + "일반 도구처럼 1칸만 캐요.", NamedTextColor.RED));
        }
    }

    /**
     * Breaks the blocks as the player would (each fires its own break event, so a block someone protects is
     * simply skipped), for as long as the player still holds the tool.
     */
    private void breakAll(Player player, CustomItem tool, List<Block> blocks) {
        chainBreaking.add(player.getUniqueId());
        try {
            for (Block block : blocks) {
                if (!player.isOnline() || !tool.is(player.getInventory().getItemInMainHand())) {
                    return;
                }
                if (!block.isEmpty()) {
                    player.breakBlock(block);
                }
            }
        } finally {
            chainBreaking.remove(player.getUniqueId());
        }
    }

    /** The other 8 blocks of the 3×3 square facing the player that the hammer can mine. */
    private static List<Block> hammerArea(Player player, Block center, ItemStack tool) {
        BlockFace face = player.getTargetBlockFace(6);
        if (face == null) {
            face = BlockFace.UP;
        }
        List<Block> blocks = new ArrayList<>();
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) {
                    continue;
                }
                Block block = switch (face) {
                    case UP, DOWN -> center.getRelative(a, 0, b);
                    case NORTH, SOUTH -> center.getRelative(a, b, 0);
                    default -> center.getRelative(0, a, b);
                };
                // Only what the pickaxe mines properly; never unbreakable blocks or containers.
                if (!block.isEmpty() && block.getType().getHardness() >= 0 && block.isPreferredTool(tool)
                        && !(block.getState(false) instanceof Container)) {
                    blocks.add(block);
                }
            }
        }
        return blocks;
    }

    /**
     * The logs of the same kind connected to {@code start} (diagonals too), nearest first, up to 63 besides it;
     * empty unless the cluster touches naturally grown leaves, so a house built of logs is never felled.
     */
    private static List<Block> naturalTree(Block start) {
        Material type = start.getType();
        List<Block> found = new ArrayList<>();
        Set<Block> seen = new HashSet<>(List.of(start));
        ArrayDeque<Block> queue = new ArrayDeque<>(List.of(start));
        boolean natural = false;
        while (!queue.isEmpty()) {
            Block block = queue.poll();
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        Block next = block.getRelative(x, y, z);
                        if (next.getType() == type) {
                            if (found.size() < LUMBER_MAX - 1 && seen.add(next)) {
                                found.add(next);
                                queue.add(next);
                            }
                        } else if (!natural && next.getBlockData() instanceof Leaves leaves && !leaves.isPersistent()) {
                            natural = true;
                        }
                    }
                }
            }
        }
        return natural ? found : List.of();
    }

    // ---- harvest sickle ---------------------------------------------------------------

    /** Right-click: harvest. Always cancelled, so the hoe never tills soil or strips anything. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() == null
                || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        Player player = event.getPlayer();
        EquipmentSlot hand = event.getHand();
        ItemStack item = player.getInventory().getItem(hand);
        if (!CustomItem.HARVEST_SICKLE.is(item)) {
            return;
        }
        event.setUseItemInHand(Event.Result.DENY);
        Block block = event.getClickedBlock();
        if (block != null && isCrop(block)) {
            event.setCancelled(true);
            harvest(player, block, item);
        }
    }

    /** Breaking a crop with the sickle harvests instead; an unripe crop is left standing. */
    private void sickleBreak(BlockBreakEvent event, Player player, ItemStack sickle) {
        if (!isCrop(event.getBlock())) {
            return;
        }
        event.setCancelled(true);
        if (!Bound.isOthers(sickle, player)) {
            harvest(player, event.getBlock(), sickle);
        }
    }

    private void harvest(Player player, Block center, ItemStack sickle) {
        int now = Bukkit.getCurrentTick();
        Integer last = lastHarvest.put(player.getUniqueId(), now);
        if (last != null && now - last < 4) {
            return;
        }
        int harvested = 0;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                Block block = center.getRelative(x, 0, z);
                if (!isCrop(block) || !(block.getBlockData() instanceof Ageable crop)
                        || crop.getAge() < crop.getMaximumAge()) {
                    continue;
                }
                Collection<ItemStack> drops = block.getDrops(sickle, player);
                Material seed = block.getBlockData().getPlacementMaterial();
                boolean replanted = false;
                for (ItemStack drop : drops) {
                    // One seed goes back into the ground.
                    if (!replanted && drop.getType() == seed) {
                        drop.subtract();
                        replanted = true;
                    }
                    if (!drop.isEmpty()) {
                        block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.3, 0.5), drop);
                    }
                }
                crop.setAge(0);
                block.setBlockData(crop);
                harvested++;
            }
        }
        if (harvested > 0) {
            player.playSound(HARVEST_SOUND, Sound.Emitter.self());
            player.swingMainHand();
        } else {
            player.sendActionBar(Component.text("다 자란 작물이 없어요.", NamedTextColor.YELLOW));
        }
    }

    /** Field crops and nether wart: planted blocks that ripen by age. */
    private static boolean isCrop(Block block) {
        Material type = block.getType();
        return (Tag.CROPS.isTagged(type) || type == Material.NETHER_WART) && block.getBlockData() instanceof Ageable;
    }
}
