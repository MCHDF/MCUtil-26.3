package moe.mchdf.util.custom;

import moe.mchdf.util.dungeon.Dungeons;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Boss;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The gacha items that are used with a right-click or eaten: experience crystals, detection dust, the capture
 * orb, the footstep scroll, the repair kit, the earth blessing, the experience jar, the craftsman's grace, the
 * mining bomb, the dungeon blessing and the flatten scroll. Every handled right-click is cancelled, so the
 * vanilla item underneath (a snowball, a fire charge, an anvil, a map...) never does its own thing.
 */
public final class UsableItemListener implements Listener {

    private static final NamespacedKey CAPTURED_ENTITY = new NamespacedKey("mcutil", "captured_entity");
    private static final NamespacedKey BOMB = new NamespacedKey("mcutil", "mining_bomb");

    private static final int DUST_RADIUS = 16;
    private static final int DUST_TICKS = 10 * 20;
    private static final int FOOD_EFFECT_TICKS = 3 * 60 * 20;
    private static final int BLESSING_RADIUS = 8;
    private static final long FOOTSTEP_WINDOW_MILLIS = 10 * 60 * 1000L;
    private static final int ARRIVAL_PROTECTION_TICKS = 3 * 20;
    private static final int FLATTEN_RADIUS = 10;
    private static final int FLATTEN_CONFIRM_TICKS = 5 * 20;
    private static final int FLATTEN_COLUMNS_PER_TICK = 40;

    private static final Sound USE_SOUND = sound("entity.experience_orb.pickup", 1f, 1f);
    private static final Sound REPAIR_SOUND = sound("block.anvil.use", 0.6f, 1.4f);
    private static final Sound DUST_SOUND = sound("block.amethyst_block.chime", 1f, 1.2f);
    private static final Sound GROW_SOUND = sound("item.bone_meal.use", 1f, 1f);
    private static final Sound ORB_SOUND = sound("entity.ender_eye.death", 0.8f, 1.2f);
    private static final Sound TELEPORT_SOUND = sound("entity.enderman.teleport", 0.8f, 1f);
    private static final Sound THROW_SOUND = sound("entity.snowball.throw", 0.8f, 0.6f);
    private static final Sound BLAST_SOUND = sound("entity.generic.explode", 0.8f, 1.2f);
    private static final Sound BLESS_SOUND = sound("block.beacon.activate", 0.8f, 1.4f);

    /** What the mining bomb breaks: stone, dirt and deepslate kinds. Ores and everything else stay. */
    private static final Set<Material> BOMB_EXTRA = EnumSet.of(Material.COBBLESTONE, Material.COBBLED_DEEPSLATE);
    /** Natural ground the flatten scroll moves, besides the stone, dirt and sand tags. */
    private static final Set<Material> TERRAIN_EXTRA = EnumSet.of(Material.GRAVEL, Material.SANDSTONE,
            Material.RED_SANDSTONE, Material.SNOW_BLOCK, Material.CLAY, Material.END_STONE, Material.CALCITE,
            Material.SOUL_SAND, Material.SOUL_SOIL, Material.ICE, Material.PACKED_ICE);
    /** Blocks that drop something else than themselves when the flatten scroll cuts them. */
    private static final Map<Material, Material> CUT_DROPS = new EnumMap<>(Map.of(
            Material.STONE, Material.COBBLESTONE,
            Material.DEEPSLATE, Material.COBBLED_DEEPSLATE,
            Material.GRASS_BLOCK, Material.DIRT,
            Material.PODZOL, Material.DIRT,
            Material.MYCELIUM, Material.DIRT));
    private static final Set<Material> EXTRA_CROPS = EnumSet.of(Material.NETHER_WART, Material.COCOA,
            Material.SWEET_BERRY_BUSH);
    /** Crops whose age can't simply be set (they change block or height); bone meal grows them instead. */
    private static final Set<Material> BONE_MEAL_CROPS = EnumSet.of(Material.TORCHFLOWER_CROP, Material.PITCHER_CROP);

    /** Korean names of the animals an orb usually holds, for the orb's lore. */
    private static final Map<EntityType, String> ANIMAL_NAMES = Map.ofEntries(
            Map.entry(EntityType.COW, "소"), Map.entry(EntityType.PIG, "돼지"), Map.entry(EntityType.SHEEP, "양"),
            Map.entry(EntityType.CHICKEN, "닭"), Map.entry(EntityType.HORSE, "말"), Map.entry(EntityType.DONKEY, "당나귀"),
            Map.entry(EntityType.MULE, "노새"), Map.entry(EntityType.LLAMA, "라마"), Map.entry(EntityType.WOLF, "늑대"),
            Map.entry(EntityType.CAT, "고양이"), Map.entry(EntityType.PARROT, "앵무새"), Map.entry(EntityType.RABBIT, "토끼"),
            Map.entry(EntityType.GOAT, "염소"), Map.entry(EntityType.FOX, "여우"), Map.entry(EntityType.BEE, "벌"),
            Map.entry(EntityType.CAMEL, "낙타"), Map.entry(EntityType.TURTLE, "거북"), Map.entry(EntityType.PANDA, "판다"),
            Map.entry(EntityType.AXOLOTL, "아홀로틀"), Map.entry(EntityType.FROG, "개구리"),
            Map.entry(EntityType.MOOSHROOM, "무시룸"), Map.entry(EntityType.OCELOT, "오실롯"),
            Map.entry(EntityType.SNIFFER, "스니퍼"), Map.entry(EntityType.ARMADILLO, "아르마딜로"),
            Map.entry(EntityType.POLAR_BEAR, "북극곰"), Map.entry(EntityType.STRIDER, "스트라이더"));

