package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.WitherSkull;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 검은 성의 기사 (abyss): a wither skeleton with a netherite sword that walks up and hits as its kind does.
 * It strikes three times at the fan in front of it, spins once around itself and throws two wither skulls
 * at marked spots; all of it withers. From 75% two smaller wither skeletons join. From 50% the black wall:
 * one half of the room is marked and then withers whoever stands in it, then the other half. From 25% three
 * shadow dashes in a row, each along a line where afterimages of its sword hang first. Awakened: the path
 * of a shadow dash stays withering for three seconds.
 */
final class BossBlackKnight extends BossFight {

    private static final double SCALE = 1.4;
    private static final double MELEE_DAMAGE = 1.0;
    private static final int WITHER_TICKS = 80;
    private static final int TRIPLE_SWINGS = 3;
    private static final int TRIPLE_GAP = 10;
    private static final double TRIPLE_RADIUS = 4;
    private static final double TRIPLE_HALF_ANGLE = Math.toRadians(45);
    private static final double TRIPLE_DAMAGE = 0.8;
    private static final double TRIPLE_LUNGE = 0.55;
    private static final double SPIN_RADIUS = 3;
    private static final double SPIN_DAMAGE = 1.2;
    private static final int SKULL_COUNT = 2;
    private static final int SKULL_GAP = 8;
    private static final double SKULL_RADIUS = 2.2;
    private static final double SKULL_DAMAGE = 1.0;
    private static final double SKULL_SPREAD = 3;
    /** The skull itself is only seen: it leaves this long before its spot fires, at this speed. */
    private static final int SKULL_LEAD = 10;
    private static final double SKULL_SPEED = 1.0;
    private static final double HELPER_SCALE = 0.9;
    private static final double HELPER_DAMAGE = 0.5;
    /** The black wall: time to leave the marked half, and how long it then withers. */
    private static final int WALL_WARNING = 40;
    private static final int WALL_TICKS = 60;
    private static final double WALL_DAMAGE = 0.5;
    private static final int SHADOW_DASHES = 3;
    private static final double SHADOW_SPEED = 1.3;
    private static final int SHADOW_TICKS = 20;
    private static final double SHADOW_DAMAGE = 1.5;
    private static final double SHADOW_WIDTH = 1.8;
    private static final double SHADOW_RANGE = 22;
    private static final int SHADOW_IMAGES = 4;
    private static final int TRAIL_TICKS = 60;
    private static final double TRAIL_RADIUS = 1.5;
    private static final double TRAIL_DAMAGE = 0.5;
    private static final Color SHADOW = Color.fromRGB(0x30, 0x20, 0x40);

    private Line line;
    private final List<ItemDisplay> images = new ArrayList<>();
    private Location dashFrom;
    /** The black wall: whether the room is split across X, which half is marked, and whether a new use begins. */
    private boolean wallAcrossX;
    private boolean wallLow;
    private boolean wallFresh;

    BossBlackKnight(Spec spec) {
        super(spec);
        debris = Material.BLACKSTONE;
        blade = Material.GRAY_STAINED_GLASS;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(WitherSkeleton.class, at, knight -> {
            knight.setShouldBurnInDay(false);
            knight.getEquipment().setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
            base(knight, Attribute.SCALE, SCALE);
            vanillaDamage(knight, MELEE_DAMAGE);
        });
    }

