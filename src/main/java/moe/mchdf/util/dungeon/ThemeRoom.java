package moe.mchdf.util.dungeon;

import java.util.Arrays;

/**
 * A room as a {@link FloorTheme} draws it, before anything of it is in the world: 21×9×21 block states in
 * writing ("oak_log[axis=x]", without a namespace), plus a few names that are not blocks and become display
 * entities ({@link ThemeProps}). Nothing here touches the server, so a room can be drawn, looked at and thrown
 * away again ({@link ThemeKit#build} draws up to four and keeps the best).
 *
 * <p>Coordinates are the room's own: x and z 0 to 20 with the walls at 0 and 20, y 0 the floor and 8 the
 * ceiling, so 1..19 and 1..7 are free. The room may be put into the world turned by quarters ({@link #turn}),
 * so "north" here is only the side a theme calls that; the merchant's stall is always there.
 */
final class ThemeRoom {

    /** What a theme tells apart. A combat room is {@link #COMBAT}, or {@link #HARD} for the hard third of a floor. */
    enum Kind { START, COMBAT, HARD, TREASURE, SHOP, SECRET, BOSS }

    static final String AIR = "air";
    /** The sides: north, east, south, west. */
    static final char[] SIDES = {'n', 'e', 's', 'w'};
    private static final int SIZE = Room.SIZE;
    private static final int HEIGHT = Room.HEIGHT;
    private static final int MIDDLE = SIZE / 2;
    /** Each corner: x, z and the two ways into the room. */
    static final int[][] CORNERS = {{1, 1, 1, 1}, {19, 1, -1, 1}, {1, 19, 1, -1}, {19, 19, -1, -1}};

    final Kind kind;
    /** How strongly the boss is felt here, 0 to 1: a little in the start room, more in harder rooms. */
    final double k;
    final int gx;
    final int gz;
    /** Sides with an open doorway, as letters of {@link #SIDES}. */
    final String doors;
    /** Sides whose doorway is still wall. */
    final String hidden;
    /** The side whose doorway leads to the boss, or a space. */
    final char bossSide;
    /** The side opposite the way in: a theme's big piece stands there. */
    final char back;
    /** Quarters clockwise from here to the world. */
    int turn;
    /** How much decoration has no place because of a doorway ({@link #fits}). */
    int missed;
    private final String[] cells = new String[SIZE * SIZE * HEIGHT];

    ThemeRoom(Kind kind, double k, int gx, int gz, String doors, String hidden, char bossSide) {
        this.kind = kind;
        this.k = k;
        this.gx = gx;
        this.gz = gz;
        this.doors = doors;
        this.hidden = hidden;
        this.bossSide = bossSide;
        this.back = door('w') ? 'e' : door('e') ? 'w' : door('s') ? 'n' : door('n') ? 's' : 'e';
        Arrays.fill(cells, AIR);
    }

    /** A combat room of any grade. */
    boolean combat() {
        return kind == Kind.COMBAT || kind == Kind.HARD;
    }

    // ---- blocks by coordinates ----------------------------------------------------------

    private static boolean outside(int x, int y, int z) {
        return x < 0 || z < 0 || y < 0 || x >= SIZE || z >= SIZE || y >= HEIGHT;
    }

    void set(int x, int y, int z, String state) {
        if (!outside(x, y, z)) {
            cells[(y * SIZE + z) * SIZE + x] = state;
        }
    }

    /** "out" beyond the room. */
    String get(int x, int y, int z) {
        return outside(x, y, z) ? "out" : cells[(y * SIZE + z) * SIZE + x];
    }

    boolean air(int x, int y, int z) {
        return get(x, y, z).equals(AIR);
    }

    /** Only where there is nothing yet. */
    void add(int x, int y, int z, String state) {
        if (air(x, y, z)) {
            set(x, y, z, state);
        }
    }

    // ---- blocks along a wall ------------------------------------------------------------

    static char opposite(char side) {
        return switch (side) {
            case 'n' -> 's';
            case 's' -> 'n';
            case 'e' -> 'w';
            default -> 'e';
        };
    }

    /** The side to the right of someone facing that wall. */
    static char right(char side) {
        return switch (side) {
            case 'n' -> 'e';
            case 'e' -> 's';
            case 's' -> 'w';
            default -> 'n';
        };
    }

    static int dx(char side) {
        return side == 'e' ? 1 : side == 'w' ? -1 : 0;
    }

    static int dz(char side) {
        return side == 's' ? 1 : side == 'n' ? -1 : 0;
    }

