package moe.mchdf.util.dungeon;

/**
 * A swing of a weapon in the room of the Queen of the Void ({@link BossVoidQueen}): where somebody stands, how high their
 * eyes are above the floor and which way they look, all in the places of her room. The client knows nothing of what can
 * be struck there, so what a swing meets is worked out here.
 */
record QueenSwing(double x, double z, double eyes, double lookX, double lookY, double lookZ) {

    /** A crystal in the floor is met here above its foot; a petal flies about this high. */
    private static final double CRYSTAL_Y = 1.3;
    private static final double PETAL_Y = 1.05;

    /** How far it is along the ground. */
    double gap(double toX, double toZ) {
        return Math.hypot(toX - x, toZ - z);
    }

    /** Whether it meets a crystal that sticks in the floor there (or anything else of that size). */
    boolean meetsCrystal(double toX, double toZ) {
        return gap(toX, toZ) < 3.3 && meets(toX, CRYSTAL_Y, toZ, 3.9, .55);
    }

    /** Whether it meets a petal over that place. Petals are quick, so it need not be looked at as closely. */
    boolean meetsPetal(double toX, double toZ) {
        return gap(toX, toZ) < 3.7 && meets(toX, PETAL_Y, toZ, 4.2, .2);
    }

    /** Whether it goes towards the wall with the crack, for somebody inside the box. */
    boolean towardsHer() {
        return lookZ < -.6;
    }

    /** Whether a place is nearer than {@code far} to the eyes, and its direction so near to that of the look. */
    private boolean meets(double toX, double toY, double toZ, double far, double cosine) {
        double dx = toX - x;
        double dy = toY - eyes;
        double dz = toZ - z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return length < far && dx * lookX + dy * lookY + dz * lookZ > cosine * length;
    }
}