    @Override
    void patterns() {
        pattern("triple", "3연격").weight(4).cooldown(80).glow(BossPattern.MELEE)
                .sound(Sound.ITEM_TRIDENT_RIPTIDE_1, 0.6f)
                .when(() -> near(TRIPLE_RADIUS + 2))
                .active(comboTicks(TRIPLE_SWINGS, TRIPLE_GAP, 0) + STEP)
                .onStart(() -> combo(TRIPLE_SWINGS, telegraphLength(), TRIPLE_GAP, 0, TRIPLE_RADIUS, TRIPLE_HALF_ANGLE,
                        TRIPLE_DAMAGE, TRIPLE_LUNGE, this::wither,
                        () -> world.playSound(body.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4f, 0.7f)));
        pattern("spin", "회전 베기").weight(3).cooldown(90).glow(BossPattern.MELEE)
                .sound(Sound.ENTITY_WITHER_SKELETON_AMBIENT, 0.5f)
                .when(() -> near(SPIN_RADIUS + 1.5))
                .onStart(() -> {
                    Location at = body.getLocation();
                    strike(at, SPIN_RADIUS, telegraphLength(), SPIN_DAMAGE, player -> {
                        wither(player);
                        knock(player, at, 0.7, 0.35);
                    }, () -> {
                        world.playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f, 0.5f);
                        DisplayFx.spin(at, SPIN_RADIUS, blade, BossFx.WHITE);
                    });
                });
        pattern("skulls", "위더 해골").weight(3).cooldown(100).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_WITHER_SHOOT, 1.2f)
                .active((SKULL_COUNT - 1) * SKULL_GAP + STEP)
                .onStart(this::markSkulls);
        pattern("wall", "검은 장벽").fromPhase(3).weight(3).cooldown(300).big().glow(BossPattern.BIG).mobile()
                .sound(Sound.ENTITY_WITHER_AMBIENT, 0.6f)
                .telegraph(WALL_WARNING).repeatTelegraph(WALL_WARNING).active(WALL_TICKS)
                .repeats(() -> {
                    wallFresh = true;
                    return 2;
                })
                .onStart(this::markWall)
                .onFire(this::raiseWall);
        pattern("shadow", "그림자 돌진").fromPhase(4).weight(4).cooldown(200).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_WITHER_HURT, 0.5f)
                .active(SHADOW_TICKS + 4).recover(16)
                .repeats(() -> SHADOW_DASHES)
                .repeatTelegraph(Math.max(16, telegraph))
                .onStart(this::markShadow)
                .onTelegraph(elapsed -> {
                    if (elapsed >= telegraphLength() - AIM_LOCK) {
                        line.lock();
                    } else {
                        aimShadow();
                    }
                })
                .onFire(this::shadowDash)
                .onActive(elapsed -> moving())
                .onEnd(this::clearShadow)
                .onCancel(this::clearShadow);
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            for (int i = 0; i < 2; i++) {
                summon(WitherSkeleton.class, spotAwayFromPlayers(4, 2), "검은 성의 병사", 1, HELPER_DAMAGE, soldier -> {
                    soldier.setShouldBurnInDay(false);
                    soldier.getEquipment().setItemInMainHand(new ItemStack(Material.STONE_SWORD));
                    base(soldier, Attribute.SCALE, HELPER_SCALE);
                });
            }
        }
    }

    @Override
    void onIdle() {
        if (age % 20 == 0 && !valid(body.getTarget() instanceof Player player ? player : null)) {
            body.setTarget(nearest());
        }
    }

    private void wither(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, WITHER_TICKS, 1));
    }

    // ---- 위더 해골 ------------------------------------------------------------------------

    private void markSkulls() {
        List<Player> targets = targets();
        Player first = valid(focus) ? focus : nearest();
        if (first == null) {
            return;
        }
        for (int i = 0; i < SKULL_COUNT; i++) {
            Location aim = first.getLocation();
            if (i > 0) {
                // The second skull goes for someone else, or lands a few blocks beside the first.
                Player other = targets.stream().filter(player -> player != first).findAny().orElse(null);
                if (other != null) {
                    aim = other.getLocation();
                } else {
                    double angle = random.nextDouble() * Math.PI * 2;
                    aim.add(Math.cos(angle) * SKULL_SPREAD, 0, Math.sin(angle) * SKULL_SPREAD);
                }
            }
            Location spot = clamp(aim, 0.5);
            int ticks = telegraphLength() + i * SKULL_GAP;
            strike(spot, SKULL_RADIUS, ticks, SKULL_DAMAGE, this::wither, () -> {
                world.playSound(spot, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.2f);
                DisplayFx.burst(spot.clone().add(0, 0.6, 0), Material.WITHER_SKELETON_SKULL, 5, SKULL_RADIUS, 0.9f);
                world.spawnParticle(Particle.SMOKE, spot.clone().add(0, 0.5, 0), 30, SKULL_RADIUS * 0.4, 0.4, SKULL_RADIUS * 0.4, 0.02);
            });
            later(Math.max(0, ticks - SKULL_LEAD), () -> throwSkull(spot));
        }
    }

    private void throwSkull(Location spot) {
        Location from = body.getEyeLocation();
        Vector aim = spot.clone().add(0, 0.3, 0).toVector().subtract(from.toVector());
        if (aim.lengthSquared() < 0.01) {
            return;
        }
        // Damage 0: the marked spot hurts, not the skull.
        WitherSkull skull = shoot(body, WitherSkull.class, aim.normalize().multiply(SKULL_SPEED), "skull", 0, shot -> {
            shot.setIsIncendiary(false);
            shot.setYield(0);
        });
        later(30, () -> discard(skull));
    }

    @Override
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
        if (kind.equals("skull")) {
            // No explosion of its own.
            event.setCancelled(true);
            later(STEP, () -> discard(projectile));
        }
    }

    // ---- 검은 장벽 ------------------------------------------------------------------------

    /** Marks one half of the room; the second round of a use marks the other half. */
    private void markWall() {
        if (wallFresh) {
            wallFresh = false;
            wallAcrossX = random.nextBoolean();
            wallLow = random.nextBoolean();
        } else {
            wallLow = !wallLow;
        }
        double half = (Room.SIZE - 2) / 2.0;
        rect(wallCenter(), wallAcrossX ? half / 2 : half, wallAcrossX ? half : half / 2, telegraphLength(), BossFx.DANGER,
                BossFx.RED, true);
    }

    private Location wallCenter() {
        double quarter = (Room.SIZE - 2) / 4.0 * (wallLow ? -1 : 1);
        return center().add(wallAcrossX ? quarter : 0, 0, wallAcrossX ? 0 : quarter);
    }

    private boolean inWall(Location at, Location middle, boolean acrossX, boolean low) {
        double offset = acrossX ? at.getX() - middle.getX() : at.getZ() - middle.getZ();
        return low ? offset < 0 : offset >= 0;
    }

    private void raiseWall() {
        Location middle = center();
        Location wall = wallCenter();
        boolean acrossX = wallAcrossX;
        boolean low = wallLow;
        double half = (Room.SIZE - 2) / 2.0;
        world.playSound(wall, Sound.ENTITY_WITHER_BREAK_BLOCK, 0.7f, 0.6f);
        every(elapsed -> {
            if (elapsed > WALL_TICKS) {
                return false;
            }
            if (elapsed % 4 == 0) {
                world.spawnParticle(Particle.SQUID_INK, wall.clone().add(0, 0.6, 0), 50, acrossX ? half / 4 : half / 2, 0.4,
                        acrossX ? half / 2 : half / 4, 0.01);
            }
            if (elapsed % 10 == 0) {
                for (Player player : targets()) {
                    if (inWall(player.getLocation(), middle, acrossX, low)) {
                        wither(player);
                        hurt(player, WALL_DAMAGE);
                    }
                }
            }
            return true;
        });
    }

    // ---- 그림자 돌진 ----------------------------------------------------------------------

    private void markShadow() {
        clearShadow();
        line = new Line(body.getLocation(), BossFx.DANGER, BossFx.RED, SHADOW_WIDTH);
        for (int i = 0; i < SHADOW_IMAGES; i++) {
            images.add(prop(world.spawn(body.getLocation(), ItemDisplay.class, display -> {
                display.setItemStack(new ItemStack(Material.NETHERITE_SWORD));
                display.setTeleportDuration(STEP);
                display.setGlowing(true);
                display.setGlowColorOverride(SHADOW);
                display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1.4f, 1.4f, 1.4f),
                        new Quaternionf()));
            })));
        }
        aimShadow();
    }

    /** Points the line at the player and hangs the afterimages along it. */
    private void aimShadow() {
        Location from = body.getLocation();
        Vector direction = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(direction);
        line.aim(from, direction, SHADOW_RANGE);
        for (int i = 0; i < images.size(); i++) {
            ItemDisplay image = images.get(i);
            if (image.isValid()) {
                Location at = line.from.clone().add(direction.clone().multiply(line.length * (i + 1) / (images.size() + 1.0)))
                        .add(0, 1.2, 0);
                at.setDirection(direction);
                image.teleport(at);
            }
        }
    }

    private void shadowDash() {
        Vector direction = line.direction.clone();
        line.remove();
        line = null;
        dashFrom = body.getLocation();
        world.playSound(dashFrom, Sound.ENTITY_ENDERMAN_TELEPORT, 1.4f, 0.5f);
        world.spawnParticle(Particle.LARGE_SMOKE, dashFrom.clone().add(0, 1, 0), 20, 0.4, 0.8, 0.4, 0.02);
        DisplayFx.pulse(onFloor(dashFrom), 1.5, Material.BLACK_STAINED_GLASS, BossFx.PURPLE);
        dash(direction, SHADOW_SPEED, SHADOW_TICKS, 0.9, SHADOW_DAMAGE, this::wither, this::leaveTrail, this::leaveTrail);
    }

    /** Awakened: the path of the dash withers for a while. */
    private void leaveTrail() {
        if (!awakened || dashFrom == null) {
            return;
        }
        Location to = body.getLocation();
        Vector direction = flatDirection(dashFrom, to);
        double length = flatDistance(dashFrom, to);
        for (double d = 0; d <= length; d += TRAIL_RADIUS * 1.5) {
            Location at = onFloor(dashFrom.clone().add(direction.clone().multiply(d)));
            hazard(at, TRAIL_RADIUS, TRAIL_TICKS, 20, player -> {
                wither(player);
                hurt(player, TRAIL_DAMAGE);
            }, spot -> world.spawnParticle(Particle.SQUID_INK, spot.clone().add(0, 0.4, 0), 6, TRAIL_RADIUS * 0.4, 0.2,
                    TRAIL_RADIUS * 0.4, 0.01));
            puddle(at, TRAIL_RADIUS, TRAIL_TICKS, Material.BLACK_CONCRETE_POWDER);
        }
        dashFrom = null;
    }

    private void clearShadow() {
        if (line != null) {
            line.remove();
            line = null;
        }
        images.forEach(this::discard);
        images.clear();
    }
}
