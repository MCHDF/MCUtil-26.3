package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Stray;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 서리 사냥꾼 (middle zone): a stray that snipes along a blue line (the line stops following 0.4 s before
 * the shot; the arrow hits hard and slows), turns patches of the floor into slippery blue ice for 20
 * seconds and looses two quick arrows at anyone who comes close. From 66%: a blizzard in which standing
 * still for three seconds starts to freeze, and two strays. From 33%: three snipes in a row and more, wider
 * ice. Awakened: a snipe leaves a patch of ice spikes where it lands.
 */
final class BossFrostHunter extends BossFight {

    private static final double SCALE = 1.3;
    private static final double SNIPE_RANGE = 24;
    private static final double SNIPE_SPEED = 3;
    private static final double SNIPE_DAMAGE = 1.5;
    private static final int SNIPE_SLOW_TICKS = 60;
    private static final double SPIKE_RADIUS = 2;
    private static final int SPIKE_TICKS = 60;
    private static final double SPIKE_DAMAGE = 0.5;
    private static final int ICE_TICKS = 400;
    private static final double QUICK_TRIGGER = 4;
    private static final double QUICK_SPEED = 2;
    private static final double QUICK_DAMAGE = 0.7;
    private static final int BLIZZARD_TICKS = 200;
    /** Standing still this long in the blizzard starts the freezing. */
    private static final int STILL_TICKS = 60;
    private static final double STILL_DISTANCE = 0.4;
    private static final double FREEZE_DAMAGE = 0.5;

    private Line line;
    private final List<Location> icePatches = new ArrayList<>();
    private boolean blizzard;

    BossFrostHunter(Spec spec) {
        super(spec);
        debris = Material.PACKED_ICE;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(Stray.class, at, stray -> {
            stray.setShouldBurnInDay(false);
            stray.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
            base(stray, Attribute.SCALE, SCALE);
            // It shoots only as its patterns say.
            stripGoals(stray);
        });
    }