    private final Plugin plugin;
    private final PlayerStore store;
    /** The tick a player last used something that must not fire twice in one click (kit, orb on an entity). */
    private final Map<UUID, Integer> handledTick = new HashMap<>();
    /** Flatten scrolls shown but not confirmed yet. */
    private final Map<UUID, Preview> previews = new HashMap<>();
    /** Players who just arrived by footstep scroll, and the tick their protection ends. */
    private final Map<UUID, Integer> protectedUntil = new HashMap<>();

    private record Preview(Location center, int tick) {
    }

    public UsableItemListener(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    // ---- right-click -----------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        // An item bound to someone else was already refused by the binding listener.
        if (hand == null || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        Player player = event.getPlayer();
        PlayerInventory inventory = player.getInventory();
        ItemStack item = inventory.getItem(hand);
        CustomItem custom = CustomItem.of(item);

        // A trident or an elytra in the main hand takes the click before the off hand gets one, so the kit in
        // the off hand is also triggered from the main-hand click.
        if (hand == EquipmentSlot.HAND && custom != CustomItem.REPAIR_KIT
                && CustomItem.REPAIR_KIT.is(inventory.getItemInOffHand())
                && !Bound.isOthers(inventory.getItemInOffHand(), player) && isRepairTarget(item)) {
            event.setCancelled(true);
            repair(player);
            return;
        }
        if (custom == null) {
            return;
        }
        switch (custom) {
            case SMALL_XP_CRYSTAL -> crystal(event, player, hand, item, 30);
            case XP_CRYSTAL -> crystal(event, player, hand, item, 150);
            case GREAT_XP_CRYSTAL -> crystal(event, player, hand, item, CustomItem.LEVEL_30_POINTS);
            case DETECT_DUST -> {
                event.setCancelled(true);
                detect(player, hand, item);
            }
            case REPAIR_KIT -> {
                event.setCancelled(true);
                if (hand == EquipmentSlot.OFF_HAND) {
                    repair(player);
                } else {
                    bar(player, "수리 키트는 왼손에 들고, 고칠 장비를 오른손에 든 채 우클릭하세요.", NamedTextColor.YELLOW);
                }
            }
            case EARTH_BLESSING -> {
                event.setCancelled(true);
                bless(player, hand, item);
            }
            case EXPERIENCE_JAR -> {
                // Cancelled always, or the bottle would be thrown like a bottle o' enchanting.
                event.setCancelled(true);
                if (player.isSneaking()) {
                    releaseExperience(player, item);
                } else {
                    storeExperience(player, item);
                }
                inventory.setItem(hand, item);
            }
            case CRAFTSMAN_GRACE -> {
                event.setCancelled(true);
                grace(player, hand, item);
            }
            case MINING_BOMB -> {
                event.setCancelled(true);
                throwBomb(player, hand, item);
            }
            case DUNGEON_BLESSING -> {
                // The item is a trial key: it must never open a vanilla vault.
                event.setCancelled(true);
                dungeonBlessing(player, hand, item);
            }
            case FLATTEN_SCROLL -> {
                event.setCancelled(true);
                flatten(player, hand, item);
            }
            case CAPTURE_ORB -> {
                event.setCancelled(true);
                if (handledThisTick(player)) {
                    return;
                }
                if (!isFilled(item)) {
                    bar(player, "담을 동물에게 우클릭하세요.", NamedTextColor.YELLOW);
                } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
                    release(player, hand, item, event.getClickedBlock().getRelative(event.getBlockFace()));
                } else {
                    bar(player, "풀어 줄 땅에 우클릭하세요.", NamedTextColor.YELLOW);
                }
            }
            case FOOTSTEP_SCROLL -> {
                // The item is an empty map: it must not turn into a filled one.
                event.setCancelled(true);
                footstep(player, hand, item);
            }
            default -> {
            }
        }
    }

    private boolean handledThisTick(Player player) {
        Integer tick = handledTick.get(player.getUniqueId());
        return tick != null && tick == Bukkit.getCurrentTick();
    }

    private void markHandled(Player player) {
        handledTick.put(player.getUniqueId(), Bukkit.getCurrentTick());
    }

    /** Takes one of the used item, unless the player is in creative mode, and writes the stack back. */
    private static void useUp(Player player, EquipmentSlot hand, ItemStack item) {
        if (player.getGameMode() != GameMode.CREATIVE) {
            item.subtract();
        }
        player.getInventory().setItem(hand, item.isEmpty() ? null : item);
    }

    // ---- foods -----------------------------------------------------------------------

