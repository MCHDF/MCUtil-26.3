package moe.mchdf.util.gacha;

import moe.mchdf.util.Maintenance;
import moe.mchdf.util.custom.Backpacks;
import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.VaultDisplayItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Runs the vault gacha on vanilla vault blocks an admin has registered.
 *
 * A registered vault accepts only its pool's key. Right-clicking it with the key takes one key and pops one
 * prize drawn here out of the top of the vault, with the vault's sounds; the vault can be used again at once,
 * as many times as the player has keys.
 *
 * Draw order: count the pull on two counters; on the mythic pity pull the prize is mythic, on the (legendary)
 * pity pull it is legendary, otherwise the grade is drawn by weight (see {@link GachaPool} for the soft pity)
 * and then a prize within the grade. A legendary resets the legendary count and a mythic the mythic count.
 * Counts are kept on each player, per pool, so they survive restarts. Prizes are bound to the opener.
 */
public final class GachaManager implements Listener {

    public static final String ADMIN_PERMISSION = "mcutil.gacha.admin";

    private static final NamespacedKey VAULT_TAG = new NamespacedKey("mcutil", "gacha_vault");
    private static final NamespacedKey FIREWORK_TAG = new NamespacedKey("mcutil", "gacha_firework");
    private static final Sound INSERT_SOUND = Sound.sound(Key.key("block.vault.insert_item"), Sound.Source.BLOCK, 1f, 1f);
    private static final Sound EJECT_SOUND = Sound.sound(Key.key("block.vault.eject_item"), Sound.Source.BLOCK, 1f, 1f);

    /** Marks the look-alike prize that pops out of the vault. */
    private static final NamespacedKey DISPLAY_TAG = new NamespacedKey("mcutil", "gacha_display");
    private static final long DISPLAY_TICKS = 20L;
    /** At most one pull every 0.5 s per player. */
    private static final int PULL_COOLDOWN_TICKS = 10;
    private static final DateTimeFormatter RECORD_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final Plugin plugin;
    private final PlayerStore store;
    private final GachaAnnouncer announcer;
    private final Map<UUID, Integer> lastPull = new HashMap<>();
    /** Every pull and every event key grant, one line each, kept for good (plugins/util/gacha-pulls.log). */
    private final File pullLog;

    public GachaManager(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
        this.announcer = new GachaAnnouncer(plugin, this);
        this.pullLog = new File(plugin.getDataFolder(), "gacha-pulls.log");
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

    /** Pulls since the player's last mythic from this pool. */
    public int mythicPityCount(Player player, GachaPool pool) {
        return player.getPersistentDataContainer().getOrDefault(pool.mythicPityKey, PersistentDataType.INTEGER, 0);
    }

    /** What one pull did: the prize drawn and what the player actually got for it. */
    record Pull(Prize prize, ItemStack granted, int shards) {
    }

    /**
     * One pull, finished before any effect is shown: counts updated, prize decided, item made. A persistent
     * item the player already holds (by their record in the store, not by their inventory) comes as shards of
     * the same worth instead. The pull is written to the server log, the pull log and the player's own record.
     */
    Pull pull(Player player, GachaPool pool) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        int before = pityCount(player, pool);
        int mythicBefore = mythicPityCount(player, pool);
        Prize prize = pool.roll(before + 1, mythicBefore + 1, ThreadLocalRandom.current());
        int after = prize.tier() == Tier.LEGENDARY ? 0 : before + 1;
        int mythicAfter = prize.tier() == Tier.MYTHIC ? 0 : mythicBefore + 1;
        data.set(pool.pityKey, PersistentDataType.INTEGER, after);
        data.set(pool.mythicPityKey, PersistentDataType.INTEGER, mythicAfter);

        CustomItem item = prize.item();
        ItemStack granted = null;
        if (item == CustomItem.BACKPACK) {
            granted = Backpacks.issue(store, player);
        } else if (!item.persistent || store.owned(player.getUniqueId(), item) < item.keepLimit()) {
            granted = item.createFor(player, prize.amount());
        }
        int shards = 0;
        if (granted == null) {
            shards = item.shards();
            granted = CustomItem.SHARD.createFor(player, shards);
        } else if (item.persistent && item != CustomItem.BACKPACK) {
            store.setOwned(player.getUniqueId(), item, store.owned(player.getUniqueId(), item) + 1);
        }

        String serial = UUID.randomUUID().toString().substring(0, 8);
        String note = mythicBefore + 1 >= pool.mythicPity ? "신화 천장"
                : before + 1 >= pool.pity ? "전설 천장" : pool.rising(before + 1) ? "확률 상승" : "";
        record(player.getUniqueId(), player.getName(), String.join("|",
                LocalDateTime.now(ZONE).format(RECORD_TIME), pool.label, GachaPool.TABLE_VERSION,
                prize.tier().label, item.label + (prize.amount() > 1 ? " ×" + prize.amount() : ""),
                shards > 0 ? "조각 " + shards + "개로 바뀜" : "",
                "전설 천장 " + before + "→" + after, "신화 천장 " + mythicBefore + "→" + mythicAfter, note, serial));
        return new Pull(prize, granted, shards);
    }

