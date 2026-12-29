package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 꼭두각시 실: for five seconds the player sees through a mob's eyes, walks it about and strikes the others with it.
 * Meanwhile it counts as an ally: the others turn on it, and nobody can hurt it. When the last thread snaps it
 * bursts.
 */
final class RelicPuppetString extends RelicSkill {

    static final double RANGE = 18;
    /** The thread shoots out and carries the view along before the player has hold of the mob. */
    static final int TRAVEL_TICKS = 15;
    static final int HOLD_TICKS = 100;
    static final int RETURN_TICKS = 9;
    static final int BURST_DELAY = 2;
    /** Blocks per tick. */
    static final double WALK = 0.18;
    private static final double JUMP = 0.42;
    /** Without word from the client for this long the puppet stands still. */
    private static final int STEER_TICKS = 10;
    static final int SWING_GAP = 8;
    private static final int SWING_DELAY = 2;
    static final double SWING_REACH = 3.1;
    private static final double SWING_COS = 0.45;
    static final double SWING_POWER = 0.8;
    static final double BURST_RADIUS = 3.4;
    static final double BURST_POWER = 2;
    /** An elite is only hurt by its own bursting; an ordinary mob dies of it. */
    static final double BURST_ELITE_POWER = 4;
    private static final double TAUNT_RANGE = 12;
    /** The player's own body hangs helpless in the threads, so it takes this much less. */
    static final double BODY_BLOCK = 0.5;

    private @Nullable RelicCast cast;
    private @Nullable Mob puppet;
    private boolean steering;
    private float yaw;
    private float pitch;
    private double forward;
    private double aside;
    private boolean jump;
    private int steeredAt;
    private int nextSwing;

