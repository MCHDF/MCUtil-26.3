package moe.mchdf.util.dungeon;

/** The four sides of a room; a door sits in the middle of a side. */
enum Dir {
    NORTH(0, -1), EAST(1, 0), SOUTH(0, 1), WEST(-1, 0);

    final int dx;
    final int dz;

    Dir(int dx, int dz) {
        this.dx = dx;
        this.dz = dz;
    }

    Dir opposite() {
        return values()[(ordinal() + 2) % 4];
    }
}
