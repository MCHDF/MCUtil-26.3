package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.QueenActs;

import java.util.ArrayList;
import java.util.List;

/**
 * The twelve crystals in the crown of the Queen of the Void ({@link BossVoidQueen}). One that falls sticks in the floor
 * for a while, where it can be struck, and then finds its way home; only from there it can fall again. Like
 * {@link QueenBlows} this knows nothing of the server.
 */
final class QueenCrown {

    /** A crystal that sticks in the floor. */
    record Standing(int hour, double x, double z) {
    }

    private static final class Crystal {
        private double x;
        private double z;
        /** From when to when it can be struck. While it crumbles it still can: some see it whole a little longer. */
        private double sticks;
        private double gone;
        /** When it is in the crown again. */
        private double home;
    }

    private final Crystal[] crystals = new Crystal[QueenActs.HOURS];

    QueenCrown() {
        for (int i = 0; i < crystals.length; i++) {
            crystals[i] = new Crystal();
        }
    }

    /** Whether the crystal is in the crown, so that it can fall. */
    boolean holds(int hour, double t) {
        return t >= crystals[hour].home;
    }

    /** It strikes the floor at {@code lands} and stays that long. */
    void falls(int hour, double x, double z, double lands, double stays) {
        Crystal crystal = crystals[hour];
        crystal.x = x;
        crystal.z = z;
        crystal.sticks = lands;
        crystal.gone = lands + stays + QueenActs.CRUMBLES;
        crystal.home = crystal.gone + QueenActs.HOMEWARD;
    }

    /** Somebody has struck it at that second, and it flies back to her. */
    void back(int hour, double t) {
        Crystal crystal = crystals[hour];
        crystal.gone = crystal.sticks;
        crystal.home = t + QueenActs.BACK + QueenActs.AWAY + QueenActs.HOMEWARD;
    }

    /** When the crystal is in the crown again. */
    double home(int hour) {
        return crystals[hour].home;
    }

    /** All of them go home at once. */
    void recall(double t) {
        for (Crystal crystal : crystals) {
            crystal.gone = crystal.sticks;
            crystal.home = Math.min(crystal.home, t + QueenActs.HOMEWARD);
        }
    }

    /** Those that somebody who sees that second can strike. */
    List<Standing> standing(double t) {
        List<Standing> standing = new ArrayList<>();
        for (int i = 0; i < crystals.length; i++) {
            Crystal crystal = crystals[i];
            if (t >= crystal.sticks && t < crystal.gone) {
                standing.add(new Standing(i, crystal.x, crystal.z));
            }
        }
        return standing;
    }
}
