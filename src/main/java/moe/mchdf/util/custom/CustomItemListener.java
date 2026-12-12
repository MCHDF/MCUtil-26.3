package moe.mchdf.util.custom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What the {@link CustomItem}s do, and the rules that keep them from being crafted, enchanted or copied. */
public final class CustomItemListener implements Listener {

    private static final NamespacedKey MAGNET_ON = new NamespacedKey("mcutil", "magnet_on");
    private static final NamespacedKey STORED_XP = new NamespacedKey("mcutil", "stored_xp");

    private static final double MAGNET_RADIUS = 6;
    /** Ticks before an item someone dropped can be pulled, as the notes on the gacha table say. */
    private static final int MAGNET_THROWN_DELAY = 40;
    private static final int RECALL_TICKS = 100;
    private static final int LUMBER_MAX = 64;
    private static final int JAR_CAPACITY = pointsForLevel(30);

    private static final Sound REPAIR_SOUND = Sound.sound(Key.key("block.anvil.use"), Sound.Source.PLAYER, 0.6f, 1.4f);
    private static final Sound TOGGLE_SOUND = Sound.sound(Key.key("block.note_block.chime"), Sound.Source.PLAYER, 1f, 1.5f);
    private static final Sound XP_SOUND = Sound.sound(Key.key("entity.experience_orb.pickup"), Sound.Source.PLAYER, 1f, 1f);
    private static final Sound RECALL_SOUND = Sound.sound(Key.key("entity.enderman.teleport"), Sound.Source.PLAYER, 1f, 1f);
    private static final Sound SOUL_SOUND = Sound.sound(Key.key("item.totem.use"), Sound.Source.PLAYER, 0.5f, 1.4f);

    private record Recall(BukkitTask task, Location start) {
    }

    private final Plugin plugin;
    private final Map<UUID, Recall> recalls = new HashMap<>();
    /** Players whose hammer or axe is breaking the extra blocks, so those breaks don't spread again. */
    private final Set<UUID> chainBreaking = new HashSet<>();

    public CustomItemListener(Plugin plugin) {
        this.plugin = plugin;
    }