    /** Writes a record line to the server log, the pull log and the player's own record (/가챠 기록). */
    private void record(UUID player, String name, String line) {
        plugin.getLogger().info("Gacha: " + name + " " + line);
        store.addRecord(player, line);
        try {
            Files.writeString(pullLog.toPath(), player + "|" + name + "|" + line + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not write " + pullLog, e);
        }
    }

    /** An admin's event gift of keys; recorded as "이벤트" next to the pulls. */
    public void grantKeys(Player player, GachaPool pool, int amount, String grantedBy) {
        store.give(player, pool.key(amount));
        record(player.getUniqueId(), player.getName(), String.join("|",
                LocalDateTime.now(ZONE).format(RECORD_TIME), pool.label, GachaPool.TABLE_VERSION,
                "이벤트", pool.keyName + " ×" + amount, "", "", "", "지급: " + grantedBy, "-"));
    }

    /** Result of {@link #simulate}: how often each tier and each legendary prize came up. */
    public record Simulation(int pulls, Map<Tier, Integer> tiers, Map<String, Integer> legendaries, int longestDrought) {
    }

    /**
     * Runs {@code pulls} pulls through the same draw as real pulls, with pity counts of its own
     * (no player is touched), to check the odds against the probability table.
     */
    public Simulation simulate(GachaPool pool, int pulls) {
        Map<Tier, Integer> tiers = new EnumMap<>(Tier.class);
        Map<String, Integer> legendaries = new LinkedHashMap<>();
        int count = 0;
        int mythicCount = 0;
        int longest = 0;
        for (int i = 0; i < pulls; i++) {
            Prize prize = pool.roll(count + 1, mythicCount + 1, ThreadLocalRandom.current());
            longest = Math.max(longest, count + 1);
            count = prize.tier() == Tier.LEGENDARY ? 0 : count + 1;
            mythicCount = prize.tier() == Tier.MYTHIC ? 0 : mythicCount + 1;
            tiers.merge(prize.tier(), 1, Integer::sum);
            if (prize.tier() == Tier.LEGENDARY) {
                legendaries.merge(prize.item().label, 1, Integer::sum);
            }
        }
        return new Simulation(pulls, tiers, legendaries, longest);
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
        if (Maintenance.blocks(player, Maintenance.Feature.GACHA)) {
            return;
        }
        // Holding right-click repeats the click every few ticks; without a pause that spends keys in a burst.
        int now = Bukkit.getCurrentTick();
        Integer last = lastPull.get(player.getUniqueId());
        if (last != null && now - last < PULL_COOLDOWN_TICKS) {
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!pool.key(1).isSimilar(hand)) {
            player.sendActionBar(Component.text(pool.vaultName + "는 " + pool.keyName + "로 열 수 있어요. 확률표: /가챠 info "
                    + pool.word, NamedTextColor.YELLOW));
            return;
        }
        if (player.getGameMode() != GameMode.CREATIVE) {
            hand.subtract();
            player.getInventory().setItemInMainHand(hand.isEmpty() ? null : hand);
        }
        lastPull.put(player.getUniqueId(), now);
        open(player, block, pool);
    }

    /**
     * Key taken, counts updated, prize decided and handed over (inventory, else the claim box) before anything
     * is shown. What pops out of the vault is only a look-alike that no one can pick up and that vanishes
     * after a second.
     */
    private void open(Player player, Block block, GachaPool pool) {
        Pull pull = pull(player, pool);
        Prize prize = pull.prize();
        ItemStack shown = prize.create();
        store.give(player, pull.granted());
        Location top = block.getLocation().add(0.5, 1.05, 0.5);
        Item display = block.getWorld().dropItem(top, shown.clone(), drop -> {
            drop.setVelocity(new Vector(0, 0.25, 0));
            drop.setCanPlayerPickup(false);
            drop.setCanMobPickup(false);
            // The "never" pickup delay also keeps it from merging with a real item lying nearby.
            drop.setPickupDelay(Short.MAX_VALUE);
            drop.getPersistentDataContainer().set(DISPLAY_TAG, PersistentDataType.BOOLEAN, true);
        });
        Bukkit.getScheduler().runTaskLater(plugin, display::remove, DISPLAY_TICKS);
        block.getWorld().playSound(INSERT_SOUND, top.getX(), top.getY(), top.getZ());
        block.getWorld().playSound(EJECT_SOUND, top.getX(), top.getY(), top.getZ());
        block.getWorld().spawnParticle(Particle.SMALL_FLAME, top, 12, 0.25, 0.1, 0.25, 0.02);
        announcer.announce(player, pool, prize, shown);
        if (pull.shards() > 0) {
            player.sendMessage(Component.text("이미 가진 " + prize.item().label + "이(가) 나와서 조각 " + pull.shards()
                    + "개로 바뀌었어요.", NamedTextColor.YELLOW));
        }
        if (prize.tier().announced()) {
            launchFirework(block, prize.tier());
        }
    }

    /** The look-alike must never be taken by a hopper. */
    @EventHandler(ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (event.getItem().getPersistentDataContainer().has(DISPLAY_TAG)) {
            event.setCancelled(true);
        }
    }

    /** A look-alike left over from a shutdown mid-animation is removed when its chunk loads again. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Item item && item.getPersistentDataContainer().has(DISPLAY_TAG)) {
                item.remove();
            }
        }
    }

    /** The vault shows a random prize of its own pool instead of trial chamber loot. */
    @EventHandler(ignoreCancelled = true)
    public void onDisplayItem(VaultDisplayItemEvent event) {
        GachaPool pool = poolOf(event.getBlock());
        if (pool != null) {
            List<Prize> prizes = GachaPool.PRIZES.stream().filter(p -> pool.weight(p.tier()) > 0).toList();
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

    // ---- effects ---------------------------------------------------------------------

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

    /** The prize's picture, name and count as the gacha messages show them (for /gacha info). */
    public static Component prizeName(ItemStack item) {
        return MiniMessage.miniMessage().deserialize("<icon> ", Placeholder.parsed("icon", GachaAnnouncer.icon(item)))
                .append(GachaAnnouncer.itemName(item))
                .colorIfAbsent(NamedTextColor.WHITE);
    }
}
