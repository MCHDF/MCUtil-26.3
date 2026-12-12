package moe.mchdf.util.gacha;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.Vault;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.VaultDisplayItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Runs the vault gacha on vanilla vault blocks an admin has registered.
 *
 * A registered vault accepts only its pool's key. Right-clicking it with the key takes one key and pops one
 * prize drawn here out of the top of the vault, with the vault's sounds; the vault can be used again at once,
 * as many times as the player has keys.
 *
 * Draw order (as in the Notion table): count the pull; on the pity pull the prize is legendary, otherwise it is
 * drawn from the whole table by weight (mythic included); a legendary prize resets the count.
 * Counts are kept on each player, per pool, so they survive restarts.
 */
public final class GachaManager implements Listener {

    public static final String ADMIN_PERMISSION = "mcutil.gacha.admin";

    private static final NamespacedKey VAULT_TAG = new NamespacedKey("mcutil", "gacha_vault");
    private static final NamespacedKey FIREWORK_TAG = new NamespacedKey("mcutil", "gacha_firework");
    private static final Sound ANNOUNCE_SOUND = Sound.sound(Key.key("ui.toast.challenge_complete"), Sound.Source.MASTER, 0.7f, 1f);
    private static final Sound INSERT_SOUND = Sound.sound(Key.key("block.vault.insert_item"), Sound.Source.BLOCK, 1f, 1f);
    private static final Sound EJECT_SOUND = Sound.sound(Key.key("block.vault.eject_item"), Sound.Source.BLOCK, 1f, 1f);

    private final Plugin plugin;

    public GachaManager(Plugin plugin) {
        this.plugin = plugin;
        // Load the pools now, so a table whose weights don't add up fails at startup, not on someone's pull.
        GachaPool.values();
    }

    // ---- vault registration ----------------------------------------------------------

    /** Makes {@code block} (a vault) a gacha vault of {@code pool}. */
    public void register(Block block, GachaPool pool) {
        org.bukkit.block.data.type.Vault data = (org.bukkit.block.data.type.Vault) block.getBlockData();
        data.setOminous(pool.ominous);
        block.setBlockData(data);
        Vault vault = (Vault) block.getState();
        vault.setKeyItem(pool.key(1));
        vault.getPersistentDataContainer().set(VAULT_TAG, PersistentDataType.STRING, pool.id);
        List.copyOf(vault.getRewardedPlayers()).forEach(vault::removeRewardedPlayer);
        vault.update();
    }

    /** Turns a gacha vault back into a plain vault that takes ordinary trial keys. */
    public void unregister(Block block) {
        Vault vault = (Vault) block.getState();
        vault.getPersistentDataContainer().remove(VAULT_TAG);
        vault.setKeyItem(new ItemStack(vault.getBlockData() instanceof org.bukkit.block.data.type.Vault v && v.isOminous()
                ? Material.OMINOUS_TRIAL_KEY : Material.TRIAL_KEY));
        vault.update();
    }

    /** The pool of a registered gacha vault, or null for any other block. */
    public @Nullable GachaPool poolOf(@Nullable Block block) {
        if (block == null || block.getType() != Material.VAULT || !(block.getState(false) instanceof Vault vault)) {
            return null;
        }
        return GachaPool.byId(vault.getPersistentDataContainer().get(VAULT_TAG, PersistentDataType.STRING));
    }

    // ---- pity counts -----------------------------------------------------------------

    /** Pulls since the player's last legendary from this pool. */
    public int pityCount(Player player, GachaPool pool) {
        return player.getPersistentDataContainer().getOrDefault(pool.pityKey, PersistentDataType.INTEGER, 0);
    }