    static String name(char side) {
        return switch (side) {
            case 'n' -> "north";
            case 'e' -> "east";
            case 's' -> "south";
            default -> "west";
        };
    }

    /**
     * A place by a wall, as x and z: {@code along} -10..10 to the right as one faces that wall, {@code depth} 0
     * the wall itself and 1 the first free block.
     */
    static int[] on(char side, int along, int depth) {
        char right = right(side);
        return new int[]{MIDDLE + dx(side) * (MIDDLE - depth) + dx(right) * along,
                MIDDLE + dz(side) * (MIDDLE - depth) + dz(right) * along};
    }

    /**
     * Fills in the directions of a state for something at that wall: {in} faces into the room, {out} into the
     * wall, {left} and {right} as one faces the wall, {axis} runs along the wall and {thru} through it, {look}
     * is the rotation of a head on the floor that looks into the room.
     */
    static String say(char side, String state) {
        if (state.indexOf('{') < 0) {
            return state;
        }
        boolean alongX = side == 'n' || side == 's';
        String look = switch (side) {
            case 's' -> "0";
            case 'w' -> "4";
            case 'n' -> "8";
            default -> "12";
        };
        return state.replace("{in}", name(opposite(side))).replace("{out}", name(side)).replace("{look}", look)
                .replace("{right}", name(right(side))).replace("{left}", name(opposite(right(side))))
                .replace("{axis}", alongX ? "x" : "z").replace("{thru}", alongX ? "z" : "x");
    }

    /** Puts a block at a place by a wall ({@link #on}), its directions filled in ({@link #say}). */
    void put(char side, int along, int depth, int y, String state) {
        int[] at = on(side, along, depth);
        set(at[0], y, at[1], say(side, state));
    }

    /** Like {@link #put}, only where there is nothing yet. */
    void hang(char side, int along, int depth, int y, String state) {
        int[] at = on(side, along, depth);
        add(at[0], y, at[1], say(side, state));
    }

    boolean isAir(char side, int along, int depth, int y) {
        int[] at = on(side, along, depth);
        return air(at[0], y, at[1]);
    }

    // ---- doors --------------------------------------------------------------------------

    boolean door(char side) {
        return doors.indexOf(side) >= 0;
    }

    boolean hides(char side) {
        return hidden.indexOf(side) >= 0;
    }

    boolean free(char side, int along) {
        return free(side, along, 0);
    }

    /** Whether something {@code half} blocks wide to each side of {@code along} stands clear of a doorway there. */
    boolean free(char side, int along, int half) {
        return !door(side) && !hides(side) || Math.abs(along) - half > 2;
    }

    /**
     * For a big piece in a wall that is whole or not there at all: whether {@code from} to {@code to} along the
     * wall is clear of its doorway. If not, that counts against this way of turning the room ({@link #missed}).
     */
    boolean fits(char side, int from, int to) {
        if (!door(side) && !hides(side) || from > 1 || to < -1) {
            return true;
        }
        missed += (to - from + 1) * 4;
        return false;
    }

    /** Distance from the walls, 0 right beside them. */
    static int edge(int x, int z) {
        return Math.min(Math.min(x, z), Math.min(20 - x, 20 - z)) - 1;
    }

    /** Whether a floor block lies in the way from a door to the middle. */
    boolean path(int x, int z) {
        boolean midX = Math.abs(x - 10) < 2;
        boolean midZ = Math.abs(z - 10) < 2;
        return midX && (door('n') && z <= 10 || door('s') && z >= 10)
                || midZ && (door('w') && x <= 10 || door('e') && x >= 10);
    }

    // ---- chance -------------------------------------------------------------------------

    /** The same number from 0 to 1 for the same arguments, always. */
    static double chance(double x, double y, double z) {
        double value = StrictMath.sin(x * 127.1 + y * 311.7 + z * 74.7 + 1.3) * 43758.5453;
        return value - Math.floor(value);
    }

