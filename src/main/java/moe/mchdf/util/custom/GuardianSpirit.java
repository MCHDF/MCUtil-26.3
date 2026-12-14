package moe.mchdf.util.custom;

import moe.mchdf.util.dungeon.Dungeons;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Wither;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The guardian spirit: a glowing orb that circles its owner and shoots a laser at hostile mobs that are after
 * them. One per player, summoned and sent away by right-clicking the item.
 *
 * The orb is an {@link ItemDisplay} moved every 4 ticks (the client smooths it over those 4 ticks); it is not a
 * passenger, so it never gets in the way of teleports. It only ever damages the one mob it picked. Its displays
 * are not saved with the world and carry a tag, so one left behind by a crash is removed when its chunk loads.
 */
public final class GuardianSpirit implements Listener {

    private static final NamespacedKey ORB_TAG = new NamespacedKey("mcutil", "guardian_orb");

    private static final int STEP_TICKS = 4;
    /** A target is picked and one laser shot every 2 seconds. */
    private static final int SHOT_TICKS = 40;
    private static final double RANGE = 10;
    private static final double DAMAGE = 5;
    private static final int REST_AFTER_TICKS = 60 * 20;
    private static final int PROVOKED_TICKS = 5 * 20;
    private static final int KILL_WINDOW_TICKS = 10 * 60 * 20;
    private static final int KILL_LIMIT = 30;
    private static final double ORBIT_RADIUS = 1.2;
    private static final int BEAM_TICKS = 4;
    private static final float BEAM_WIDTH = 0.06f;

    private static final Sound SUMMON_SOUND = Sound.sound(Key.key("block.beacon.activate"), Sound.Source.PLAYER, 0.7f, 1.6f);
    private static final Sound DISMISS_SOUND = Sound.sound(Key.key("block.beacon.deactivate"), Sound.Source.PLAYER, 0.7f, 1.6f);
    private static final Sound LASER_SOUND = Sound.sound(Key.key("entity.guardian.attack"), Sound.Source.PLAYER, 0.5f, 1.8f);

    private static @Nullable GuardianSpirit instance;

    /** One summoned spirit. */
    private static final class Spirit {
        ItemDisplay orb;
        double angle;
        int lastActive;
        int lastToggle;
        Location lastSeen;
        boolean resting;
        /** Ticks at which this spirit killed a mob, oldest first. */
        final ArrayDeque<Integer> kills = new ArrayDeque<>();
    }

    private final Plugin plugin;
    private final Map<UUID, Spirit> spirits = new HashMap<>();
    /** Piglins, zombified piglins and endermen that hit a player, with the tick: they are fair game for 5 s. */
    private final Map<UUID, Map<UUID, Integer>> provoked = new HashMap<>();
    /** The last tick a right-click toggled, per player, so one click that fires twice toggles once. */
    private final Map<UUID, Integer> lastToggle = new HashMap<>();
    private int steps;

