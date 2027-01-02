package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 뛰는 심장: a weapon hit struck on the heartbeat hurts more and fills the heart by one cell, one beside the beat
 * empties a cell. Five cells full, it can be burst. The beat runs on the player's own computer, so that no delay
 * of the connection spoils it; the server makes sure that nobody has more beats than there are.
 *
 * <p>비도 throws three times a second, far more often than the heart beats: a dagger thrown beside the beat empties
 * nothing. Calling them back is one attack like any other.
 */
final class RelicBeatingHeart extends RelicSkill {

    /** Ticks from one beat to the next: 1.05 seconds. */
    static final int PERIOD = 21;
    static final int CELLS = 5;
    static final double BONUS = 0.4;
    /** An attack belongs to a beat the client announced within this many ticks of it. */
    private static final int ANNOUNCED = 3;
    /**
     * The client takes an attack up to 0.2 s beside a beat as one on it. So two attacks on the same beat are at most 8
     * ticks apart, and attacks on two beats at least 13; the network may shift either a little.
     */
    private static final int LEAST_GAP = 10;
    /** An arrow may be under way this long and still belong to the beat it was shot on. */
    private static final int REMEMBERED = 80;

    static final double RADIUS = 7;
    static final double POWER = 1.6;
    static final double HEAL = 3;
    /** The burst runs outwards: this many seconds for every block. */
    static final double WAVE_SECONDS = 0.045;
    private static final double THROW = 0.75;
    private static final double THROW_LIFT = 0.4;
    private static final int DAZE_TICKS = 20;

    /** A beat, from the first attack the client announced on it to the last. */
    private static final class Beat {
        final int first;
        int last;
        boolean counted;

        Beat(int tick) {
            this.first = tick;
            this.last = tick;
        }

        boolean has(int attack) {
            return attack >= first - ANNOUNCED && attack <= last + ANNOUNCED;
        }
    }

    private final List<Beat> beats = new ArrayList<>();
    /** Beats the player may still have, refilled one a period; together with the gap it bounds what a client can claim. */
    private double allowed = 2;
    private int allowedAt = RelicCast.now();
    private int cells;
    /** Ticks of the attacks beside the beat that have emptied a cell already: one attack may hit many times. */
    private final Set<Integer> missed = new HashSet<>();

    RelicBeatingHeart(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.BEATING_HEART);
    }

    @Override
    int charge() {
        return cells;
    }

    @Override
    int chargeOf() {
        return CELLS;
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "beat" -> beat(RelicCast.now());
            case "use" -> burst();
            default -> {
            }
        }
    }

    private void beat(int now) {
        allowed = Math.min(2, allowed + (double) (now - allowedAt) / PERIOD);
        allowedAt = now;
        beats.removeIf(beat -> now - beat.last > REMEMBERED);
        if (!beats.isEmpty() && now - beats.getLast().first < LEAST_GAP) {
            // One more attack on the same beat.
            beats.getLast().last = now;
            return;
        }
        if (allowed < 1) {
            return;
        }
        allowed--;
        beats.add(new Beat(now));
    }

    @Override
    void onHit(DungeonModule.Hit hit) {
        int now = RelicCast.now();
        int attack = hit.projectile == null ? now : now - hit.projectile.getTicksLived() - WeaponResonance.echoDelay(hit.projectile);
        Beat struck = null;
        for (Beat beat : beats) {
            if (beat.has(attack)) {
                struck = beat;
            }
        }
        if (struck != null) {
            hit.damage *= 1 + BONUS;
            if (!struck.counted) {
                struck.counted = true;
                cells = Math.min(CELLS, cells + 1);
                RelicCast cast = cast();
                cast.fx("beat", List.of(hit.victim), cells, CELLS);
                cast.sound(player.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 0.8, 1.2 + 0.1 * cells);
                cast.plain(Particle.DAMAGE_INDICATOR, RelicCast.chest(hit.victim), 4, 0.2, 0.1);
            }
        } else if (!WeaponDaggers.isThrown(hit.projectile)) {
            missed.removeIf(tick -> now - tick > REMEMBERED);
            if (missed.add(attack) && cells > 0) {
                cells--;
                cast().fx("miss", cells, CELLS);
            }
        }
    }

    private void burst() {
        if (cells < CELLS) {
            refuse("심장이 다 차면 터뜨릴 수 있어요. (" + cells + "/" + CELLS + ")");
            return;
        }
        cells = 0;
        RelicCast cast = cast();
        Location at = player.getLocation();
        List<LivingEntity> mobs = cast.mobs(at, RADIUS);
        cast.fx("use", mobs, at.getX(), at.getY(), at.getZ(), RADIUS, WAVE_SECONDS);
        cast.sound(at, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5, 0.6);
        cast.sound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7, 0.8);
        cast.plain(Particle.DAMAGE_INDICATOR, at.clone().add(0, 1, 0), 40, 1.5, 0.4);
        api.heal(player, HEAL);
        for (LivingEntity mob : mobs) {
            Vector away = mob.getLocation().toVector().subtract(at.toVector()).setY(0);
            double distance = away.length();
            Vector thrown = (distance < 0.05 ? new Vector(1, 0, 0) : away.multiply(1 / distance)).multiply(THROW).setY(THROW_LIFT);
            cast.after(Math.max(1, (int) Math.round(distance * WAVE_SECONDS * 20)), () -> {
                if (cast.reaches(mob)) {
                    cast.damage(mob, POWER);
                    cast.fling(mob, thrown, DAZE_TICKS);
                }
            });
        }
    }
}