    /** One pull: updates the player's count and returns the prize. */
    Prize pull(Player player, GachaPool pool) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        int count = pityCount(player, pool) + 1;
        Prize prize = count >= pool.pity ? pool.drawLegendary() : pool.draw();
        data.set(pool.pityKey, PersistentDataType.INTEGER, prize.tier() == Tier.LEGENDARY ? 0 : count);
        return prize;
    }

    // ---- events ----------------------------------------------------------------------

    /**
     * A right-click on a gacha vault is handled here instead of by the vault itself: the key is taken and the
     * prize pops out at once. The vanilla vault would unlock, eject, then go idle for that player until its next
     * state check, so it couldn't be used again right away.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        GachaPool pool = poolOf(block);
        if (pool == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!pool.key(1).isSimilar(hand)) {
            player.sendActionBar(Component.text(pool.label + " 금고는 " + pool.keyName + "로 열 수 있습니다. 확률표: /gacha info "
                    + pool.word, NamedTextColor.YELLOW));
            return;
        }
        if (player.getGameMode() != GameMode.CREATIVE) {
            hand.subtract();
            player.getInventory().setItemInMainHand(hand.isEmpty() ? null : hand);
        }
        open(player, block, pool);
    }

    private void open(Player player, Block block, GachaPool pool) {
        Prize prize = pull(player, pool);
        ItemStack item = prize.create();
        Location top = block.getLocation().add(0.5, 1.05, 0.5);
        block.getWorld().dropItem(top, item, drop -> {
            drop.setVelocity(new Vector(0, 0.25, 0));
            // Only the player who opened the vault can pick the prize up.
            drop.setOwner(player.getUniqueId());
            drop.setPickupDelay(10);
        });
        block.getWorld().playSound(INSERT_SOUND, top.getX(), top.getY(), top.getZ());
        block.getWorld().playSound(EJECT_SOUND, top.getX(), top.getY(), top.getZ());
        block.getWorld().spawnParticle(Particle.SMALL_FLAME, top, 12, 0.25, 0.1, 0.25, 0.02);
        tell(player, pool, prize, item);
        if (prize.tier().announced()) {
            announce(player, pool, prize, item);
            launchFirework(block, prize.tier());
        }
    }

    /** The vault shows a random prize of its own pool instead of trial chamber loot. */
    @EventHandler(ignoreCancelled = true)
    public void onDisplayItem(VaultDisplayItemEvent event) {
        GachaPool pool = poolOf(event.getBlock());
        if (pool != null) {
            List<Prize> prizes = pool.prizes;
            event.setDisplayItem(prizes.get(ThreadLocalRandom.current().nextInt(prizes.size())).create());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (poolOf(event.getBlock()) != null && !event.getPlayer().hasPermission(ADMIN_PERMISSION)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework firework
                && firework.getPersistentDataContainer().has(FIREWORK_TAG)) {
            event.setCancelled(true);
        }
    }

    // ---- messages and effects --------------------------------------------------------

    private void tell(Player player, GachaPool pool, Prize prize, ItemStack item) {
        int count = pityCount(player, pool);
        player.sendMessage(Component.text("[가챠] ", NamedTextColor.GOLD)
                .append(tierTag(prize.tier()))
                .append(Component.text(" ")
                .append(prizeName(item).hoverEvent(item.asHoverEvent())))
                .append(Component.text("  (전설 확정까지 " + (pool.pity - count) + "회)", NamedTextColor.GRAY)));
    }

    private void announce(Player player, GachaPool pool, Prize prize, ItemStack item) {
        Bukkit.broadcast(Component.text("[가챠] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(player.getName() + " 님이 " + pool.label + "에서 ", NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false))
                .append(tierTag(prize.tier()))
                .append(Component.text(" ").decoration(TextDecoration.BOLD, false))
                .append(prizeName(item).decoration(TextDecoration.BOLD, false).hoverEvent(item.asHoverEvent()))
                .append(Component.text("을(를) 뽑았습니다!", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.playSound(ANNOUNCE_SOUND, Sound.Emitter.self());
        }
    }

    private void launchFirework(Block block, Tier tier) {
        Color color = tier == Tier.MYTHIC ? Color.RED : Color.ORANGE;
        Firework firework = block.getWorld().spawn(block.getLocation().add(0.5, 1.2, 0.5), Firework.class, fw -> {
            fw.getPersistentDataContainer().set(FIREWORK_TAG, PersistentDataType.BOOLEAN, true);
            FireworkMeta meta = fw.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(tier == Tier.MYTHIC ? FireworkEffect.Type.STAR : FireworkEffect.Type.BALL_LARGE)
                    .withColor(color, Color.YELLOW)
                    .withFade(Color.WHITE)
                    .flicker(true)
                    .trail(true)
                    .build());
            meta.setPower(1);
            fw.setFireworkMeta(meta);
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (firework.isValid()) {
                firework.detonate();
            }
        }, 20L);
    }

    static Component tierTag(Tier tier) {
        return Component.text("[" + tier.label + "]", tier.color, TextDecoration.BOLD);
    }

    /** The item's name as the player's client shows it, with the enchantment of a book and the amount. */
    public static Component prizeName(ItemStack item) {
        Component name = item.effectiveName();
        if (item.getItemMeta() instanceof EnchantmentStorageMeta book && book.hasStoredEnchants()) {
            for (var entry : book.getStoredEnchants().entrySet()) {
                name = name.append(Component.text(" (")).append(entry.getKey().displayName(entry.getValue()))
                        .append(Component.text(")"));
            }
        }
        if (item.getAmount() > 1) {
            name = name.append(Component.text(" ×" + item.getAmount()));
        }
        return name.colorIfAbsent(NamedTextColor.WHITE);
    }
}