    public GuardianSpirit(Plugin plugin) {
        this.plugin = plugin;
        instance = this;
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, STEP_TICKS, STEP_TICKS);
    }

    /** Removes every orb (plugin shutdown). */
    public void shutdown() {
        spirits.values().forEach(spirit -> spirit.orb.remove());
        spirits.clear();
        instance = null;
    }

    /** Sends the player's spirit away if it is out, without a message (the item was taken apart). */
    public static void dismiss(Player player) {
        if (instance != null) {
            instance.remove(player.getUniqueId());
        }
    }

    private void remove(UUID owner) {
        Spirit spirit = spirits.remove(owner);
        if (spirit != null) {
            spirit.orb.remove();
        }
        provoked.remove(owner);
    }

    // ---- summoning --------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if ((event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
                || event.getHand() == null) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getHand());
        if (!CustomItem.GUARDIAN_SPIRIT.is(item)) {
            return;
        }
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        // Cancelled always: it is an end crystal, which would otherwise be placed on obsidian.
        event.setCancelled(true);
        if (denied || Bound.isOthers(item, player)) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        Integer last = lastToggle.put(player.getUniqueId(), now);
        if (last != null && now - last < 10) {
            return;
        }
        if (spirits.containsKey(player.getUniqueId())) {
            remove(player.getUniqueId());
            player.playSound(DISMISS_SOUND, Sound.Emitter.self());
            player.sendActionBar(Component.text("수호 정령을 돌려보냈어요.", NamedTextColor.GRAY));
            return;
        }
        if (Dungeons.inDungeon(player)) {
            player.sendActionBar(Component.text("던전에서는 수호 정령을 부를 수 없어요.", NamedTextColor.RED));
            return;
        }
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        Spirit spirit = new Spirit();
        spirit.lastActive = now;
        spirit.lastSeen = player.getLocation();
        spirit.orb = spawnOrb(orbit(player, spirit));
        spirits.put(player.getUniqueId(), spirit);
        player.playSound(SUMMON_SOUND, Sound.Emitter.self());
        player.sendActionBar(Component.text("수호 정령을 불러냈어요.", NamedTextColor.LIGHT_PURPLE));
    }

    private ItemDisplay spawnOrb(Location at) {
        return at.getWorld().spawn(at, ItemDisplay.class, orb -> {
            orb.setItemStack(new ItemStack(Material.END_CRYSTAL));
            orb.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.45f),
                    new Quaternionf()));
            orb.setBillboard(Display.Billboard.CENTER);
            orb.setBrightness(new Display.Brightness(15, 15));
            orb.setGlowing(true);
            orb.setGlowColorOverride(Color.fromRGB(0xFF7A7A));
            orb.setTeleportDuration(STEP_TICKS);
            orb.setPersistent(false);
            orb.getPersistentDataContainer().set(ORB_TAG, PersistentDataType.BOOLEAN, true);
        });
    }

    /** Where the orb should be now: on a circle at head height, or low by the feet while resting. */
    private static Location orbit(Player owner, Spirit spirit) {
        return owner.getLocation().add(Math.cos(spirit.angle) * ORBIT_RADIUS, spirit.resting ? 0.5 : 1.7,
                Math.sin(spirit.angle) * ORBIT_RADIUS);
    }

    // ---- every 4 ticks ----------------------------------------------------------------

    private void step() {
        steps++;
        int now = Bukkit.getCurrentTick();
        boolean shotStep = steps % (SHOT_TICKS / STEP_TICKS) == 0;
        for (UUID id : List.copyOf(spirits.keySet())) {
            Spirit spirit = spirits.get(id);
            Player owner = Bukkit.getPlayer(id);
            if (owner == null || owner.isDead() || Dungeons.inDungeon(owner)
                    || owner.getGameMode() == GameMode.SPECTATOR || (shotStep && !carries(owner))) {
                remove(id);
                if (owner != null && owner.isOnline()) {
                    owner.sendActionBar(Component.text("수호 정령이 돌아갔어요.", NamedTextColor.GRAY));
                }
                continue;
            }
            Location here = owner.getLocation();
            if (here.getWorld() != spirit.lastSeen.getWorld() || here.distanceSquared(spirit.lastSeen) > 0.01) {
                spirit.lastActive = now;
            }
            spirit.lastSeen = here;
            setResting(spirit, now - spirit.lastActive >= REST_AFTER_TICKS);

            spirit.angle += spirit.resting ? 0.12 : 0.4;
            Location target = orbit(owner, spirit);
            if (!spirit.orb.isValid() || spirit.orb.getWorld() != target.getWorld()
                    || spirit.orb.getLocation().distanceSquared(target) > 32 * 32) {
                // Lost to a world change, a long teleport or an unloaded chunk: a fresh orb at the owner.
                spirit.orb.remove();
                spirit.orb = spawnOrb(target);
                applyResting(spirit);
            } else {
                spirit.orb.teleport(target);
            }
            if (shotStep && !spirit.resting) {
                shoot(owner, spirit, now);
            }
        }
    }

    private static boolean carries(Player owner) {
        for (ItemStack item : owner.getInventory().getContents()) {
            if (CustomItem.GUARDIAN_SPIRIT.is(item) && !Bound.isOthers(item, owner)) {
                return true;
            }
        }
        return false;
    }

    private static void setResting(Spirit spirit, boolean resting) {
        if (spirit.resting != resting) {
            spirit.resting = resting;
            applyResting(spirit);
        }
    }

    /** A resting orb is dim and doesn't glow. */
    private static void applyResting(Spirit spirit) {
        spirit.orb.setGlowing(!spirit.resting);
        spirit.orb.setBrightness(spirit.resting ? new Display.Brightness(3, 3) : new Display.Brightness(15, 15));
    }

    // ---- shooting ---------------------------------------------------------------------

    private void shoot(Player owner, Spirit spirit, int now) {
        while (!spirit.kills.isEmpty() && now - spirit.kills.peekFirst() > KILL_WINDOW_TICKS) {
            spirit.kills.pollFirst();
        }
        if (spirit.kills.size() >= KILL_LIMIT) {
            return;
        }
        Location from = spirit.orb.getLocation();
        Mob target = null;
        double nearest = RANGE * RANGE;
        for (Entity entity : owner.getNearbyEntities(RANGE, RANGE, RANGE)) {
            if (!(entity instanceof Mob mob) || !isFairGame(mob, owner, now)) {
                continue;
            }
            Location aim = aimPoint(mob);
            double distance = aim.distanceSquared(from);
            if (distance < nearest && clearLine(from, aim)) {
                nearest = distance;
                target = mob;
            }
        }
        if (target == null) {
            return;
        }
        Location aim = aimPoint(target);
        showBeam(from, aim);
        from.getWorld().playSound(LASER_SOUND, from.getX(), from.getY(), from.getZ());
        aim.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, aim, 6, 0.15, 0.15, 0.15, 0.02);
        // The orb is the direct cause, so the owner's weapon (Looting, Fire Aspect) plays no part; the owner is
        // the causing entity, so the kill and its experience are theirs.
        target.damage(DAMAGE, DamageSource.builder(DamageType.INDIRECT_MAGIC)
                .withDirectEntity(spirit.orb).withCausingEntity(owner).build());
    }

    private static Location aimPoint(Mob mob) {
        return mob.getLocation().add(0, mob.getHeight() * 0.6, 0);
    }

    /** A hostile mob that is after the owner and is none of the kinds the spirit leaves alone. */
    private boolean isFairGame(Mob mob, Player owner, int now) {
        if (!(mob instanceof Enemy) || mob.isDead() || !mob.isValid() || !owner.equals(mob.getTarget())) {
            return false;
        }
        if (mob instanceof Wither || mob instanceof EnderDragon || mob instanceof Warden || mob instanceof ElderGuardian
                || mob instanceof ZombieVillager || mob.customName() != null
                || mob.getPersistentDataContainer().has(Keys.CAPTURED)
                || (mob instanceof Tameable tameable && tameable.isTamed())) {
            return false;
        }
        if (mob instanceof Piglin || mob instanceof PigZombie || mob instanceof Enderman) {
            Integer hit = provoked.getOrDefault(owner.getUniqueId(), Map.of()).get(mob.getUniqueId());
            return hit != null && now - hit <= PROVOKED_TICKS;
        }
        return true;
    }

    private static boolean clearLine(Location from, Location to) {
        Vector direction = to.toVector().subtract(from.toVector());
        double length = direction.length();
        return length < 0.01 || from.getWorld().rayTraceBlocks(from, direction, length, FluidCollisionMode.NEVER, true) == null;
    }

    /** A thin block stretched from the orb to the target for a fifth of a second. */
    private void showBeam(Location from, Location to) {
        Vector direction = to.toVector().subtract(from.toVector());
        float length = (float) direction.length();
        if (length < 0.05f) {
            return;
        }
        // The display's own yaw and pitch point its +Z axis along the beam.
        Location origin = from.clone().setDirection(direction);
        BlockDisplay beam = from.getWorld().spawn(origin, BlockDisplay.class, display -> {
            display.setBlock(Material.RED_STAINED_GLASS.createBlockData());
            display.setTransformation(new Transformation(new Vector3f(-BEAM_WIDTH / 2, -BEAM_WIDTH / 2, 0),
                    new Quaternionf(), new Vector3f(BEAM_WIDTH, BEAM_WIDTH, length), new Quaternionf()));
            display.setBrightness(new Display.Brightness(15, 15));
            display.setPersistent(false);
            display.getPersistentDataContainer().set(ORB_TAG, PersistentDataType.BOOLEAN, true);
        });
        Bukkit.getScheduler().runTaskLater(plugin, beam::remove, BEAM_TICKS);
    }

    // ---- what the spirit watches ------------------------------------------------------

    /** The owner hitting something or being hit by a neutral mob. The orb's own damage has no player damager. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager() instanceof Projectile projectile
                && projectile.getShooter() instanceof Entity shooter ? shooter : event.getDamager();
        if (damager instanceof Player player) {
            Spirit spirit = spirits.get(player.getUniqueId());
            if (spirit != null) {
                spirit.lastActive = Bukkit.getCurrentTick();
            }
        }
        if (event.getEntity() instanceof Player victim && spirits.containsKey(victim.getUniqueId())
                && (damager instanceof Piglin || damager instanceof PigZombie || damager instanceof Enderman)) {
            provoked.computeIfAbsent(victim.getUniqueId(), id -> new HashMap<>())
                    .put(damager.getUniqueId(), Bukkit.getCurrentTick());
        }
    }

    /** A mob that stops targeting the owner (or dies) is forgotten, so the provoked list doesn't grow. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() == null) {
            provoked.values().forEach(mobs -> mobs.remove(event.getEntity().getUniqueId()));
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent event) {
        Spirit spirit = spirits.get(event.getPlayer().getUniqueId());
        if (spirit != null) {
            spirit.lastActive = Bukkit.getCurrentTick();
        }
    }

    /** Counts the spirit's kills toward its limit of 30 per 10 minutes. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onMobDeath(EntityDeathEvent event) {
        provoked.values().forEach(mobs -> mobs.remove(event.getEntity().getUniqueId()));
        DamageSource source = event.getDamageSource();
        if (source.getDirectEntity() == null || !source.getDirectEntity().getPersistentDataContainer().has(ORB_TAG)
                || !(source.getCausingEntity() instanceof Player owner)) {
            return;
        }
        Spirit spirit = spirits.get(owner.getUniqueId());
        if (spirit != null) {
            spirit.kills.addLast(Bukkit.getCurrentTick());
            if (spirit.kills.size() == KILL_LIMIT) {
                owner.sendActionBar(Component.text("수호 정령이 지쳤어요. 잠시 뒤에 다시 쏴요. (10분에 30마리)", NamedTextColor.YELLOW));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        remove(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        remove(event.getPlayer().getUniqueId());
        lastToggle.remove(event.getPlayer().getUniqueId());
    }

    /** An orb or beam that outlived its spirit (a crash) is removed when its chunk loads. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Display && entity.getPersistentDataContainer().has(ORB_TAG)
                    && spirits.values().stream().noneMatch(spirit -> spirit.orb.equals(entity))) {
                entity.remove();
            }
        }
    }
}
