package moe.mchdf.util.custom;

import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import moe.mchdf.util.Stealth;
import moe.mchdf.util.dungeon.Dungeons;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The four charms and everything around a death outside the dungeon.
 *
 * <ul>
 * <li>Magnet charm: pulls loose items and experience orbs toward the carrier; picking up stays vanilla.
 *     Sneaking and right-clicking with it switches it off and on; the state is kept on the item.</li>
 * <li>Mending charm: picked-up experience repairs equipped gear.</li>
 * <li>Death: the immortal soul charm (a few times a day, never used up) comes before the soul charm (used up);
 *     a death neither saved is remembered for the footstep scroll.</li>
 * <li>Effects: a few particles around a carrier, sent per viewer so each viewer can turn them off.</li>
 * </ul>
 *
 * Which charms a player carries is cached and refreshed when their inventory changes, not scanned every tick.
 */
public final class CharmListener implements Listener {

    private static final NamespacedKey IMMORTAL_DAY = new NamespacedKey("mcutil", "immortal_day");
    private static final NamespacedKey IMMORTAL_USED = new NamespacedKey("mcutil", "immortal_used");
    private static final NamespacedKey EFFECTS_OFF = new NamespacedKey("mcutil", "charm_effects_off");
    /** On a dropped Item: whose death dropped it (UUID string) and when (epoch millis). */
    private static final NamespacedKey DEATH_OWNER = new NamespacedKey("mcutil", "death_drop_owner");
    private static final NamespacedKey DEATH_TIME = new NamespacedKey("mcutil", "death_drop_time");

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int RESET_HOUR = 6;

    private static final double MAGNET_RADIUS = 6;
    /** Another player's death drops stay theirs alone for 60 s. */
    private static final long DEATH_DROP_MILLIS = 60_000;
    /** Ticks before an item another player threw can be pulled (5 s). */
    private static final int THROWN_DELAY_TICKS = 100;
    /** Clicks closer together than this are one click (or a held button, which repeats every 4 ticks). */
    private static final int SWITCH_DEBOUNCE_TICKS = 6;
    private static final double EFFECT_RANGE_SQUARED = 32 * 32;
    private static final int CACHE_REFRESH_TICKS = 100;

