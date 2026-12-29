package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 되감는 모래시계: takes the player back to where they were four seconds ago, and to the health they had there. The
 * trail is forgotten whenever going back along it could pass a shut door: at the start of a fight and after every
 * other way of being moved.
 */
final class RelicRewindGlass extends RelicSkill {

    private record Moment(Location at, double health, int tick) {
    }

    static final int BACK_TICKS = 80;
    /** Sooner than this there is nothing worth going back to. */
    private static final int LEAST_TICKS = 15;
    private static final int EVERY = 2;
    static final int REWIND_TICKS = 19;
    /** The player is moved half way through, when the clients see nothing but the rewinding. */
    static final int MOVE_TICKS = 10;
    /** Points of the path that is sent. */
    private static final int PATH_POINTS = 20;
    /** Nobody walks this far between two moments: they were moved. */
    private static final double LEAP = 5;
    private static final double SLOW_RANGE = 12;
    private static final int SLOW_LEVEL = 5;

    private final List<Moment> trail = new ArrayList<>();
    private boolean rewinding;

    RelicRewindGlass(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.REWIND_GLASS);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use") || rewinding || !ready()) {
            return;
        }
        int from = oldest();
        if (from < 0) {
            refuse("아직 되돌아갈 자리가 없어요.");
            return;
        }
        rewind(List.copyOf(trail.subList(from, trail.size())));
    }

    @Override
    void tick(int now) {
        if (rewinding || now % EVERY != 0) {
            return;
        }
        Location at = player.getLocation();
        if (!trail.isEmpty() && trail.getLast().at.distanceSquared(at) > LEAP * LEAP) {
            forget();
        }
        trail.add(new Moment(at, player.getHealth(), now));
        while (now - trail.getFirst().tick > BACK_TICKS) {
            trail.removeFirst();
        }
    }

    @Override
    void onFight() {
        forget();
    }

    private void forget() {
        trail.clear();
        cast().tell("forget", List.of(), null);
    }

    /** Index of the earliest moment the player may go back to, or -1. */
    private int oldest() {
        for (int i = 0; i < trail.size(); i++) {
            Moment moment = trail.get(i);
            if (RelicCast.now() - moment.tick < LEAST_TICKS) {
                return -1;
            }
            if (run.roomAt(moment.at) != null && !shut(moment.at) && moment.at.getBlock().isPassable()
                    && moment.at.clone().add(0, 1, 0).getBlock().isPassable()) {
                return i;
            }
        }
        return -1;
    }

    /** Whether the locked doors of a fight lie between the player and the place. */
    private boolean shut(Location at) {
        Room here = run.roomAt(player.getLocation());
        Room there = run.roomAt(at);
        return here != there && (locked(here) || locked(there));
    }

    private static boolean locked(@Nullable Room room) {
        return room != null && room.state == Room.State.FIGHTING;
    }

    private void rewind(List<Moment> path) {
        cool();
        rewinding = true;
        RelicCast cast = cast();
        Moment goal = path.getFirst();
        List<LivingEntity> slowed = cast.mobs(player.getLocation(), SLOW_RANGE);
        for (LivingEntity mob : slowed) {
            if (!api.isBoss(mob)) {
                mob.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, REWIND_TICKS, SLOW_LEVEL, false, false));
            }
        }
        cast.fx("use", slowed, numbers(path, player.getHealth()));
        cast.sound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 1, 1.6);
        for (int i = 0; i < path.size(); i += 4) {
            cast.plain(Particle.END_ROD, path.get(i).at.clone().add(0, 1, 0), 2, 0.1, 0);
        }
        api.invulnerable(player, REWIND_TICKS + 3);
        cast.after(MOVE_TICKS, () -> {
            if (shut(goal.at)) {
                // A fight has begun this very moment, here or there: nobody slips through its doors.
                cast.end();
                cool(0);
                return;
            }
            player.teleport(goal.at);
            player.setVelocity(new Vector());
            player.setFallDistance(0);
        });
        cast.after(REWIND_TICKS, () -> {
            finish();
            player.setHealth(Math.clamp(goal.health, 1, api.maxHealth(player)));
            cast.fx("land", goal.at.getX(), goal.at.getY(), goal.at.getZ(), player.getHealth());
            cast.sound(goal.at, Sound.BLOCK_BEACON_ACTIVATE, 0.8, 1.7);
        });
        cast.onEnd(this::finish);
    }

    private void finish() {
        rewinding = false;
        trail.clear();
    }

    /** Duration, when the player is moved, both healths, then the path from here back: x, y, z, yaw, pitch each. */
    private static double[] numbers(List<Moment> path, double health) {
        int points = Math.min(PATH_POINTS, path.size());
        double[] n = new double[4 + points * 5];
        n[0] = REWIND_TICKS / 20.0;
        n[1] = MOVE_TICKS / 20.0;
        n[2] = health;
        n[3] = path.getFirst().health;
        for (int i = 0; i < points; i++) {
            Location at = path.get((path.size() - 1) * (points - 1 - i) / Math.max(1, points - 1)).at;
            n[4 + i * 5] = at.getX();
            n[5 + i * 5] = at.getY();
            n[6 + i * 5] = at.getZ();
            n[7 + i * 5] = at.getYaw();
            n[8 + i * 5] = at.getPitch();
        }
        return n;
    }
}
