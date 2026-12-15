package moe.mchdf.util.dungeon;

import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Pillager;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Vindicator;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * 약탈단 두목 (deep zone): a ravager with a pillager on its back, two bodies on one health pool. The ravager
 * walks up and bites as ravagers do, charges along a floor line (a charge that ends in a wall stuns it for
 * two seconds) and stomps the ground around it. The rider shoots on its own all the while: a green flash
 * and line, then a bolt half a second later. From 66% the rider gets off and fights on foot, keeping its
 * distance, and two vindicators join. From 33% the ravager charges twice in a row and the rider shoots
 * faster. Awakened: an evoker gets off with the rider and sends lines of fangs.
 */
final class BossRaidChief extends BossFight {

    private static final double BITE_DAMAGE = 1.0;
    private static final double CHARGE_SPEED = 1.05;
    private static final int CHARGE_TICKS = 28;
    private static final double CHARGE_DAMAGE = 1.5;
    private static final double CHARGE_WIDTH = 2.4;
    private static final double CHARGE_RANGE = 20;
    private static final double CHARGE_KNOCK = 1.6;
    private static final int STUN_TICKS = 40;
    private static final double STOMP_RADIUS = 4;
    private static final double STOMP_DAMAGE = 1.0;
    /** The rider: ticks between two shots while mounted, on foot and in the last phase, and the warning before each. */
    private static final int SHOT_EVERY = 70;
    private static final int SHOT_EVERY_ON_FOOT = 56;
    private static final int SHOT_EVERY_LATE = 44;
    private static final int SHOT_WARNING = 10;
    private static final double SHOT_SPEED = 2.2;
    private static final double SHOT_DAMAGE = 0.6;
    private static final double RIDER_SPEED = 0.25;
    private static final double RIDER_NEAR = 6;
    private static final double RIDER_FAR = 11;
    /** The awakened form's evoker: ticks between two fang lines and their size. */
    private static final int FANGS_EVERY = 110;
    private static final double FANGS_RANGE = 12;
    private static final double FANGS_WIDTH = 1.4;
    private static final double FANGS_DAMAGE = 0.8;
    private static final double EVOKER_HEALTH = 1.5;

    private Pillager rider;
    private boolean onFoot;
    private int nextShotAt = SHOT_EVERY;
    private Evoker caster;
    private int nextFangsAt;
    private Line line;

    BossRaidChief(Spec spec) {
        super(spec);
        debris = Material.COBBLESTONE;
    }

    @Override
    Mob spawnBody(Location at) {
        Ravager ravager = spawn(Ravager.class, at, mob -> {
            mob.setCanJoinRaid(false);
            vanillaDamage(mob, BITE_DAMAGE);
        });
        rider = spawn(Pillager.class, at, mob -> {
            mob.setCanJoinRaid(false);
            mob.getEquipment().setItemInMainHand(new ItemStack(Material.CROSSBOW));
            base(mob, Attribute.MOVEMENT_SPEED, RIDER_SPEED);
            // It shoots only when the fight says so, after the green flash.
            stripGoals(mob);
            // In the saddle it has no mind of its own at all, so nothing of it can steer the ravager.
            mob.setAware(false);
        });
        adopt(rider);
        ravager.addPassenger(rider);
        return ravager;
    }