    private static final List<CustomItem> CHARMS = List.of(CustomItem.MAGNET_CHARM, CustomItem.MENDING_CHARM,
            CustomItem.SOUL_CHARM, CustomItem.IMMORTAL_CHARM);
    private static final EquipmentSlot[] EQUIPPED = {EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HEAD,
            EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static final Sound TOTEM_SOUND = Sound.sound(Key.key("item.totem.use"), Sound.Source.PLAYER, 0.8f, 1f);
    private static final Sound SOUL_SOUND = Sound.sound(Key.key("item.totem.use"), Sound.Source.PLAYER, 0.5f, 1.4f);

    private static final Sound SWITCH_ON_SOUND = Sound.sound(Key.key("block.beacon.activate"), Sound.Source.PLAYER, 0.5f, 1.8f);
    private static final Sound SWITCH_OFF_SOUND = Sound.sound(Key.key("block.beacon.deactivate"), Sound.Source.PLAYER, 0.5f, 1.8f);

    private final Plugin plugin;
    private final Map<UUID, Set<CustomItem>> carried = new HashMap<>();
    private final Set<UUID> dirty = new HashSet<>();
    /** The tick of a player's last click that could switch a magnet charm. */
    private final Map<UUID, Integer> switchTick = new HashMap<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private int effectTick;

    /** The death being processed this tick, to tag the items it drops. */
    private @Nullable UUID deathPlayer;
    private @Nullable Location deathLocation;
    private int deathTick = -1;

    public CharmListener(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        // Every 4 ticks (0.2 s) so pulled items glide rather than jump.
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::tickMagnets, 4L, 4L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::tickEffects, 10L, 10L));
    }

    public void shutdown() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        carried.clear();
    }

    // ---- which charms a player carries ------------------------------------------------

    /** The charms in the player's inventory that work for them (their own or unbound, and not switched off). */
    public Set<CustomItem> carried(Player player) {
        UUID id = player.getUniqueId();
        Set<CustomItem> set = carried.get(id);
        if (set == null || dirty.remove(id)) {
            set = EnumSet.noneOf(CustomItem.class);
            for (ItemStack item : player.getInventory().getContents()) {
                CustomItem custom = CustomItem.of(item);
                if (custom != null && CHARMS.contains(custom) && !Bound.isOthers(item, player)
                        && !switchedOff(item)) {
                    set.add(custom);
                }
            }
            carried.put(id, set);
        }
        return set;
    }

    @EventHandler
    public void onSlotChange(PlayerInventorySlotChangeEvent event) {
        dirty.add(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        dirty.add(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        carried.remove(event.getPlayer().getUniqueId());
        dirty.remove(event.getPlayer().getUniqueId());
        switchTick.remove(event.getPlayer().getUniqueId());
    }

    // ---- magnet charm -----------------------------------------------------------------

    /** True for a magnet charm its owner switched off. */
    private static boolean switchedOff(ItemStack item) {
        return CustomItem.MAGNET_CHARM.is(item) && item.getPersistentDataContainer().has(Keys.MAGNET_OFF);
    }

    /** The player has a magnet charm of their own, but every one of them is switched off. */
    public boolean magnetSwitchedOff(Player player) {
        if (carried(player).contains(CustomItem.MAGNET_CHARM)) {
            return false;
        }
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && switchedOff(item) && !Bound.isOthers(item, player)) {
                return true;
            }
        }
        return false;
    }

    /** Sneak + right-click with the magnet charm in hand switches it off or on. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSwitchMagnet(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        EquipmentSlot hand = event.getHand();
        // An item bound to someone else was already refused by the binding listener.
        if (!event.getAction().isRightClick() || hand == null || !player.isSneaking()
                || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        ItemStack item = player.getInventory().getItem(hand);
        if (!CustomItem.MAGNET_CHARM.is(item)) {
            return;
        }
        event.setCancelled(true);
        // A click on a block arrives twice (block, then air), since switching changes the item in between.
        int tick = Bukkit.getCurrentTick();
        Integer last = switchTick.put(player.getUniqueId(), tick);
        if (last != null && tick - last < SWITCH_DEBOUNCE_TICKS) {
            return;
        }
        boolean on = switchedOff(item);
        item.editMeta(meta -> {
            if (on) {
                meta.getPersistentDataContainer().remove(Keys.MAGNET_OFF);
            } else {
                meta.getPersistentDataContainer().set(Keys.MAGNET_OFF, PersistentDataType.BOOLEAN, true);
            }
        });
        CustomItem.refreshLore(item);
        player.getInventory().setItem(hand, item);
        dirty.add(player.getUniqueId());
        player.playSound(on ? SWITCH_ON_SOUND : SWITCH_OFF_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("자석 부적을 " + (on ? "켰어요." : "껐어요."),
                on ? NamedTextColor.GREEN : NamedTextColor.GRAY));
    }

    private void tickMagnets() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getGameMode() == GameMode.SPECTATOR || player.isDead() || Dungeons.inDungeon(player)
                    || !carried(player).contains(CustomItem.MAGNET_CHARM)) {
                continue;
            }
            Location target = player.getLocation().add(0, 0.6, 0);
            for (Entity entity : player.getNearbyEntities(MAGNET_RADIUS, MAGNET_RADIUS, MAGNET_RADIUS)) {
                if (entity instanceof Item item) {
                    if (!pullable(item, player, now)) {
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
                if (entity instanceof Item && ThreadLocalRandom.current().nextInt(3) == 0) {
                    show(player, Particle.ELECTRIC_SPARK, entity.getLocation().add(0, 0.25, 0), 1, 0.05, 0);
                }
            }
        }
    }

    private static boolean pullable(Item item, Player player, long now) {
        UUID self = player.getUniqueId();
        if (!item.canPlayerPickup() || item.getPickupDelay() >= Short.MAX_VALUE) {
            return false;
        }
        // An item meant for or bound to someone else stays put.
        if ((item.getOwner() != null && !item.getOwner().equals(self)) || Bound.isOthers(item.getItemStack(), player)) {
            return false;
        }
        if (item.getThrower() != null && !item.getThrower().equals(self) && item.getTicksLived() < THROWN_DELAY_TICKS) {
            return false;
        }
        PersistentDataContainer data = item.getPersistentDataContainer();
        String deathOwner = data.get(DEATH_OWNER, PersistentDataType.STRING);
        if (deathOwner != null && !deathOwner.equals(self.toString())
                && now - data.getOrDefault(DEATH_TIME, PersistentDataType.LONG, 0L) < DEATH_DROP_MILLIS) {
            return false;
        }
        // Items on their way into a hopper (a friend's farm) are left alone.
        Block block = item.getLocation().getBlock();
        return block.getRelative(0, -1, 0).getType() != Material.HOPPER
                && block.getRelative(0, -2, 0).getType() != Material.HOPPER
                && block.getType() != Material.HOPPER;
    }

    /** Remembers a death that drops items, so the items spawned right after it can be tagged. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathDrops(PlayerDeathEvent event) {
        if (event.getKeepInventory() || event.getDrops().isEmpty()) {
            return;
        }
        deathPlayer = event.getEntity().getUniqueId();
        deathLocation = event.getEntity().getLocation();
        deathTick = Bukkit.getCurrentTick();
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (deathPlayer == null || deathLocation == null || deathTick != Bukkit.getCurrentTick()) {
            return;
        }
        Item item = event.getEntity();
        // Checked by position as well: a player's own Q-drops carry a thrower, death drops don't.
        if (item.getThrower() != null || !item.getWorld().equals(deathLocation.getWorld())
                || item.getLocation().distanceSquared(deathLocation) > 9) {
            return;
        }
        item.getPersistentDataContainer().set(DEATH_OWNER, PersistentDataType.STRING, deathPlayer.toString());
        item.getPersistentDataContainer().set(DEATH_TIME, PersistentDataType.LONG, System.currentTimeMillis());
    }

    // ---- mending charm ----------------------------------------------------------------

    /**
     * Spends the orb's experience on equipped gear before the player gets it: 2 durability per point for vanilla
     * items, 1 per point for the hammer and the axe (which it never un-breaks). What is left stays in the orb.
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onPickupExperience(PlayerPickupExperienceEvent event) {
        Player player = event.getPlayer();
        if (Dungeons.inDungeon(player) || !carried(player).contains(CustomItem.MENDING_CHARM)) {
            return;
        }
        ExperienceOrb orb = event.getExperienceOrb();
        int experience = orb.getExperience();
        if (experience <= 0) {
            return;
        }
        int before = experience;
        PlayerInventory inventory = player.getInventory();
        for (EquipmentSlot slot : EQUIPPED) {
            if (experience <= 0) {
                break;
            }
            ItemStack item = inventory.getItem(slot);
            if (item.isEmpty() || Bound.isOthers(item, player)) {
                continue;
            }
            if (Durability.isTool(item)) {
                int value = Durability.get(item);
                if (value <= 0 || value >= CustomItem.TOOL_DURABILITY) {
                    continue;
                }
                int repaired = Math.min(experience, CustomItem.TOOL_DURABILITY - value);
                Durability.set(item, value + repaired);
                experience -= repaired;
                inventory.setItem(slot, item);
            } else if (item.getItemMeta() instanceof Damageable damageable && !damageable.isUnbreakable()
                    && damageable.getDamage() > 0) {
                int repaired = Math.min(experience * 2, damageable.getDamage());
                item.editMeta(Damageable.class, meta -> meta.setDamage(meta.getDamage() - repaired));
                experience -= (repaired + 1) / 2;
                inventory.setItem(slot, item);
            }
        }
        if (experience != before) {
            orb.setExperience(Math.max(0, experience));
            show(player, Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1.0, 0), 8, 0.4, 0);
        }
    }

    // ---- death ------------------------------------------------------------------------

    /**
     * Runs after the dungeon's own handler (LOWEST), which keeps the inventory there; a dungeon death never
     * reaches the charms and is never recorded.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (Dungeons.inDungeon(player) || event.getKeepInventory()) {
            return;
        }
        Player killer = player.getKiller();
        boolean pvp = killer != null && !killer.equals(player);
        if (!pvp || plugin.getConfig().getBoolean("charms-in-pvp", true)) {
            dirty.add(player.getUniqueId());
            Set<CustomItem> charms = carried(player);
            if (charms.contains(CustomItem.IMMORTAL_CHARM) && immortalLeft(player) > 0) {
                protect(event);
                PersistentDataContainer data = player.getPersistentDataContainer();
                data.set(IMMORTAL_USED, PersistentDataType.INTEGER, immortalUsed(player) + 1);
                int left = immortalLeft(player);
                player.playSound(TOTEM_SOUND, Sound.Emitter.self());
                show(player, Particle.SOUL, player.getLocation().add(0, 1.0, 0), 40, 0.5, 0.08);
                show(player, Particle.SOUL_FIRE_FLAME, player.getLocation().add(0, 1.0, 0), 30, 0.4, 0.05);
                player.sendMessage(Component.text("✦ 불멸 발동 · 오늘 " + left + "/" + maxUses() + " 남음", NamedTextColor.AQUA)
                        .append(Component.text("  아이템과 경험치를 지켰어요.", NamedTextColor.GRAY)));
                return;
            }
            if (charms.contains(CustomItem.SOUL_CHARM) && removeOne(player, CustomItem.SOUL_CHARM)) {
                protect(event);
                player.playSound(SOUL_SOUND, Sound.Emitter.self());
                player.sendMessage(Component.text("✦ 영혼 보존 부적이 아이템과 경험치를 지켰어요.", NamedTextColor.GRAY)
                        .append(Component.text("  남은 부적 " + count(player, CustomItem.SOUL_CHARM) + "개",
                                NamedTextColor.DARK_GRAY)));
                return;
            }
        }
        // Only a death that dropped the player's items is worth walking back to.
        if (!event.getDrops().isEmpty()) {
            Location at = player.getLocation();
            player.getPersistentDataContainer().set(Keys.LAST_DEATH, PersistentDataType.STRING, String.join(";",
                    at.getWorld().getUID().toString(), Double.toString(at.getX()), Double.toString(at.getY()),
                    Double.toString(at.getZ()), Long.toString(System.currentTimeMillis())));
        }
    }

    private static void protect(PlayerDeathEvent event) {
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
    }

    private static boolean removeOne(Player player, CustomItem type) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (type.is(item) && !Bound.isOthers(item, player)) {
                item.subtract();
                inventory.setItem(slot, item.isEmpty() ? null : item);
                return true;
            }
        }
        return false;
    }

    private static int count(Player player, CustomItem type) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (type.is(item) && !Bound.isOthers(item, player)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    // ---- immortal charm uses ----------------------------------------------------------

    /** Uses per day from the config, 1 to 5. */
    public int maxUses() {
        return Math.clamp(plugin.getConfig().getInt("immortal-uses-per-day", 3), 1, 5);
    }

    /** How many more times the immortal charm fires for this player today (the day turns at 06:00 KST). */
    public int immortalLeft(Player player) {
        return Math.max(0, maxUses() - immortalUsed(player));
    }

    /** Today's used count; a count from an earlier day is reset first. */
    private int immortalUsed(Player player) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        String today = ZonedDateTime.now(KST).minusHours(RESET_HOUR).toLocalDate().toString();
        if (!today.equals(data.get(IMMORTAL_DAY, PersistentDataType.STRING))) {
            data.set(IMMORTAL_DAY, PersistentDataType.STRING, today);
            data.set(IMMORTAL_USED, PersistentDataType.INTEGER, 0);
            return 0;
        }
        return data.getOrDefault(IMMORTAL_USED, PersistentDataType.INTEGER, 0);
    }

    // ---- effects ----------------------------------------------------------------------

    public boolean effectsOn(Player viewer) {
        return !viewer.getPersistentDataContainer().has(EFFECTS_OFF);
    }

    /** Turns charm effects on or off on the viewer's own screen; returns the new state. */
    public boolean toggleEffects(Player viewer) {
        boolean on = !effectsOn(viewer);
        if (on) {
            viewer.getPersistentDataContainer().remove(EFFECTS_OFF);
        } else {
            viewer.getPersistentDataContainer().set(EFFECTS_OFF, PersistentDataType.BOOLEAN, true);
        }
        return on;
    }

    private void tickEffects() {
        effectTick += 10;
        if (effectTick % CACHE_REFRESH_TICKS == 0) {
            // Fallback for inventory changes that raise no slot event.
            Bukkit.getOnlinePlayers().forEach(p -> dirty.add(p.getUniqueId()));
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Set<CustomItem> charms = carried(player);
            if (charms.isEmpty() || !effectsVisible(player)) {
                continue;
            }
            Location at = player.getLocation();
            if (charms.contains(CustomItem.MAGNET_CHARM)) {
                show(player, Particle.ELECTRIC_SPARK, at.clone().add(0, 0.9, 0), 1 + random.nextInt(2), 0.25, 0);
            }
            if (charms.contains(CustomItem.MENDING_CHARM) && random.nextInt(4) == 0) {
                // Roughly where the main hand is: to the right of where the player faces.
                double yaw = Math.toRadians(at.getYaw() + 90);
                show(player, Particle.HAPPY_VILLAGER,
                        at.clone().add(Math.cos(yaw) * 0.4, 0.9, Math.sin(yaw) * 0.4), 1, 0.1, 0);
            }
            int flames = charms.contains(CustomItem.IMMORTAL_CHARM) ? immortalLeft(player) : 0;
            if (flames > 0) {
                double base = effectTick * 0.12;
                for (int i = 0; i < flames; i++) {
                    double angle = base + i * 2 * Math.PI / flames;
                    show(player, Particle.SOUL_FIRE_FLAME,
                            at.clone().add(Math.cos(angle) * 0.45, 2.25, Math.sin(angle) * 0.45), 1, 0, 0);
                }
            } else if (charms.contains(CustomItem.SOUL_CHARM) && !charms.contains(CustomItem.IMMORTAL_CHARM)) {
                show(player, Particle.END_ROD, at.clone().add(0, 0.1, 0), 1, 0.25, 0.01);
            }
        }
    }

    private static boolean effectsVisible(Player carrier) {
        return carrier.getGameMode() != GameMode.SPECTATOR && !carrier.isDead() && !Dungeons.inDungeon(carrier)
                && !carrier.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    /**
     * Shows particles around {@code carrier} to each nearby viewer who has effects on and can see the carrier.
     * Nothing is shown for an invisible, spectating or dungeon-bound carrier.
     */
    private void show(Player carrier, Particle particle, Location at, int count, double spread, double speed) {
        if (!effectsVisible(carrier)) {
            return;
        }
        for (Player viewer : carrier.getWorld().getPlayers()) {
            if (viewer.getLocation().distanceSquared(at) <= EFFECT_RANGE_SQUARED && effectsOn(viewer)
                    && Stealth.canSee(viewer, carrier)) {
                viewer.spawnParticle(particle, at, count, spread, spread, spread, speed);
            }
        }
    }
}