    @Override
    void patterns() {
        pattern("snipe", "얼음 저격").weight(4).cooldown(80).glow(BossPattern.RANGED)
                .sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f)
                .repeats(() -> phase >= 3 ? 3 : 1)
                .repeatTelegraph(Math.max(16, telegraph * 2 / 3))
                .recover(14)
                .onStart(() -> {
                    clearLine();
                    line = new Line(body.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS, BossFx.BLUE, 0.4);
                    aim();
                })
                .onTelegraph(elapsed -> {
                    if (elapsed >= telegraphLength() - AIM_LOCK) {
                        line.lock();
                    } else {
                        aim();
                    }
                    Location from = line.from.clone().add(0, 1.2, 0);
                    BossFx.line(from, from.clone().add(line.direction.clone().multiply(line.length)), BossFx.BLUE, 0.7);
                })
                .onFire(this::snipe)
                .onCancel(this::clearLine);
        pattern("ice", "얼음 바닥").weight(2).cooldown(260).glow(BossPattern.RANGED)
                .sound(Sound.BLOCK_GLASS_PLACE, 0.5f)
                .onStart(this::markIce)
                .onFire(this::freezeFloor);
        pattern("quick", "속사").urgent().cooldown(60).telegraph(8).active(8).recover(10).glow(BossPattern.MELEE)
                .when(() -> near(QUICK_TRIGGER))
                .onActive(elapsed -> {
                    if (elapsed % 6 == 0) {
                        quickShot();
                    }
                    return true;
                });
        pattern("blizzard", "눈보라").fromPhase(2).weight(2).cooldown(360).big().glow(BossPattern.BIG)
                .sound(Sound.BLOCK_POWDER_SNOW_BREAK, 0.5f)
                .when(() -> !blizzard)
                .onFire(this::startBlizzard);
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            for (int i = 0; i < 2; i++) {
                summon(Stray.class, spotAwayFromPlayers(5, 2), "서리 궁수", 1, 0.5, stray -> {
                    stray.setShouldBurnInDay(false);
                    stray.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
                });
            }
        }
    }

    @Override
    void onIdle() {
        if (age % 10 == 0) {
            Player target = nearest();
            if (target != null) {
                keepRange(target, 6, 12);
            }
        }
    }

    // ---- 얼음 저격 ------------------------------------------------------------------------

    private void aim() {
        Location from = body.getLocation();
        Vector direction = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(direction);
        line.aim(from, direction, SNIPE_RANGE);
    }

    private void snipe() {
        Vector direction = line.direction.clone();
        Location from = line.from.clone().add(0, 1.2, 0).add(direction.clone().multiply(0.8));
        DisplayFx.beam(from, from.clone().add(direction.clone().multiply(line.length)), Material.LIGHT_BLUE_STAINED_GLASS, BossFx.BLUE, 0.15f, 2);
        clearLine();
        Arrow arrow = shootFrom(from, Arrow.class, direction.multiply(SNIPE_SPEED), "snipe", SNIPE_DAMAGE, shot -> {
            shot.setGravity(false);
            shot.setCritical(true);
        });
        later(40, () -> discard(arrow));
        world.playSound(from, Sound.ENTITY_SKELETON_SHOOT, 1.5f, 0.5f);
    }

    private void clearLine() {
        if (line != null) {
            line.remove();
            line = null;
        }
    }

    @Override
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
        if (kind.equals("snipe")) {
            if (event.getHitEntity() instanceof Player player && valid(player)) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, SNIPE_SLOW_TICKS, 1));
            }
            if (awakened) {
                Location at = onFloor(projectile.getLocation());
                world.playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 1.4f);
                DisplayFx.spikes(at, SPIKE_RADIUS, Material.PACKED_ICE, 7, 1.5f, 0.35f, SPIKE_TICKS - 8);
                hazard(at, SPIKE_RADIUS, SPIKE_TICKS, 20, player -> hurt(player, SPIKE_DAMAGE), spot -> {
                    BossFx.ring(spot, SPIKE_RADIUS, BossFx.BLUE);
                    world.spawnParticle(Particle.BLOCK, spot.clone().add(0, 0.4, 0), 10, SPIKE_RADIUS * 0.5, 0.3, SPIKE_RADIUS * 0.5, 0,
                            Material.PACKED_ICE.createBlockData());
                });
            }
        }
        if (event.getHitBlock() != null) {
            later(STEP, () -> discard(projectile));
        }
    }

    // ---- 얼음 바닥 ------------------------------------------------------------------------

    private double iceRadius() {
        return phase >= 3 ? 3 : 2;
    }

    private void markIce() {
        icePatches.clear();
        int count = phase >= 3 ? 5 : 3;
        List<Player> targets = targets();
        for (int i = 0; i < count; i++) {
            Location at = i < targets.size() ? onFloor(targets.get(i).getLocation()) : randomSpot(2);
            icePatches.add(at);
            circle(at, iceRadius(), telegraphLength(), Material.LIGHT_BLUE_STAINED_GLASS, BossFx.BLUE, false);
        }
    }

    /** Turns the marked floor into blue ice. The base puts the blocks back after 20 seconds or when the fight ends. */
    private void freezeFloor() {
        double radius = iceRadius();
        int floor = room.origin.getBlockY();
        for (Location patch : icePatches) {
            for (int x = (int) Math.floor(patch.getX() - radius); x <= patch.getX() + radius; x++) {
                for (int z = (int) Math.floor(patch.getZ() - radius); z <= patch.getZ() + radius; z++) {
                    Location middle = new Location(world, x + 0.5, floor, z + 0.5);
                    if (!inside(middle, 0) || flatDistance(middle, patch) > radius) {
                        continue;
                    }
                    Block block = world.getBlockAt(x, floor, z);
                    if (block.getType().isSolid() && block.getRelative(0, 1, 0).isPassable()) {
                        tempBlock(block, Material.BLUE_ICE, ICE_TICKS);
                    }
                }
            }
            world.spawnParticle(Particle.SNOWFLAKE, patch.clone().add(0, 0.3, 0), 30, radius * 0.5, 0.1, radius * 0.5, 0.02);
            DisplayFx.burst(patch.clone().add(0, 0.4, 0), Material.SNOWBALL, 6, radius, 0.7f);
            DisplayFx.shockwave(patch, radius, Material.LIGHT_BLUE_STAINED_GLASS, BossFx.BLUE);
        }
        icePatches.clear();
    }

    // ---- 속사 ----------------------------------------------------------------------------

    private void quickShot() {
        Player target = nearest();
        if (target == null) {
            return;
        }
        Location from = onFloor(body.getLocation()).add(0, 1.2, 0);
        Vector direction = flatDirection(from, target.getLocation());
        face(direction);
        Arrow arrow = shootFrom(from.add(direction.clone().multiply(0.8)), Arrow.class, direction.multiply(QUICK_SPEED), "quick",
                QUICK_DAMAGE, shot -> shot.setGravity(false));
        later(40, () -> discard(arrow));
        world.playSound(from, Sound.ENTITY_ARROW_SHOOT, 1.2f, 1.3f);
    }

    // ---- 눈보라 ---------------------------------------------------------------------------

    private void startBlizzard() {
        blizzard = true;
        Map<UUID, Location> lastSpot = new HashMap<>();
        Map<UUID, Integer> still = new HashMap<>();
        every(elapsed -> {
            if (elapsed >= BLIZZARD_TICKS) {
                blizzard = false;
                return false;
            }
            world.spawnParticle(Particle.SNOWFLAKE, center().add(0, 3, 0), 60, 9, 2.5, 9, 0.03);
            if (elapsed % 10 != 0) {
                return true;
            }
            for (Player player : targets()) {
                UUID id = player.getUniqueId();
                Location now = player.getLocation();
                Location before = lastSpot.put(id, now);
                boolean moved = before == null || before.getWorld() != now.getWorld() || before.distance(now) > STILL_DISTANCE;
                int waited = moved ? 0 : still.getOrDefault(id, 0) + 10;
                still.put(id, waited);
                if (waited >= STILL_TICKS) {
                    player.setFreezeTicks(player.getMaxFreezeTicks());
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 1));
                    player.sendActionBar(Component.text("움직여야 해요!", NamedTextColor.AQUA));
                    if (waited % 20 == 0) {
                        hurt(player, FREEZE_DAMAGE);
                        world.playSound(now, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 1f);
                    }
                } else if (waited >= STILL_TICKS - 20) {
                    player.sendActionBar(Component.text("몸이 얼어붙고 있어요", NamedTextColor.AQUA));
                }
            }
            return true;
        });
    }

    @Override
    void onEnd() {
        blizzard = false;
    }
}
