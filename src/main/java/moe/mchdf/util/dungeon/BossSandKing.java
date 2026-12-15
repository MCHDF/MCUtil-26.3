package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/**
 * 모래 무덤 왕 (shallow zone): a husk that walks up and hits like any husk (hunger included), charges along
 * a floor line and slams the ground around it. A charge that ends in a wall stuns it for two seconds, during
 * which it takes half again as much damage: the lesson of the zone. From 50%: two charges in a row, the
 * second aimed anew, and three husks crawl out. Awakened: the charged path stays a sandstorm for 3 seconds.
 */
final class BossSandKing extends BossFight {

    private static final double SCALE = 1.4;
    private static final double CHARGE_SPEED = 0.95;
    private static final int CHARGE_TICKS = 30;
    private static final double CHARGE_DAMAGE = 1.5;
    private static final double CHARGE_WIDTH = 1.8;
    private static final double CHARGE_RANGE = 20;
    private static final int STUN_TICKS = 40;
    private static final double STUN_TAKEN = 1.5;
    private static final double SLAM_RADIUS = 3;
    private static final double SLAM_DAMAGE = 1.0;
    private static final int STORM_TICKS = 60;
    private static final double STORM_RADIUS = 1.5;
    private static final double STORM_DAMAGE = 0.5;

    private Line line;
    private Location chargeFrom;

    BossSandKing(Spec spec) {
        super(spec);
        debris = Material.SANDSTONE;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(Husk.class, at, husk -> {
            husk.setAdult();
            husk.setCanBreakDoors(false);
            base(husk, Attribute.SCALE, SCALE);
            base(husk, Attribute.SPAWN_REINFORCEMENTS, 0);
        });
    }

    @Override
    void patterns() {
        pattern("charge", "모래 돌진").weight(4).cooldown(110).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_HUSK_CONVERTED_TO_ZOMBIE, 0.6f)
                .active(CHARGE_TICKS + 4).recover(16)
                .repeats(() -> phase >= 2 ? 2 : 1)
                .repeatTelegraph(Math.max(16, telegraph * 2 / 3))
                .onStart(() -> {
                    clearLine();
                    line = new Line(body.getLocation(), BossFx.DANGER, BossFx.RED, CHARGE_WIDTH);
                    aim();
                })
                .onTelegraph(elapsed -> {
                    if (elapsed >= telegraphLength() - AIM_LOCK) {
                        line.lock();
                    } else {
                        aim();
                    }
                    world.spawnParticle(Particle.BLOCK, body.getLocation().add(0, 0.3, 0), 6, 0.5, 0.2, 0.5, 0,
                            Material.SAND.createBlockData());
                })
                .onFire(this::charge)
                .onActive(elapsed -> moving())
                .onCancel(this::clearLine);
        pattern("slam", "내려찍기").weight(3).cooldown(90).glow(BossPattern.MELEE)
                .sound(Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 0.6f)
                .when(() -> near(SLAM_RADIUS + 2))
                .onStart(() -> {
                    Location at = body.getLocation();
                    strike(at, SLAM_RADIUS, telegraphLength(), SLAM_DAMAGE, player -> knock(player, at, 0.9, 0.45), () -> {
                        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 0.7f);
                        DisplayFx.spikes(at, SLAM_RADIUS, Material.SANDSTONE, 7, 1.6f, 0.5f, 6);
                    });
                });
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            for (int i = 0; i < 3; i++) {
                Location at = spotAwayFromPlayers(3, 2);
                // They crawl out of the ground: a second of sand first.
                every(elapsed -> {
                    world.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.2, 0), 8, 0.3, 0.1, 0.3, 0, Material.SAND.createBlockData());
                    if (elapsed % 8 == 0) {
                        DisplayFx.debris(at, 0.8, Material.SAND, 3);
                    }
                    if (elapsed < 20) {
                        return true;
                    }
                    summon(Husk.class, at, "모래 망령", 1, 0.5, husk -> {
                        husk.setAdult();
                        base(husk, Attribute.SPAWN_REINFORCEMENTS, 0);
                    });
                    return false;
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

    private void aim() {
        Location from = body.getLocation();
        Vector direction = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(direction);
        line.aim(from, direction, CHARGE_RANGE);
    }

    private void charge() {
        Vector direction = line.direction.clone();
        clearLine();
        chargeFrom = body.getLocation();
        world.playSound(chargeFrom, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.3f);
        dash(direction, CHARGE_SPEED, CHARGE_TICKS, 0.8, CHARGE_DAMAGE, player -> knock(player, body.getLocation(), 0.8, 0.4),
                () -> {
                    Location at = body.getLocation();
                    world.playSound(at, Sound.BLOCK_ANVIL_LAND, 1f, 0.6f);
                    DisplayFx.debris(at, 2, Material.SANDSTONE, 12);
                    sandstorm(at);
                    stun(STUN_TICKS, STUN_TAKEN);
                }, () -> sandstorm(body.getLocation()));
    }

    /** Awakened: the path of the charge slows and hurts for a while. */
    private void sandstorm(Location to) {
        if (!awakened || chargeFrom == null) {
            return;
        }
        Vector direction = flatDirection(chargeFrom, to);
        double length = flatDistance(chargeFrom, to);
        for (double d = 0; d <= length; d += STORM_RADIUS * 1.5) {
            Location at = onFloor(chargeFrom.clone().add(direction.clone().multiply(d)));
            hazard(at, STORM_RADIUS, STORM_TICKS, 20, player -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 1));
                hurt(player, STORM_DAMAGE);
            }, spot -> BossFx.dust(spot.clone().add(0, 0.6, 0), BossFx.SAND, 8, STORM_RADIUS * 0.5));
            puddle(at, STORM_RADIUS, STORM_TICKS, Material.SAND);
        }
        chargeFrom = null;
    }

    private void clearLine() {
        if (line != null) {
            line.remove();
            line = null;
        }
    }
}