    /** {@link #chance} smoothed over the plane: patches instead of single blocks. */
    static double patches(double x, double y, double z) {
        double x0 = Math.floor(x);
        double y0 = Math.floor(y);
        double u = smooth(x - x0);
        double v = smooth(y - y0);
        return lerp(lerp(chance(x0, y0, z), chance(x0 + 1, y0, z), u),
                lerp(chance(x0, y0 + 1, z), chance(x0 + 1, y0 + 1, z), u), v);
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    double hash(double a) {
        return hash(a, 0, 0);
    }

    double hash(double a, double b) {
        return hash(a, b, 0);
    }

    /** A number from 0 to 1 that belongs to these arguments in this room of the grid. */
    double hash(double a, double b, double c) {
        return chance(a + gx * 37 + 5, b + gz * 91 + 3, c);
    }

    /** {@link #patches} across the floor's rooms. */
    double noise(double x, double z, double scale, double seed) {
        return patches((x + gx * SIZE) * scale, (z + gz * SIZE) * scale, seed);
    }

    /** A number in a state: whole numbers without a fraction. */
    static String num(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    // ---- a block of the shell -----------------------------------------------------------

    /** One block of the walls, the floor or the ceiling, with everything a theme goes by to choose it. */
    static final class Cell {
        final ThemeRoom room;
        final double k;
        final int x;
        final int y;
        final int z;
        /** Three numbers from 0 to 1, different for every block. */
        final double n;
        final double n2;
        final double n3;
        /** Patches with ragged edges, 0 to 1. */
        final double p;

        // Walls only.
        /** The side of the wall. */
        final char side;
        /** -10..10 to the right as one faces the wall. */
        final int along;
        /** Height above the floor, 0 to 6 (the rows under and over the wall count as the nearest). */
        final int row;
        final boolean corner;
        /** Level with the floor, level with the ceiling. */
        final boolean under;
        final boolean over;
        /** For the blocks round a doorway: the lintel, and whether the doorway leads to the boss or out of its room. */
        final boolean top;
        final boolean boss;

        // Floor and ceiling only.
        /** Distance from the walls, 0 right beside them. */
        final int edge;
        /** Distance from the middle, straight and along x and z. */
        final double far;
        final int dx;
        final int dz;
        /** In the way from a door to the middle. */
        final boolean path;
        /** One of the 25 places of the ceiling where a light can hang. */
        final boolean lamp;

        /** {@code drawn}: the height the chance numbers are taken at (the ceiling has the floor's). */
        Cell(ThemeRoom room, int x, int y, int z, int drawn) {
            this.room = room;
            this.k = room.k;
            this.x = x;
            this.y = y;
            this.z = z;
            this.n = room.hash(x, drawn, z);
            this.n2 = room.hash(x + 50, drawn, z);
            this.n3 = room.hash(x, drawn + 50, z);
            this.p = patches((x + room.gx * SIZE) * .33 + drawn * .21,
                    (z + room.gz * SIZE) * .33 + drawn * .27, 7) * .7
                    + room.hash(x, drawn, z + 9) * .3;
            this.side = z == 0 ? 'n' : z == 20 ? 's' : x == 0 ? 'w' : x == 20 ? 'e' : ' ';
            boolean wall = side != ' ';
            this.along = wall ? (x - MIDDLE) * ThemeRoom.dx(right(side)) + (z - MIDDLE) * ThemeRoom.dz(right(side)) : 0;
            this.row = Math.clamp(y - 1, 0, 6);
            this.corner = wall && Math.abs(along) == MIDDLE;
            this.under = y == 0;
            this.over = y == HEIGHT - 1;
            this.top = y == 4;
            this.boss = wall && (room.bossSide == side || room.kind == Kind.BOSS);
            this.edge = edge(x, z);
            this.dx = x - MIDDLE;
            this.dz = z - MIDDLE;
            this.far = StrictMath.hypot(dx, dz);
            this.path = !wall && room.path(x, z);
            this.lamp = x % 4 == 2 && z % 4 == 2;
        }

        // Shapes for the floor and the ceiling of a boss room.

        /** Every second one of the 25 lamps: the 13 that light a boss room. */
        boolean bossLamp() {
            return lamp && (x + z) % 8 == 4;
        }

        /** Distance from the middle in squares, and in diamonds. */
        int square() {
            return Math.max(Math.abs(dx), Math.abs(dz));
        }

        int diamond() {
            return Math.abs(dx) + Math.abs(dz);
        }

        double angle() {
            return StrictMath.atan2(dz, dx);
        }

        /** Distance from the nearest of {@code n} rays that start in the middle, the first at the angle {@code turn}. */
        double ray(int n, double turn) {
            double off = mod(angle() - turn + Math.PI / n, 2 * Math.PI / n) - Math.PI / n;
            return Math.abs(StrictMath.sin(off)) * far;
        }

        /** The axis of something that lies round the middle. */
        char lies() {
            return Math.abs(dx) > Math.abs(dz) ? 'z' : 'x';
        }
    }

    /** The remainder that is never negative. */
    static int mod(int a, int b) {
        return Math.floorMod(a, b);
    }

    static double mod(double a, double b) {
        return ((a % b) + b) % b;
    }
}
