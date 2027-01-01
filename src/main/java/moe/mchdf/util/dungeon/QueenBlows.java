package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.QueenActs;
import moe.mchdf.util.mod.QueenActs.Act;
import moe.mchdf.util.mod.QueenActs.Figure;
import moe.mchdf.util.mod.QueenActs.Petal;
import moe.mchdf.util.mod.QueenActs.Star;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.DoubleUnaryOperator;

/**
 * What hurts a fighter of the Queen of the Void ({@link BossVoidQueen}), and when. Every blow is put in here as soon as
 * it is known, with the sums of {@link QueenActs}. Nothing in here knows the server: places are those of her room, and
 * times are seconds of the fight.
 *
 * <p>What she does moves on between two looks at a fighter, and so does the fighter. So each look goes over all of the
 * time since the last one in small steps. Its end is not the same moment for everybody: whoever is far away sees the
 * fight a little later, and is hit by what they see.
 */
final class QueenBlows {

    /** The longest of the small steps, in seconds. */
    private static final double STEP = .01;
    /** The light of her eye, a line of the star and a hand hurt once they are stronger than this. */
    private static final double GAZE_HURTS = .9;
    private static final double LINE_HURTS = .6;
    private static final double HAND_HURTS = .9;
    private static final double RING_HURTS = .3;
    /** Somebody behind a pillar is as high as this for her gaze. */
    private static final double CHEST = 1;

    /** Whom a look is about. */
    interface Fighter {
        /** Whether a blow would hurt them now. While it would not, what passes over them may still hit them later. */
        boolean open();

        void hit(Blow blow);
    }

    /** Whether a blow touches somebody at this place at this second. */
    private interface Reach {
        boolean over(double t, double x, double y, double z);
    }

    /** One blow, which hits everybody once at most: a moment, or something that burns or moves for a while. */
    static final class Blow {
        final Act act;
        /** From when to when; the same for a moment, which hits whoever stands there then. */
        private final double from;
        final double to;
        private final Reach reach;
        /** The petal it is, or null. */
        final @Nullable Petal petal;
        private final Set<UUID> struck = new HashSet<>();
        private boolean over;

        private Blow(Act act, double from, double to, @Nullable Petal petal, Reach reach) {
            this.act = act;
            this.from = from;
            this.to = to;
            this.petal = petal;
            this.reach = reach;
        }

        /** How hard it hits, as a factor of her attack. */
        double factor() {
            return QueenBlows.factor(act);
        }
    }

    /** A petal that can be struck back, and where it is. */
    record Flying(Blow blow, double x, double z) {
    }

    private record Seen(double t, double x, double y, double z) {
    }

    private final List<Blow> blows = new ArrayList<>();
    /** Up to when each fighter has been looked at, and where they were then. */
    private final Map<UUID, Seen> seen = new HashMap<>();
    /** How far from the back of the room she is at a second of the fight. */
    private final DoubleUnaryOperator her;

    QueenBlows(DoubleUnaryOperator her) {
        this.her = her;
    }

    /** What the blows of an act do, as a factor of her attack (docs/queen.md of the mod). */
    static double factor(Act act) {
        return switch (act) {
            case BELLS -> .86;
            case FOLD -> 1.57;
            case GAZE -> 1.43;
            case STAR -> 1.14;
            case PETALS -> .57;
            case RING, RAIN, HANDS -> 1;
            case HORIZON -> 2.14;
            default -> 0;
        };
    }

    // ---- what there is ------------------------------------------------------------------

    /** Everything in an act that is known from its beginning. {@code rings} says whether rings come with the bells. */
    void begin(Act act, boolean rings, double since) {
        double end = since + act.seconds;
        for (double from : QueenActs.rings(act, rings)) {
            add(Act.RING, since, end, (t, x, y, z) -> ring(t - since, from, her.applyAsDouble(t), x, y, z));
        }
        switch (act) {
            case GAZE -> add(act, since, end, (t, x, y, z) -> gaze(t - since, her.applyAsDouble(t), x, z));
            case STAR -> {
                for (Figure figure : QueenActs.FIGURES) {
                    add(act, since, end, (t, x, y, z) -> QueenActs.burning(figure, t - since) > LINE_HURTS
                            && middle(x, z) < QueenActs.STAR_OUT && QueenActs.starGap(figure, x, z) < QueenActs.STAR_NEAR);
                }
            }
            case PETALS -> {
                for (Petal petal : QueenActs.PETALS) {
                    double from = since + petal.born() + QueenActs.PETAL_FLIES;
                    blows.add(new Blow(act, from, from + (QueenActs.PETAL_TO - QueenActs.PETAL_FROM) / petal.speed(), petal,
                            (t, x, y, z) -> petal(petal, t - since, x, y, z)));
                }
            }
            case RAIN -> {
                for (Star star : QueenActs.STARS) {
                    if (!star.aimed() && star.crystal() < 0) {
                        falls(act, since + star.from() + QueenActs.STAR_FALLS, star.x(), star.z(), QueenActs.STAR_REACH);
                    }
                }
            }
            case HORIZON -> moment(act, since + QueenActs.BANG,
                    (x, z) -> middle(x, z) > QueenActs.calmPlace(QueenActs.BANG));
            case HANDS -> {
                for (int i = 0; i < 3; i++) {
                    int hand = i;
                    add(act, since, end, (t, x, y, z) -> QueenActs.handsUp(t - since) > HAND_HURTS
                            && y < QueenActs.HAND_HIGH && QueenActs.handOver(hand, t - since, x, z));
                }
            }
            default -> {
            }
        }
    }