    /** The food component feeds the player; the foods with an effect get it here. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onConsume(PlayerItemConsumeEvent event) {
        CustomItem custom = CustomItem.of(event.getItem());
        if (custom == null) {
            return;
        }
        Player player = event.getPlayer();
        if (Bound.isOthers(event.getItem(), player)) {
            event.setCancelled(true);
            return;
        }
        if (custom == CustomItem.RICE_BALL) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, FOOD_EFFECT_TICKS, 0));
        } else if (custom == CustomItem.GLOW_CANDY) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, FOOD_EFFECT_TICKS, 0));
        }
    }

    // ---- experience crystals ---------------------------------------------------------

    private void crystal(PlayerInteractEvent event, Player player, EquipmentSlot hand, ItemStack item, int points) {
        event.setCancelled(true);
        // Mending isn't applied, so the whole amount goes to the player's levels.
        player.giveExp(points, false);
        useUp(player, hand, item);
        player.playSound(USE_SOUND, Sound.Emitter.self());
        bar(player, "경험치 " + String.format("%,d", points) + "을 얻었어요.", NamedTextColor.GREEN);
    }

    // ---- detection dust --------------------------------------------------------------

    private void detect(Player player, EquipmentSlot hand, ItemStack item) {
        int found = 0;
        for (Entity entity : player.getNearbyEntities(DUST_RADIUS, DUST_RADIUS, DUST_RADIUS)) {
            if (entity instanceof LivingEntity living && !(entity instanceof Player)
                    && entity.getLocation().distanceSquared(player.getLocation()) <= DUST_RADIUS * DUST_RADIUS) {
                living.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, DUST_TICKS, 0, false, false, false));
                found++;
            }
        }
        useUp(player, hand, item);
        player.getWorld().spawnParticle(Particle.GLOW, player.getLocation().add(0, 1, 0), 40, 1.5, 0.8, 1.5, 0.05);
        player.playSound(DUST_SOUND, Sound.Emitter.self());
        bar(player, found == 0 ? "근처에 몹이 없어요." : "몹 " + found + "마리가 10초 동안 빛나요.",
                found == 0 ? NamedTextColor.GRAY : NamedTextColor.GREEN);
    }

    // ---- repair kit ------------------------------------------------------------------

    private static boolean isRepairTarget(@Nullable ItemStack item) {
        return item != null && !item.isEmpty() && (Durability.isTool(item) || item.getType() == Material.ELYTRA
                || item.getType() == Material.TRIDENT);
    }

    /** The kit in the off hand repairs what the main hand holds: 20% of a hammer or axe, 50% of an elytra or trident. */
    private void repair(Player player) {
        if (handledThisTick(player)) {
            return;
        }
        markHandled(player);
        PlayerInventory inventory = player.getInventory();
        ItemStack kit = inventory.getItemInOffHand();
        ItemStack target = inventory.getItemInMainHand();
        if (!isRepairTarget(target)) {
            bar(player, "수리 키트는 광부의 망치, 벌목 도끼, 겉날개, 삼지창에만 쓸 수 있어요.", NamedTextColor.RED);
            return;
        }
        int restored;
        if (Durability.isTool(target)) {
            if (Bound.isOthers(target, player)) {
                return;
            }
            restored = Durability.restorePercent(target, 20);
        } else {
            restored = repairVanilla(target, 50);
        }
        if (restored <= 0) {
            bar(player, "이미 내구도가 가득 찼어요.", NamedTextColor.YELLOW);
            return;
        }
        inventory.setItemInMainHand(target);
        useUp(player, EquipmentSlot.OFF_HAND, kit);
        player.playSound(REPAIR_SOUND, Sound.Emitter.self());
        bar(player, "내구도를 " + restored + " 회복했어요.", NamedTextColor.GREEN);
    }

    /** Restores {@code percent} of the item's vanilla durability; returns the points restored. */
    private static int repairVanilla(ItemStack item, int percent) {
        if (!(item.getItemMeta() instanceof Damageable damageable) || damageable.isUnbreakable()) {
            return 0;
        }
        int max = damageable.hasMaxDamage() ? damageable.getMaxDamage() : item.getType().getMaxDurability();
        if (max <= 0 || damageable.getDamage() <= 0) {
            return 0;
        }
        int restored = Math.min(damageable.getDamage(), (int) Math.ceil(max * percent / 100.0));
        item.editMeta(Damageable.class, meta -> meta.setDamage(meta.getDamage() - restored));
        return restored;
    }

    // ---- earth blessing --------------------------------------------------------------

    private void bless(Player player, EquipmentSlot hand, ItemStack item) {
        Block center = player.getLocation().getBlock();
        int grown = 0;
        for (int x = -BLESSING_RADIUS; x <= BLESSING_RADIUS; x++) {
            for (int y = -BLESSING_RADIUS; y <= BLESSING_RADIUS; y++) {
                for (int z = -BLESSING_RADIUS; z <= BLESSING_RADIUS; z++) {
                    if (x * x + y * y + z * z <= BLESSING_RADIUS * BLESSING_RADIUS + BLESSING_RADIUS
                            && grow(center.getRelative(x, y, z))) {
                        grown++;
                    }
                }
            }
        }
        if (grown == 0) {
            bar(player, "근처에 자랄 작물이나 묘목이 없어요.", NamedTextColor.YELLOW);
            return;
        }
        useUp(player, hand, item);
        player.playSound(GROW_SOUND, Sound.Emitter.self());
        bar(player, "작물과 묘목 " + grown + "개가 다 자랐어요.", NamedTextColor.GREEN);
    }