    RelicPuppetString(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.PUPPET_STRING);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "use" -> {
                if (puppet == null && ready()) {
                    Vector direction = direction(n, 0);
                    take(direction == null ? player.getEyeLocation().getDirection() : direction, target);
                }
            }
            case "steer" -> {
                if (steering && n.length >= 4) {
                    yaw = (float) (n[0] % 360);
                    pitch = (float) Math.clamp(n[1], -90, 90);
                    forward = Math.clamp(n[2], -1, 1);
                    aside = Math.clamp(n[3], -1, 1);
                    jump = n.length > 4 && n[4] > 0;
                    steeredAt = RelicCast.now();
                }
            }
            case "hit" -> {
                if (steering && RelicCast.now() >= nextSwing) {
                    swing();
                }
            }
            case "stop" -> steering = false;
            default -> {
            }
        }
    }

    private void take(Vector direction, int target) {
        RelicCast use = cast();
        LivingEntity seen = pointedAt(use, direction, RANGE, target);
        if (seen == null) {
            refuse("실을 걸 몹을 바라보며 써요.");
            return;
        }
        if (api.isBoss(seen)) {
            refuse("보스에게는 실이 걸리지 않아요.");
            return;
        }
        if (!(seen instanceof Mob mob) || !mob.hasAI() || !mob.isAware() || mob.isInsideVehicle() || !mob.isEmpty()) {
            refuse("이 몹에게는 실이 걸리지 않아요.");
            return;
        }
        cool();
        cast = use;
        puppet = mob;
        yaw = mob.getLocation().getYaw();
        pitch = 0;
        forward = 0;
        aside = 0;
        nextSwing = 0;
        String name = mob.customName() == null ? "" : PlainTextComponentSerializer.plainText().serialize(mob.customName());
        use.fx("use", List.of(mob), name, TRAVEL_TICKS / 20.0, HOLD_TICKS / 20.0, RETURN_TICKS / 20.0, SWING_REACH);
        use.sound(player.getLocation(), Sound.ENTITY_SPIDER_AMBIENT, 0.7, 1.8);
        use.plainLine(Particle.WITCH, player.getEyeLocation().add(0, -0.4, 0), RelicCast.chest(mob));
        use.onEnd(this::untie);
        use.every(age -> {
            if (!mob.isValid() || mob.isDead()) {
                use.end();
                return false;
            }
            skills.hold.daze(mob, 3);
            if (age < TRAVEL_TICKS) {
                return true;
            }
            if (age == TRAVEL_TICKS) {
                tie(use, mob);
            }
            if (!steering || age >= TRAVEL_TICKS + HOLD_TICKS) {
                letGo(use, mob);
                return false;
            }
            walk(use, mob, age);
            return true;
        });
    }

    private void tie(RelicCast use, Mob mob) {
        steering = true;
        steeredAt = 0;
        mob.getPersistentDataContainer().set(DungeonKeys.ALLY, PersistentDataType.BOOLEAN, true);
        mob.setTarget(null);
        Location at = mob.getLocation();
        use.fx("tie", List.of(mob), at.getX(), at.getY(), at.getZ());
        use.sound(at, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 0.8, 1.6);
    }

    private void walk(RelicCast use, Mob mob, int age) {
        boolean told = RelicCast.now() - steeredAt <= STEER_TICKS;
        Location at = mob.getLocation();
        Vector step = new Vector();
        if (told) {
            mob.setRotation(yaw, pitch);
            mob.setBodyYaw(yaw);
            double turn = Math.toRadians(yaw);
            Vector ahead = new Vector(-Math.sin(turn), 0, Math.cos(turn));
            Vector left = new Vector(Math.cos(turn), 0, Math.sin(turn));
            step = ahead.multiply(forward).add(left.multiply(aside));
            step = step.lengthSquared() > 1 ? step.normalize().multiply(WALK) : step.multiply(WALK);
        }
        if (use.room != null && !use.room.contains(at.clone().add(step.clone().multiply(3)))) {
            step = new Vector();
        }
        double rise = told && jump && mob.isOnGround() ? JUMP : mob.getVelocity().getY();
        mob.setVelocity(step.setY(rise));
        if (age % 20 == TRAVEL_TICKS % 20) {
            taunt(use, mob, mob);
        }
        if (age % 5 == 0) {
            use.plain(Particle.WITCH, mob.getLocation().add(0, mob.getHeight() + 0.8, 0), 4, 0.2, 0);
        }
    }

    /** Turns the mobs around on the target; null lets go of those that had turned on the puppet. */
    private void taunt(RelicCast use, Mob mob, @Nullable LivingEntity target) {
        for (LivingEntity other : use.mobs(mob.getLocation(), target == null ? Room.SIZE : TAUNT_RANGE)) {
            if (other instanceof Mob creature && other != mob && !api.isBoss(other)
                    && (target != null || mob.equals(creature.getTarget()))) {
                creature.setTarget(target);
            }
        }
    }

    private void swing() {
        RelicCast use = cast;
        Mob mob = puppet;
        if (use == null || mob == null) {
            return;
        }
        nextSwing = RelicCast.now() + SWING_GAP;
        mob.swingMainHand();
        use.sound(mob.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8, 0.8);
        double turn = Math.toRadians(yaw);
        Vector ahead = new Vector(-Math.sin(turn), 0, Math.cos(turn));
        use.after(SWING_DELAY, () -> {
            List<LivingEntity> struck = new ArrayList<>();
            for (LivingEntity other : use.mobs(mob.getLocation(), SWING_REACH + 1)) {
                Vector to = other.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
                double distance = Math.max(0, to.length() - other.getWidth() / 2);
                if (other != mob && distance <= SWING_REACH && (to.length() < 0.6 || to.normalize().dot(ahead) > SWING_COS)) {
                    struck.add(other);
                }
            }
            use.fx("swing", struck);
            for (LivingEntity other : struck) {
                use.damage(other, SWING_POWER);
                use.fling(other, ahead.clone().multiply(0.4).setY(0.2), 6);
                use.plain(Particle.SWEEP_ATTACK, RelicCast.chest(other), 1, 0, 0);
            }
        });
    }

    /** The threads are gone: the view goes home, then the mob bursts. */
    private void letGo(RelicCast use, Mob mob) {
        untie();
        use.fx("out", List.of(mob), RETURN_TICKS / 20.0, (RETURN_TICKS + BURST_DELAY) / 20.0);
        skills.hold.daze(mob, RETURN_TICKS + BURST_DELAY + 1);
        use.after(RETURN_TICKS + BURST_DELAY, () -> burst(use, mob));
    }

    private void untie() {
        Mob mob = puppet;
        RelicCast use = cast;
        steering = false;
        puppet = null;
        if (mob != null && use != null && mob.isValid()) {
            mob.getPersistentDataContainer().remove(DungeonKeys.ALLY);
            taunt(use, mob, null);
        }
    }

    private void burst(RelicCast use, Mob mob) {
        if (!use.reaches(mob)) {
            use.fx("end");
            return;
        }
        Location at = RelicCast.chest(mob);
        List<LivingEntity> near = use.mobs(mob.getLocation(), BURST_RADIUS);
        use.fx("burst", near, at.getX(), at.getY(), at.getZ(), BURST_RADIUS);
        use.sound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8, 1.3);
        use.plain(Particle.EXPLOSION, at, 3, 0.5, 0);
        for (LivingEntity other : near) {
            if (other != mob) {
                use.damage(other, BURST_POWER);
                Vector away = other.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
                away = away.lengthSquared() < 1.0E-4 ? new Vector(1, 0, 0) : away.normalize();
                use.fling(other, away.multiply(0.5).setY(0.35), 12);
            }
        }
        if (api.isElite(mob)) {
            use.damage(mob, BURST_ELITE_POWER);
        } else {
            api.damage(player, mob, (mob.getHealth() + mob.getAbsorptionAmount()) * 20);
        }
    }

    /** Whether the entity hangs on the threads right now. */
    boolean steers(Entity entity) {
        return steering && entity.equals(puppet);
    }

    @Override
    void onHurt(DungeonModule.Hurt hurt) {
        if (puppet != null) {
            hurt.damage *= 1 - BODY_BLOCK;
        }
    }

    @Override
    void stop() {
        super.stop();
        if (cast != null) {
            cast.end();
        }
    }
}