    @Override
    void patterns() {
        pattern("charge", "들이받기").weight(4).cooldown(120).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_RAVAGER_ROAR, 0.8f)
                .active(CHARGE_TICKS + 4).recover(16)
                .repeats(() -> phase >= 3 ? 2 : 1)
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
                })
                .onFire(this::charge)
                .onActive(elapsed -> moving())
                .onCancel(this::clearLine);
        pattern("stomp", "발 구르기").weight(3).cooldown(90).glow(BossPattern.MELEE)
                .sound(Sound.ENTITY_RAVAGER_STEP, 0.5f)
                .when(() -> near(STOMP_RADIUS + 2))
                .onStart(() -> {
                    Location at = body.getLocation();
                    strike(at, STOMP_RADIUS, telegraphLength(), STOMP_DAMAGE, player -> knock(player, at, 1.0, 0.5), () -> {
                        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 0.6f);
                        DisplayFx.spikes(at, STOMP_RADIUS, Material.COBBLESTONE, 7, 1.3f, 0.6f, 6);
                    });
                });
    }

    @Override
    void onPhase(int phase) {
        if (phase != 2) {
            return;
        }
        // The rider gets off and fights on foot from here on.
        onFoot = true;
        if (rider.isValid()) {
            rider.leaveVehicle();
            rider.setAware(true);
            rider.teleport(spotAwayFromPlayers(5, 2));
            world.playSound(rider.getLocation(), Sound.ENTITY_PILLAGER_CELEBRATE, 1.4f, 0.8f);
        }
        for (int i = 0; i < 2; i++) {
            summon(Vindicator.class, spotAwayFromPlayers(4, 2), "약탈단 도끼잡이", 1, 0.6, mob -> {
                mob.setCanJoinRaid(false);
                mob.getEquipment().setItemInMainHand(new ItemStack(Material.IRON_AXE));
            });
        }
        if (awakened) {
            caster = summon(Evoker.class, spotAwayFromPlayers(6, 2), "약탈단 소환사", EVOKER_HEALTH, 0, mob -> {
                mob.setCanJoinRaid(false);
                // Its vanilla spells would bring vexes the fight knows nothing of: it only casts the fang line below.
                stripGoals(mob);
            });
            nextFangsAt = age + FANGS_EVERY;
        }
    }

    @Override
    void onIdle() {
        if (age % 20 == 0 && !valid(body.getTarget() instanceof Player player ? player : null)) {
            body.setTarget(nearest());
        }
    }

    @Override
    void onStep() {
        if (state == State.PHASE_CHANGE) {
            return;
        }
        if (rider.isValid()) {
            if (age % 10 == 0) {
                moveRider();
            }
            if (age >= nextShotAt) {
                nextShotAt = age + (phase >= 3 ? SHOT_EVERY_LATE : onFoot ? SHOT_EVERY_ON_FOOT : SHOT_EVERY);
                riderShot();
            }
        }
        if (caster != null && caster.isValid() && age >= nextFangsAt) {
            nextFangsAt = age + FANGS_EVERY;
            fangLine();
        }
    }

    // ---- 들이받기 -------------------------------------------------------------------------

    private void aim() {
        Location from = body.getLocation();
        Vector direction = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(direction);
        line.aim(from, direction, CHARGE_RANGE);
    }

    private void charge() {
        Vector direction = line.direction.clone();
        clearLine();
        world.playSound(body.getLocation(), Sound.ENTITY_RAVAGER_ATTACK, 1.5f, 0.7f);
        dash(direction, CHARGE_SPEED, CHARGE_TICKS, 0.6, CHARGE_DAMAGE, player -> knock(player, body.getLocation(), CHARGE_KNOCK, 0.6),
                () -> {
                    Location at = body.getLocation();
                    world.playSound(at, Sound.ENTITY_RAVAGER_STUNNED, 1.5f, 1f);
                    DisplayFx.debris(at, 2.5, Material.COBBLESTONE, 12);
                    body.playEffect(EntityEffect.RAVAGER_STUNNED);
                    stun(STUN_TICKS, 1);
                }, null);
    }

    private void clearLine() {
        if (line != null) {
            line.remove();
            line = null;
        }
    }

    // ---- 기수 ----------------------------------------------------------------------------

    /** On foot the rider keeps a bowshot away from the nearest player; in the saddle it is carried. */
    private void moveRider() {
        Location at = rider.getLocation();
        Player target = nearest(at);
        if (target == null || !onFoot || rider.isInsideVehicle()) {
            return;
        }
        rider.lookAt(target);
        if (!room.contains(at)) {
            rider.teleport(center());
            return;
        }
        double distance = flatDistance(at, target.getLocation());
        if (distance > RIDER_FAR) {
            rider.getPathfinder().moveTo(target.getLocation(), 1.0);
        } else if (distance < RIDER_NEAR) {
            Vector away = flatDirection(target.getLocation(), at).multiply(4);
            rider.getPathfinder().moveTo(clamp(at.clone().add(away), 1.5), 1.2);
        } else {
            rider.getPathfinder().stopPathfinding();
        }
    }

    /** A green flash and line on the player the rider aims at, then the bolt. */
    private void riderShot() {
        Player target = nearest(rider.getLocation());
        if (target == null) {
            return;
        }
        world.playSound(rider.getLocation(), Sound.ITEM_CROSSBOW_LOADING_END, 1.4f, 1f);
        // The aiming line is one thin beam that follows the target until the bolt leaves.
        BlockDisplay[] sight = new BlockDisplay[1];
        every(elapsed -> {
            if (!rider.isValid() || !valid(target)) {
                discard(sight[0]);
                return false;
            }
            Location from = rider.getEyeLocation();
            Location to = target.getLocation().add(0, 1, 0);
            if (elapsed < SHOT_WARNING) {
                BossFx.dust(from, BossFx.GREEN, 6, 0.25);
                if (sight[0] == null) {
                    BlockDisplay made = DisplayFx.ray(from, to, Material.LIME_STAINED_GLASS, BossFx.GREEN, 0.06f);
                    if (made != null) {
                        sight[0] = prop(made);
                    }
                } else {
                    DisplayFx.aim(sight[0], from, to, 0.06f, STEP);
                }
                return true;
            }
            discard(sight[0]);
            Vector aim = to.toVector().subtract(from.toVector());
            if (aim.lengthSquared() > 0.01) {
                Arrow bolt = shoot(rider, Arrow.class, aim.normalize().multiply(SHOT_SPEED), "bolt", SHOT_DAMAGE,
                        shot -> shot.setGravity(false));
                later(40, () -> discard(bolt));
                world.playSound(from, Sound.ITEM_CROSSBOW_SHOOT, 1.4f, 1f);
            }
            return false;
        });
    }

    @Override
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
        if (event.getHitBlock() != null) {
            later(STEP, () -> discard(projectile));
        }
    }

    // ---- 각성: 소환사의 송곳니 줄 ----------------------------------------------------------

    private void fangLine() {
        Location from = onFloor(caster.getLocation());
        Player target = nearest(from);
        if (target == null) {
            return;
        }
        Vector direction = flatDirection(from, target.getLocation());
        Line warning = new Line(from, BossFx.DANGER, BossFx.RED, FANGS_WIDTH);
        warning.aim(from, direction, FANGS_RANGE);
        double length = warning.length;
        world.playSound(from, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1.4f, 1f);
        later(Math.max(STEP, telegraph - AIM_LOCK), warning::lock);
        later(telegraph, () -> {
            warning.remove();
            for (double d = 1; d <= length; d += 1.2) {
                fangs(from.clone().add(direction.clone().multiply(d)));
            }
            world.playSound(from, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1.2f, 1f);
            for (Player player : along(from, direction, length, FANGS_WIDTH / 2)) {
                hurt(player, FANGS_DAMAGE);
            }
        });
    }
}