    /** Grows one crop or sapling to the end; false when the block is neither or is already grown. */
    private static boolean grow(Block block) {
        Material type = block.getType();
        if (Tag.SAPLINGS.isTagged(type) || BONE_MEAL_CROPS.contains(type)) {
            // A sapling needs room and luck for each bone meal; a few dozen tries grow whatever can grow.
            for (int i = 0; i < 40 && block.getType() == type; i++) {
                block.applyBoneMeal(BlockFace.UP);
            }
            if (block.getType() == type) {
                return false;
            }
        } else if ((Tag.CROPS.isTagged(type) || EXTRA_CROPS.contains(type)) && block.getBlockData() instanceof Ageable age) {
            if (age.getAge() >= age.getMaximumAge()) {
                return false;
            }
            age.setAge(age.getMaximumAge());
            block.setBlockData(age);
        } else {
            return false;
        }
        block.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, block.getLocation().add(0.5, 0.5, 0.5), 6, 0.3, 0.3, 0.3);
        return true;
    }

    // ---- experience jar --------------------------------------------------------------

    private void storeExperience(Player player, ItemStack jar) {
        int stored = storedExperience(jar);
        int room = CustomItem.LEVEL_30_POINTS - stored;
        int have = player.calculateTotalExperiencePoints();
        if (room <= 0) {
            bar(player, "병이 가득 찼어요. (1,395포인트)", NamedTextColor.YELLOW);
            return;
        }
        if (have <= 0) {
            bar(player, "담을 경험치가 없어요.", NamedTextColor.YELLOW);
            return;
        }
        // Points, not levels: a level is worth more the higher it is, so moving levels would mint experience.
        int moved = Math.min(room, have);
        player.setExperienceLevelAndProgress(have - moved);
        setStoredExperience(jar, stored + moved);
        player.playSound(USE_SOUND, Sound.Emitter.self());
        bar(player, "경험치 " + moved + "을 담았어요. (" + (stored + moved) + "/" + CustomItem.LEVEL_30_POINTS + ")",
                NamedTextColor.GREEN);
    }

    private void releaseExperience(Player player, ItemStack jar) {
        int stored = storedExperience(jar);
        if (stored <= 0) {
            bar(player, "병이 비어 있어요.", NamedTextColor.YELLOW);
            return;
        }
        setStoredExperience(jar, 0);
        player.giveExp(stored, false);
        player.playSound(USE_SOUND, Sound.Emitter.self());
        bar(player, "경험치 " + stored + "을 꺼냈어요.", NamedTextColor.GREEN);
    }

    private static int storedExperience(ItemStack jar) {
        return jar.getPersistentDataContainer().getOrDefault(Keys.STORED_XP, PersistentDataType.INTEGER, 0);
    }

    private static void setStoredExperience(ItemStack jar, int points) {
        jar.editPersistentDataContainer(data -> data.set(Keys.STORED_XP, PersistentDataType.INTEGER, points));
        CustomItem.refreshLore(jar);
    }

    // ---- craftsman's grace -----------------------------------------------------------

    private void grace(Player player, EquipmentSlot hand, ItemStack grace) {
        PlayerInventory inventory = player.getInventory();
        int repaired = 0;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.isEmpty()) {
                continue;
            }
            boolean changed;
            if (Durability.isTool(item)) {
                changed = !Bound.isOthers(item, player) && Durability.restorePercent(item, 75) > 0;
            } else {
                changed = repairVanilla(item, 100) > 0;
            }
            if (changed) {
                inventory.setItem(slot, item);
                repaired++;
            }
        }
        if (repaired == 0) {
            bar(player, "고칠 장비가 없어요.", NamedTextColor.YELLOW);
            return;
        }
        // Read the grace again: repairing wrote into the inventory it sits in.
        ItemStack current = inventory.getItem(hand);
        useUp(player, hand, CustomItem.CRAFTSMAN_GRACE.is(current) ? current : grace);
        player.playSound(REPAIR_SOUND, Sound.Emitter.self());
        bar(player, "장비 " + repaired + "개를 고쳤어요.", NamedTextColor.GREEN);
    }

    // ---- mining bomb -----------------------------------------------------------------

    private void throwBomb(Player player, EquipmentSlot hand, ItemStack item) {
        if (Dungeons.inDungeon(player)) {
            bar(player, "던전에서는 쓸 수 없어요.", NamedTextColor.RED);
            return;
        }
        player.launchProjectile(Snowball.class, null, bomb -> {
            bomb.setItem(new ItemStack(Material.FIRE_CHARGE));
            bomb.getPersistentDataContainer().set(BOMB, PersistentDataType.BOOLEAN, true);
        });
        useUp(player, hand, item);
        player.playSound(THROW_SOUND, Sound.Emitter.self());
    }

    @EventHandler
    public void onBombHit(ProjectileHitEvent event) {
        if (!event.getEntity().getPersistentDataContainer().has(BOMB)) {
            return;
        }
        // Cancelled so the snowball underneath hurts and pushes nothing.
        event.setCancelled(true);
        Block center = event.getHitBlock() != null ? event.getHitBlock() : event.getEntity().getLocation().getBlock();
        event.getEntity().remove();
        if (Dungeons.isDungeonWorld(center.getWorld())) {
            return;
        }
        ItemStack pickaxe = new ItemStack(Material.IRON_PICKAXE);
        for (int x = -2; x <= 2; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    Block block = center.getRelative(x, y, z);
                    Material type = block.getType();
                    if (Tag.BASE_STONE_OVERWORLD.isTagged(type) || Tag.DIRT.isTagged(type) || BOMB_EXTRA.contains(type)) {
                        block.breakNaturally(pickaxe);
                    }
                }
            }
        }
        Location at = center.getLocation().add(0.5, 0.5, 0.5);
        center.getWorld().spawnParticle(Particle.EXPLOSION, at, 6, 1.2, 1.2, 1.2);
        center.getWorld().playSound(BLAST_SOUND, at.getX(), at.getY(), at.getZ());
    }

    // ---- dungeon blessing ------------------------------------------------------------

    private void dungeonBlessing(Player player, EquipmentSlot hand, ItemStack item) {
        if (Dungeons.inDungeon(player)) {
            bar(player, "던전에 들어가기 전에 써야 해요.", NamedTextColor.RED);
            return;
        }
        if (player.getPersistentDataContainer().getOrDefault(Keys.DUNGEON_BLESSING, PersistentDataType.BOOLEAN, false)) {
            bar(player, "이미 던전 축복을 받았어요. 한 번에 1개만 쓸 수 있어요.", NamedTextColor.YELLOW);
            return;
        }
        player.getPersistentDataContainer().set(Keys.DUNGEON_BLESSING, PersistentDataType.BOOLEAN, true);
        useUp(player, hand, item);
        player.playSound(BLESS_SOUND, Sound.Emitter.self());
        player.sendMessage(Component.text("던전 축복을 받았어요. 다음에 던전에 들어가면 판 내부 강화 1개를 고르고 시작해요.",
                NamedTextColor.GOLD));
    }

    // ---- capture orb -----------------------------------------------------------------

    private static boolean isFilled(ItemStack orb) {
        return orb.getPersistentDataContainer().has(CAPTURED_ENTITY);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getHand());
        if (!CustomItem.CAPTURE_ORB.is(item)) {
            return;
        }
        event.setCancelled(true);
        markHandled(player);
        if (Bound.isOthers(item, player)) {
            return;
        }
        if (Dungeons.inDungeon(player)) {
            bar(player, "던전에서는 쓸 수 없어요.", NamedTextColor.RED);
            return;
        }
        if (isFilled(item)) {
            bar(player, "이미 동물이 담겨 있어요. 땅에 우클릭해서 풀어 주세요.", NamedTextColor.YELLOW);
            return;
        }
        String refusal = captureRefusal(player, event.getRightClicked());
        if (refusal != null) {
            bar(player, refusal, NamedTextColor.RED);
            return;
        }
        LivingEntity animal = (LivingEntity) event.getRightClicked();
        String snapshot = animal.createSnapshot().getAsString();
        String name = animal.customName() != null
                ? PlainTextComponentSerializer.plainText().serialize(animal.customName())
                : ANIMAL_NAMES.getOrDefault(animal.getType(), animal.getName());

        // One orb leaves the stack and becomes the filled one, which doesn't stack.
        ItemStack filled = item.clone();
        filled.setAmount(1);
        filled.editMeta(meta -> {
            meta.setMaxStackSize(1);
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(CAPTURED_ENTITY, PersistentDataType.STRING, snapshot);
            meta.getPersistentDataContainer().set(Keys.CAPTURED_NAME, PersistentDataType.STRING, name);
        });
        CustomItem.refreshLore(filled);
        Location at = animal.getLocation().add(0, animal.getHeight() / 2, 0);
        animal.remove();
        if (item.getAmount() <= 1) {
            player.getInventory().setItem(event.getHand(), filled);
        } else {
            item.subtract();
            player.getInventory().setItem(event.getHand(), item);
            store.give(player, filled);
        }
        at.getWorld().spawnParticle(Particle.POOF, at, 12, 0.3, 0.3, 0.3, 0.02);
        player.playSound(ORB_SOUND, Sound.Emitter.self());
        bar(player, name + josa(name, "을", "를") + " 구슬에 담았어요.", NamedTextColor.GREEN);
    }

    /** Why the orb can't take this entity, or null when it can. */
    private static @Nullable String captureRefusal(Player player, Entity entity) {
        if (!(entity instanceof LivingEntity) || entity instanceof Player) {
            return "담을 수 없는 대상이에요.";
        }
        if (entity instanceof AbstractVillager) {
            return "주민은 담을 수 없어요.";
        }
        if (entity instanceof Boss || entity instanceof Enemy) {
            return "보스와 적대 몹은 담을 수 없어요.";
        }
        boolean ownPet = false;
        if (entity instanceof Tameable tameable && tameable.getOwnerUniqueId() != null) {
            if (!tameable.getOwnerUniqueId().equals(player.getUniqueId())) {
                return "다른 사람의 펫은 담을 수 없어요.";
            }
            ownPet = true;
        }
        if (!ownPet) {
            if (!(entity instanceof Animals)) {
                return "내 펫이나 주인 없는 가축만 담을 수 있어요.";
            }
            String owner = entity.getPersistentDataContainer().get(Keys.ANIMAL_OWNER, PersistentDataType.STRING);
            if (owner != null && !owner.equals(player.getUniqueId().toString())) {
                return "다른 사람이 기르는 동물은 담을 수 없어요.";
            }
        }
        if (!entity.getPassengers().isEmpty() || entity.isInsideVehicle()) {
            return "타고 있거나 태운 동물은 담을 수 없어요.";
        }
        if (entity instanceof LivingEntity living && living.isLeashed()) {
            return "끈을 먼저 풀어 주세요.";
        }
        if (entity instanceof ChestedHorse chested && chested.isCarryingChest()) {
            ItemStack saddle = ((AbstractHorse) chested).getInventory().getSaddle();
            for (ItemStack carried : chested.getInventory().getContents()) {
                if (carried != null && !carried.isEmpty() && !carried.equals(saddle)) {
                    return "상자를 먼저 비워 주세요.";
                }
            }
        }
        return null;
    }

    private void release(Player player, EquipmentSlot hand, ItemStack orb, Block where) {
        if (Dungeons.inDungeon(player)) {
            bar(player, "던전에서는 쓸 수 없어요.", NamedTextColor.RED);
            return;
        }
        if (!where.isPassable()) {
            bar(player, "풀어 줄 자리가 막혀 있어요.", NamedTextColor.RED);
            return;
        }
        String snapshot = orb.getPersistentDataContainer().get(CAPTURED_ENTITY, PersistentDataType.STRING);
        Entity entity;
        try {
            entity = Bukkit.getEntityFactory().createEntitySnapshot(snapshot).createEntity(where.getLocation().add(0.5, 0, 0.5));
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Capture orb of " + player.getName() + " holds an unreadable entity: " + e.getMessage());
            bar(player, "구슬 속 동물을 읽을 수 없어요. 관리자에게 알려 주세요.", NamedTextColor.RED);
            return;
        }
        entity.getPersistentDataContainer().set(Keys.CAPTURED, PersistentDataType.BOOLEAN, true);
        // The filled orb is always used up, in creative mode too: its animal is out.
        orb.subtract();
        player.getInventory().setItem(hand, orb.isEmpty() ? null : orb);
        Location at = entity.getLocation().add(0, 0.5, 0);
        at.getWorld().spawnParticle(Particle.POOF, at, 12, 0.3, 0.3, 0.3, 0.02);
        player.playSound(ORB_SOUND, Sound.Emitter.self());
    }

    /** Whoever breeds, leashes or names an animal first is recorded as the one keeping it. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player player) {
            claimAnimal(event.getEntity(), player);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onLeash(PlayerLeashEntityEvent event) {
        claimAnimal(event.getEntity(), event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onNameTag(PlayerInteractEntityEvent event) {
        ItemStack item = event.getPlayer().getInventory().getItem(event.getHand());
        if (item.getType() == Material.NAME_TAG && item.hasItemMeta() && item.getItemMeta().hasCustomName()) {
            claimAnimal(event.getRightClicked(), event.getPlayer());
        }
    }

    private static void claimAnimal(Entity entity, Player player) {
        if (entity instanceof Animals && !entity.getPersistentDataContainer().has(Keys.ANIMAL_OWNER)) {
            entity.getPersistentDataContainer().set(Keys.ANIMAL_OWNER, PersistentDataType.STRING,
                    player.getUniqueId().toString());
        }
    }

    // ---- footstep scroll -------------------------------------------------------------

    private void footstep(Player player, EquipmentSlot hand, ItemStack item) {
        if (Dungeons.inDungeon(player)) {
            bar(player, "던전에서는 쓸 수 없어요.", NamedTextColor.RED);
            return;
        }
        String value = player.getPersistentDataContainer().get(Keys.LAST_DEATH, PersistentDataType.STRING);
        String[] parts = value == null ? new String[0] : value.split(";");
        if (parts.length != 5) {
            bar(player, "기록된 마지막 발자국이 없어요.", NamedTextColor.YELLOW);
            return;
        }
        Location death;
        long diedAt;
        try {
            World world = Bukkit.getWorld(UUID.fromString(parts[0]));
            diedAt = Long.parseLong(parts[4]);
            death = world == null ? null : new Location(world, Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2]), Double.parseDouble(parts[3]));
        } catch (IllegalArgumentException e) {
            death = null;
            diedAt = 0;
        }
        if (death == null || Dungeons.isDungeonWorld(death.getWorld())) {
            bar(player, "죽은 자리가 있던 월드를 찾을 수 없어요.", NamedTextColor.RED);
            return;
        }
        if (System.currentTimeMillis() - diedAt > FOOTSTEP_WINDOW_MILLIS) {
            bar(player, "죽은 뒤 10분이 지나서 쓸 수 없어요.", NamedTextColor.YELLOW);
            return;
        }
        Location safe = safeSpot(death);
        if (safe == null) {
            bar(player, "죽은 자리 근처에 안전한 곳이 없어서 이동하지 않았어요. 두루마리는 그대로예요.", NamedTextColor.RED);
            return;
        }
        safe.setYaw(player.getLocation().getYaw());
        safe.setPitch(player.getLocation().getPitch());
        // Used up now, so a second click during the teleport can't use the same scroll; given back if it fails.
        ItemStack refund = item.asOne();
        useUp(player, hand, item);
        boolean creative = player.getGameMode() == GameMode.CREATIVE;
        player.teleportAsync(safe).thenAccept(arrived -> {
            if (!arrived) {
                if (!creative) {
                    store.give(player, refund);
                }
                bar(player, "이동하지 못했어요. 두루마리를 돌려드렸어요.", NamedTextColor.RED);
                return;
            }
            protectedUntil.put(player.getUniqueId(), Bukkit.getCurrentTick() + ARRIVAL_PROTECTION_TICKS);
            player.setFallDistance(0);
            player.playSound(TELEPORT_SOUND, Sound.Emitter.self());
            bar(player, "마지막 발자국으로 이동했어요. 3초 동안 무적이에요.", NamedTextColor.GREEN);
        });
    }

    /** The death spot itself if one can stand there, otherwise the nearest standable block around it, or null. */
    private static @Nullable Location safeSpot(Location death) {
        World world = death.getWorld();
        int baseY = Math.clamp(death.getBlockY(), world.getMinHeight() + 1, world.getMaxHeight() - 2);
        Block origin = world.getBlockAt(death.getBlockX(), baseY, death.getBlockZ());
        Block best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                for (int y = -8; y <= 8; y++) {
                    int distance = x * x + z * z + y * y;
                    if (distance >= bestDistance || baseY + y <= world.getMinHeight() || baseY + y >= world.getMaxHeight() - 1) {
                        continue;
                    }
                    Block feet = origin.getRelative(x, y, z);
                    if (standable(feet)) {
                        best = feet;
                        bestDistance = distance;
                    }
                }
            }
        }
        return best == null ? null : best.getLocation().add(0.5, 0, 0.5);
    }

    private static boolean standable(Block feet) {
        Block head = feet.getRelative(BlockFace.UP);
        Block ground = feet.getRelative(BlockFace.DOWN);
        return feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()
                && feet.getType() != Material.FIRE && feet.getType() != Material.POWDER_SNOW
                && ground.isSolid() && ground.getType() != Material.MAGMA_BLOCK && ground.getType() != Material.CACTUS
                && ground.getType() != Material.CAMPFIRE && ground.getType() != Material.SOUL_CAMPFIRE;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        Integer until = protectedUntil.get(player.getUniqueId());
        if (until == null) {
            return;
        }
        if (Bukkit.getCurrentTick() < until) {
            event.setCancelled(true);
        } else {
            protectedUntil.remove(player.getUniqueId());
        }
    }

    // ---- flatten scroll --------------------------------------------------------------

    private void flatten(Player player, EquipmentSlot hand, ItemStack item) {
        if (Dungeons.inDungeon(player)) {
            bar(player, "던전에서는 쓸 수 없어요.", NamedTextColor.RED);
            return;
        }
        int now = Bukkit.getCurrentTick();
        Preview preview = previews.get(player.getUniqueId());
        boolean armed = preview != null && now - preview.tick <= FLATTEN_CONFIRM_TICKS
                && preview.center.getWorld().equals(player.getWorld())
                && preview.center.distanceSquared(player.getLocation().getBlock().getLocation()) <= 9;
        if (armed && now == preview.tick) {
            return;
        }
        if (!armed || !player.isSneaking()) {
            Location center = player.getLocation().getBlock().getLocation();
            previews.put(player.getUniqueId(), new Preview(center, now));
            showOutline(player, center, now);
            bar(player, "범위를 확인하세요. 5초 안에 웅크린 채 다시 우클릭하면 평탄화해요.", NamedTextColor.YELLOW);
            return;
        }
        previews.remove(player.getUniqueId());
        useUp(player, hand, item);
        player.playSound(BLESS_SOUND, Sound.Emitter.self());
        bar(player, "평탄화를 시작해요.", NamedTextColor.GREEN);
        new FlattenJob(player, preview.center.getBlock()).runTaskTimer(plugin, 1L, 1L);
    }

    /** Draws the 21×21 square at feet height for the player alone, for as long as the preview is the current one. */
    private void showOutline(Player player, Location center, int tick) {
        new BukkitRunnable() {
            int runs = 0;

            @Override
            public void run() {
                Preview current = previews.get(player.getUniqueId());
                if (!player.isOnline() || current == null || current.tick != tick || runs++ >= FLATTEN_CONFIRM_TICKS / 10) {
                    cancel();
                    return;
                }
                double min = -FLATTEN_RADIUS;
                double max = FLATTEN_RADIUS + 1;
                for (double d = min; d <= max; d += 0.5) {
                    for (double[] p : new double[][]{{d, min}, {d, max}, {min, d}, {max, d}}) {
                        player.spawnParticle(Particle.END_ROD, center.getX() + p[0], center.getY() + 0.2,
                                center.getZ() + p[1], 1, 0, 0, 0, 0);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }

    private static boolean isTerrain(Block block) {
        Material type = block.getType();
        return (Tag.BASE_STONE_OVERWORLD.isTagged(type) || Tag.BASE_STONE_NETHER.isTagged(type) || Tag.DIRT.isTagged(type)
                || Tag.SAND.isTagged(type) || Tag.BADLANDS_TERRACOTTA.isTagged(type) || TERRAIN_EXTRA.contains(type))
                && !(block.getState(false) instanceof TileState);
    }

    /** Loose plants and snow layers standing on the ground: removed with it, without drops. */
    private static boolean isGroundCover(Block block) {
        return !block.isEmpty() && !block.isLiquid() && block.isReplaceable();
    }

    /**
     * Levels the square around {@code center} to the height of the player's feet: first cuts the terrain from
     * feet height up to 10 above, column by column, then fills the holes down to 10 below with as many of the
     * cut blocks as there are, and drops the rest of the cut blocks as items at the center.
     */
    private final class FlattenJob extends BukkitRunnable {
        private final Player player;
        private final Block center;
        private final List<int[]> columns = new ArrayList<>();
        /** Cut blocks not used for filling yet. */
        private final Map<Material, Integer> cut = new EnumMap<>(Material.class);
        private int index = 0;
        private boolean filling = false;

        FlattenJob(Player player, Block center) {
            this.player = player;
            this.center = center;
            for (int x = -FLATTEN_RADIUS; x <= FLATTEN_RADIUS; x++) {
                for (int z = -FLATTEN_RADIUS; z <= FLATTEN_RADIUS; z++) {
                    columns.add(new int[]{x, z});
                }
            }
            // Nearest first, so when the cut blocks run out the holes left are the far ones.
            columns.sort(Comparator.comparingInt(c -> c[0] * c[0] + c[1] * c[1]));
        }

        @Override
        public void run() {
            World world = center.getWorld();
            for (int i = 0; i < FLATTEN_COLUMNS_PER_TICK && index < columns.size(); i++, index++) {
                int[] column = columns.get(index);
                if (filling) {
                    fill(center.getRelative(column[0], 0, column[1]), world);
                } else {
                    cut(center.getRelative(column[0], 0, column[1]), world);
                }
            }
            if (index < columns.size()) {
                return;
            }
            if (!filling) {
                filling = true;
                index = 0;
                return;
            }
            cancel();
            Location at = center.getLocation().add(0.5, 0.5, 0.5);
            cut.forEach((type, amount) -> {
                Material drop = CUT_DROPS.getOrDefault(type, type);
                if (!drop.isItem()) {
                    return;
                }
                for (int left = amount; left > 0; left -= 64) {
                    world.dropItem(at, new ItemStack(drop, Math.min(left, 64)));
                }
            });
            if (player.isOnline()) {
                bar(player, "평탄화가 끝났어요.", NamedTextColor.GREEN);
            }
        }

        private void cut(Block feet, World world) {
            for (int y = FLATTEN_RADIUS; y >= 0; y--) {
                if (feet.getY() + y >= world.getMaxHeight()) {
                    continue;
                }
                Block block = feet.getRelative(0, y, 0);
                if (isTerrain(block)) {
                    cut.merge(block.getType(), 1, Integer::sum);
                    block.setType(Material.AIR);
                } else if (isGroundCover(block) && (y == 0 || isTerrain(block.getRelative(BlockFace.DOWN))
                        || block.getRelative(BlockFace.DOWN).isEmpty())) {
                    block.setType(Material.AIR);
                }
            }
        }

        private void fill(Block feet, World world) {
            // Find how deep the hole under the feet level goes, then fill it from the bottom up.
            int depth = 0;
            while (depth < FLATTEN_RADIUS && feet.getY() - depth - 1 >= world.getMinHeight()) {
                Block block = feet.getRelative(0, -depth - 1, 0);
                if (!block.isEmpty() && !block.isReplaceable()) {
                    break;
                }
                depth++;
            }
            for (int y = depth; y >= 1; y--) {
                Material type = takeFill(y == 1);
                if (type == null) {
                    return;
                }
                feet.getRelative(0, -y, 0).setType(type);
            }
        }

        /** One cut block to fill with, the most plentiful kind first; grass and the like only go on top. */
        private @Nullable Material takeFill(boolean top) {
            Material most = null;
            for (Map.Entry<Material, Integer> entry : cut.entrySet()) {
                if (most == null || entry.getValue() > cut.get(most)) {
                    most = entry.getKey();
                }
            }
            if (most == null) {
                return null;
            }
            cut.computeIfPresent(most, (type, amount) -> amount <= 1 ? null : amount - 1);
            return !top && CUT_DROPS.get(most) == Material.DIRT ? Material.DIRT : most;
        }
    }

    // ---- housekeeping ----------------------------------------------------------------

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        handledTick.remove(id);
        previews.remove(id);
        protectedUntil.remove(id);
    }

    private static void bar(Player player, String text, NamedTextColor color) {
        player.sendActionBar(Component.text(text, color));
    }

    /** Picks 을/를 (or any such pair) by whether the word ends in a final consonant. */
    private static String josa(String word, String withFinal, String withoutFinal) {
        if (word.isEmpty()) {
            return withFinal + "(" + withoutFinal + ")";
        }
        char last = word.charAt(word.length() - 1);
        if (last >= '가' && last <= '힣') {
            return (last - '가') % 28 == 0 ? withoutFinal : withFinal;
        }
        return withFinal + "(" + withoutFinal + ")";
    }

    private static Sound sound(String key, float volume, float pitch) {
        return Sound.sound(Key.key(key), Sound.Source.PLAYER, volume, pitch);
    }
}