    // ---- right-click items -----------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        if (hand == null) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(hand);
        CustomItem custom = CustomItem.of(item);
        if (custom == null) {
            return;
        }
        switch (custom) {
            case REPAIR_KIT -> {
                event.setCancelled(true);
                if (hand == EquipmentSlot.OFF_HAND) {
                    repair(player, item);
                } else {
                    player.sendActionBar(Component.text("수리 키트는 왼손에 들고, 고칠 물건을 오른손에 든 채 우클릭하세요.",
                            NamedTextColor.YELLOW));
                }
            }
            case RECALL_SCROLL -> {
                event.setCancelled(true);
                startRecall(player);
            }
            case MAGNET_CHARM -> {
                event.setCancelled(true);
                if (player.isSneaking()) {
                    toggleMagnet(player, item);
                }
            }
            case EXPERIENCE_JAR -> {
                // Cancelled always, or the bottle would be thrown like a bottle o' enchanting.
                event.setCancelled(true);
                if (player.isSneaking()) {
                    releaseExperience(player, item);
                } else {
                    storeExperience(player, item);
                }
            }
            default -> {
            }
        }
        // Write the (possibly changed or used-up) item back explicitly rather than rely on it being a live view.
        player.getInventory().setItem(hand, item);
    }

    private void repair(Player player, ItemStack kit) {
        ItemStack target = player.getInventory().getItemInMainHand();
        if (target.isEmpty() || !(target.getItemMeta() instanceof Damageable damageable)) {
            player.sendActionBar(Component.text("오른손에 고칠 도구·무기·갑옷을 드세요.", NamedTextColor.RED));
            return;
        }
        int max = damageable.hasMaxDamage() ? damageable.getMaxDamage() : target.getType().getMaxDurability();
        if (max <= 0) {
            player.sendActionBar(Component.text("내구도가 없는 아이템입니다.", NamedTextColor.RED));
            return;
        }
        if (damageable.getDamage() <= 0) {
            player.sendActionBar(Component.text("이미 내구도가 가득 찼습니다.", NamedTextColor.YELLOW));
            return;
        }
        int restored = Math.min(damageable.getDamage(), (int) Math.ceil(max * 0.25));
        target.editMeta(Damageable.class, meta -> meta.setDamage(meta.getDamage() - restored));
        player.getInventory().setItemInMainHand(target);
        kit.subtract();
        player.playSound(REPAIR_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("내구도를 " + restored + " 회복했습니다.", NamedTextColor.GREEN));
    }

    // ---- recall scroll ---------------------------------------------------------------

    private void startRecall(Player player) {
        if (recalls.containsKey(player.getUniqueId())) {
            return;
        }
        Location start = player.getLocation();
        int[] elapsed = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            Location now = player.getLocation();
            if (!player.isOnline() || now.getWorld() != start.getWorld() || now.distanceSquared(start) > 0.04) {
                cancelRecall(player, "움직여서 귀환을 취소했습니다.");
                return;
            }
            elapsed[0]++;
            if (elapsed[0] % 10 == 0) {
                double left = (RECALL_TICKS - elapsed[0]) / 20.0;
                player.sendActionBar(Component.text(String.format("귀환 중... %.1f초", left), NamedTextColor.AQUA));
            }
            player.getWorld().spawnParticle(Particle.PORTAL, now.clone().add(0, 1, 0), 6, 0.4, 0.6, 0.4, 0.2);
            if (elapsed[0] >= RECALL_TICKS) {
                finishRecall(player);
            }
        }, 1L, 1L);
        recalls.put(player.getUniqueId(), new Recall(task, start));
        player.sendActionBar(Component.text("귀환 중... 5.0초 (움직이면 취소)", NamedTextColor.AQUA));
    }

    private void finishRecall(Player player) {
        Recall recall = recalls.remove(player.getUniqueId());
        if (recall != null) {
            recall.task().cancel();
        }
        if (!removeOne(player.getInventory(), CustomItem.RECALL_SCROLL)) {
            player.sendActionBar(Component.text("귀환 두루마리가 없어서 귀환하지 못했습니다.", NamedTextColor.RED));
            return;
        }
        Location target = player.getRespawnLocation();
        boolean bed = target != null;
        if (!bed) {
            target = Bukkit.getWorlds().getFirst().getSpawnLocation();
        }
        player.teleportAsync(target).thenAccept(ok -> {
            if (ok) {
                player.playSound(RECALL_SOUND, Sound.Emitter.self());
            }
        });
        player.sendActionBar(Component.text(bed ? "침대로 돌아왔습니다." : "침대가 없어서 월드 스폰으로 돌아왔습니다.",
                NamedTextColor.GREEN));
    }

    private void cancelRecall(Player player, String reason) {
        Recall recall = recalls.remove(player.getUniqueId());
        if (recall != null) {
            recall.task().cancel();
            player.sendActionBar(Component.text(reason, NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            cancelRecall(player, "피해를 입어서 귀환을 취소했습니다.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Recall recall = recalls.remove(event.getPlayer().getUniqueId());
        if (recall != null) {
            recall.task().cancel();
        }
    }

    /** Stops every recall in progress (plugin shutdown). */
    public void stop() {
        recalls.values().forEach(r -> r.task().cancel());
        recalls.clear();
    }

    // ---- magnet charm ----------------------------------------------------------------

    private void toggleMagnet(Player player, ItemStack item) {
        boolean on = !isMagnetOn(item);
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(MAGNET_ON, PersistentDataType.BOOLEAN, on);
            meta.setEnchantmentGlintOverride(on);
            meta.lore(CustomItem.MAGNET_CHARM.lore(meta, List.of(stateLine(on))));
        });
        player.playSound(TOGGLE_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("자석 부적: " + (on ? "켜짐" : "꺼짐"), on ? NamedTextColor.GREEN : NamedTextColor.GRAY));
    }

    private static Component stateLine(boolean on) {
        return Component.text("상태: " + (on ? "켜짐" : "꺼짐"), on ? NamedTextColor.GREEN : NamedTextColor.RED)
                .decoration(TextDecoration.ITALIC, false);
    }

    /** A fresh charm counts as on, so it works as soon as it is picked up. */
    private static boolean isMagnetOn(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(MAGNET_ON, PersistentDataType.BOOLEAN, true);
    }

    /** Pulls loose items and experience orbs toward every player carrying a switched-on magnet charm. */
    public void tickMagnets() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getGameMode() == GameMode.SPECTATOR || player.isDead() || !hasActiveMagnet(player)) {
                continue;
            }
            Location target = player.getLocation().add(0, 0.6, 0);
            for (Entity entity : player.getNearbyEntities(MAGNET_RADIUS, MAGNET_RADIUS, MAGNET_RADIUS)) {
                if (entity instanceof Item item) {
                    if (!item.canPlayerPickup()
                            || (item.getThrower() != null && item.getTicksLived() < MAGNET_THROWN_DELAY)) {
                        continue;
                    }
                } else if (!(entity instanceof ExperienceOrb)) {
                    continue;
                }
                Vector pull = target.toVector().subtract(entity.getLocation().toVector());
                double distance = pull.length();
                if (distance > MAGNET_RADIUS || distance < 0.8) {
                    continue;
                }
                entity.setVelocity(pull.normalize().multiply(0.45));
            }
        }
    }

    private static boolean hasActiveMagnet(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (CustomItem.MAGNET_CHARM.is(item) && isMagnetOn(item)) {
                return true;
            }
        }
        return false;
    }

    // ---- experience jar --------------------------------------------------------------

    private void storeExperience(Player player, ItemStack jar) {
        int stored = storedExperience(jar);
        int room = JAR_CAPACITY - stored;
        int have = player.calculateTotalExperiencePoints();
        if (room <= 0) {
            player.sendActionBar(Component.text("병이 가득 찼습니다. (30레벨분)", NamedTextColor.YELLOW));
            return;
        }
        if (have <= 0) {
            player.sendActionBar(Component.text("담을 경험치가 없습니다.", NamedTextColor.YELLOW));
            return;
        }
        int moved = Math.min(room, have);
        player.setExperienceLevelAndProgress(have - moved);
        setStoredExperience(jar, stored + moved);
        player.playSound(XP_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("경험치 " + moved + "을(를) 담았습니다. (" + describe(stored + moved) + ")",
                NamedTextColor.GREEN));
    }

    private void releaseExperience(Player player, ItemStack jar) {
        int stored = storedExperience(jar);
        if (stored <= 0) {
            player.sendActionBar(Component.text("병이 비어 있습니다.", NamedTextColor.YELLOW));
            return;
        }
        setStoredExperience(jar, 0);
        // Mending isn't applied, so the whole amount goes to the player's levels.
        player.giveExp(stored, false);
        player.playSound(XP_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("경험치 " + stored + "을(를) 꺼냈습니다.", NamedTextColor.GREEN));
    }

    private static int storedExperience(ItemStack jar) {
        return jar.getItemMeta().getPersistentDataContainer().getOrDefault(STORED_XP, PersistentDataType.INTEGER, 0);
    }

    private static void setStoredExperience(ItemStack jar, int points) {
        jar.editMeta(meta -> {
            meta.getPersistentDataContainer().set(STORED_XP, PersistentDataType.INTEGER, points);
            meta.lore(CustomItem.EXPERIENCE_JAR.lore(meta, List.of(Component.text("담긴 경험치: " + describe(points),
                    NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false))));
        });
    }

    private static String describe(int points) {
        int level = 0;
        while (pointsForLevel(level + 1) <= points) {
            level++;
        }
        return points + " (" + level + "레벨분)";
    }

    /** Experience points needed to go from level 0 to {@code level}. */
    private static int pointsForLevel(int level) {
        if (level <= 16) {
            return level * level + 6 * level;
        }
        if (level <= 31) {
            return (int) (2.5 * level * level - 40.5 * level + 360);
        }
        return (int) (4.5 * level * level - 162.5 * level + 2220);
    }

    // ---- hammer and axe --------------------------------------------------------------

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.isSneaking() || chainBreaking.contains(player.getUniqueId())) {
            return;
        }
        ItemStack tool = player.getInventory().getItemInMainHand();
        CustomItem custom = CustomItem.of(tool);
        List<Block> extra;
        if (custom == CustomItem.MINER_HAMMER) {
            extra = hammerArea(player, event.getBlock(), tool);
        } else if (custom == CustomItem.LUMBER_AXE && Tag.LOGS.isTagged(event.getBlock().getType())) {
            extra = connectedLogs(event.getBlock());
        } else {
            return;
        }
        if (extra.isEmpty()) {
            return;
        }
        // Break the rest after this event finishes, so the first block goes first.
        Bukkit.getScheduler().runTask(plugin, () -> breakAll(player, custom, extra));
    }

    /** Breaks the blocks as the player would (events, drops, one point of wear each) until the tool is gone. */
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
                Material type = block.getType();
                // Only what an iron pickaxe mines properly; never unbreakable blocks or containers.
                if (!block.isEmpty() && type.getHardness() >= 0 && block.isPreferredTool(tool)
                        && !(block.getState(false) instanceof Container)) {
                    blocks.add(block);
                }
            }
        }
        return blocks;
    }

    /** Logs of the same kind touching {@code start} (diagonals too), nearest first, up to 63 besides it. */
    private static List<Block> connectedLogs(Block start) {
        Material type = start.getType();
        List<Block> found = new ArrayList<>();
        Set<Block> seen = new HashSet<>(List.of(start));
        ArrayDeque<Block> queue = new ArrayDeque<>(List.of(start));
        while (!queue.isEmpty() && found.size() < LUMBER_MAX - 1) {
            Block block = queue.poll();
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        Block next = block.getRelative(x, y, z);
                        if (next.getType() == type && seen.add(next)) {
                            found.add(next);
                            queue.add(next);
                            if (found.size() >= LUMBER_MAX - 1) {
                                return found;
                            }
                        }
                    }
                }
            }
        }
        return found;
    }

    // ---- soul charm ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory()) {
            return;
        }
        Player player = event.getEntity();
        if (!removeOne(player.getInventory(), CustomItem.SOUL_CHARM)) {
            return;
        }
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        player.playSound(SOUL_SOUND, Sound.Emitter.self());
        player.sendMessage(Component.text("영혼 보존 부적이 아이템과 경험치를 지켰습니다. (부적 1개 소멸)",
                NamedTextColor.LIGHT_PURPLE));
    }

    // ---- guards ----------------------------------------------------------------------

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (CustomItem.of(item) != null) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (CustomItem.of(item) != null) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onPrepareEnchant(PrepareItemEnchantEvent event) {
        if (isUnenchantable(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEnchant(EnchantItemEvent event) {
        if (isUnenchantable(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /**
     * The hammer and axe take no enchantments on an anvil, and a custom item is never used up to repair or
     * enchant something else. Renaming and repairing with iron ingots still work.
     */
    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        ItemStack first = event.getInventory().getFirstItem();
        ItemStack second = event.getInventory().getSecondItem();
        if (second == null || second.isEmpty()) {
            return;
        }
        CustomItem firstCustom = CustomItem.of(first);
        CustomItem secondCustom = CustomItem.of(second);
        boolean addsEnchantments = second.getType() == Material.ENCHANTED_BOOK || !second.getEnchantments().isEmpty();
        if ((isUnenchantable(first) && addsEnchantments) || (secondCustom != null && secondCustom != firstCustom)) {
            event.setResult(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (CustomItem.of(event.getItem()) != null) {
            event.setCancelled(true);
        }
    }

    private static boolean isUnenchantable(@Nullable ItemStack item) {
        CustomItem custom = CustomItem.of(item);
        return custom == CustomItem.MINER_HAMMER || custom == CustomItem.LUMBER_AXE;
    }

    /** Takes one of {@code type} from the inventory (off-hand included); false if there is none. */
    private static boolean removeOne(PlayerInventory inventory, CustomItem type) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (type.is(item)) {
                item.subtract();
                inventory.setItem(slot, item.isEmpty() ? null : item);
                return true;
            }
        }
        return false;
    }
}