    /** Something comes down there at that moment. */
    void falls(Act act, double t, double x, double z, double reach) {
        moment(act, t, (atX, atZ) -> Math.hypot(atX - x, atZ - z) < reach);
    }

    private interface Spot {
        boolean holds(double x, double z);
    }

    private void moment(Act act, double t, Spot where) {
        add(act, t, t, (at, x, y, z) -> where.holds(x, z));
    }

    private void add(Act act, double from, double to, Reach reach) {
        blows.add(new Blow(act, from, to, null, reach));
    }

    private static double middle(double x, double z) {
        return Math.hypot(x - QueenActs.MIDDLE, z - QueenActs.MIDDLE);
    }

    private static boolean ring(double a, double from, double herZ, double x, double y, double z) {
        double r = QueenActs.ring(a, from);
        return r >= 0 && y < QueenActs.RING_HIGH && QueenActs.ringLeft(a, from) > RING_HURTS
                && Math.abs(Math.hypot(x - QueenActs.MIDDLE, z - herZ) - r) < QueenActs.RING_WIDE;
    }

    private static boolean gaze(double a, double herZ, double x, double z) {
        if (QueenActs.gazeOn(a) <= GAZE_HURTS) {
            return false;
        }
        double off = Math.atan2(x - QueenActs.MIDDLE, z - herZ) - QueenActs.gaze(a);
        return Math.abs(Math.atan2(Math.sin(off), Math.cos(off))) < QueenActs.gazeWide(a)
                && !QueenActs.behindPillar(QueenActs.MIDDLE, QueenActs.EYE_Y, herZ, x, CHEST, z);
    }

    private static boolean petal(Petal petal, double a, double x, double y, double z) {
        double out = petal.out(a);
        return out >= 0 && y < QueenActs.PETAL_HIGH
                && Math.hypot(x - petal.x(out), z - petal.z(out)) < QueenActs.PETAL_REACH;
    }

    // ---- looking ------------------------------------------------------------------------

    /**
     * Looks at a fighter who sees second {@code t} of the fight now and stands there. {@link Fighter#hit} is called for
     * every blow that met them on the way from where they were last seen.
     */
    void look(UUID who, double t, double x, double y, double z, Fighter fighter) {
        Seen last = seen.get(who);
        if (last == null || t <= last.t) {
            // Just come in, or their connection has become slower.
            seen.put(who, new Seen(last == null ? t : last.t, x, y, z));
            return;
        }
        seen.put(who, new Seen(t, x, y, z));
        List<Blow> near = new ArrayList<>();
        for (Blow blow : blows) {
            if (blow.from <= t && blow.to >= last.t && !blow.struck.contains(who)) {
                near.add(blow);
            }
        }
        int steps = near.isEmpty() ? 0 : (int) Math.ceil((t - last.t) / STEP);
        for (int i = 0; i < steps; i++) {
            double before = last.t + (t - last.t) * i / steps;
            double now = last.t + (t - last.t) * (i + 1) / steps;
            for (Blow blow : near) {
                boolean moment = blow.from == blow.to;
                double at = moment ? blow.from : now;
                if (blow.over || at < blow.from || at > blow.to || at <= before || at > now || blow.struck.contains(who)) {
                    continue;
                }
                double u = (at - last.t) / (t - last.t);
                if (blow.reach.over(at, last.x + (x - last.x) * u, last.y + (y - last.y) * u, last.z + (z - last.z) * u)
                        && (moment || fighter.open())) {
                    blow.struck.add(who);
                    fighter.hit(blow);
                }
            }
        }
    }

    /** Whoever is not among these is out of the fight for now: if they come back, nothing from before hits them. */
    void only(Set<UUID> fighters) {
        seen.keySet().retainAll(fighters);
    }

    // ---- what is gone -------------------------------------------------------------------

    /** The petals that somebody who sees that second can strike back. */
    List<Flying> calm(double t) {
        List<Flying> calm = new ArrayList<>();
        for (Blow blow : blows) {
            if (blow.petal != null && blow.petal.calm() && blow.from <= t && blow.to >= t) {
                double out = QueenActs.PETAL_FROM + blow.petal.speed() * (t - blow.from);
                calm.add(new Flying(blow, blow.petal.x(out), blow.petal.z(out)));
            }
        }
        return calm;
    }

    /** A petal that does not fly on. */
    void end(Blow blow) {
        blow.over = true;
        blows.remove(blow);
    }

    /** Forgets what was over before that second. */
    void forget(double t) {
        blows.removeIf(blow -> blow.to < t);
    }

    void clear() {
        blows.forEach(blow -> blow.over = true);
        blows.clear();
    }
}
