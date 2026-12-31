package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/** 꺼지지 않는 화로: a fortress with lava behind bars, and eyes in its walls that open the nearer the watcher. */
final class ThemeFlameWatcher extends FloorTheme {

    private static final String BRICKS = "nether_bricks";
    private static final String CRACKED = "cracked_nether_bricks";
    private static final String CHISELED = "chiseled_nether_bricks";
    private static final String RED_BRICKS = "red_nether_bricks";
    private static final String BLACK_BRICKS = "polished_blackstone_bricks";
    private static final String BLACK_CHISELED = "chiseled_polished_blackstone";
    /** The lashes and the slit of an eye. */
    private static final String LASH = "black_concrete";
    private static final String CHAIN = "iron_chain[axis=y]";
    private static final String BARREL = "barrel[facing=up]";
    /** How far the floating rods lean, one after the other. */
    private static final int[] LEANS = {12, -16, 6, -8};

    /** How far the eyes in the walls are open. */
    private enum Lid { SHUT, HALF, WIDE }

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return BRICKS;
        }
        if (c.corner) {
            return BLACK_BRICKS;
        }
        if (c.row == 0) {
            return c.n < .4 ? BLACK_BRICKS : "blackstone";
        }
        if (c.row == 6) {
            return c.along % 2 != 0 ? CHISELED : RED_BRICKS;
        }
        if (c.row == 5) {
            return RED_BRICKS;
        }
        return c.n < .14 ? RED_BRICKS : c.n < .24 ? CRACKED : BRICKS;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (!c.boss) {
            return c.top && c.along == 0 ? BLACK_CHISELED : BLACK_BRICKS;
        }
        if (c.top && c.along == 0) {
            return "shroomlight";
        }
        return c.top && Math.abs(c.along) == 1 ? LASH : "magma_block";
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .3 ? CRACKED : BRICKS;
        }
        if (c.edge == 1) {
            return "polished_blackstone";
        }
        String drawn = c.room.combat() ? ring(c) : floorEye(c);
        if (drawn != null) {
            return drawn;
        }
        if (c.path && c.room.combat()) {
            return c.n < .85 ? "polished_blackstone" : "polished_deepslate";
        }
        return c.p > .62 ? "blackstone" : c.n < .12 ? "cracked_polished_blackstone_bricks" : BLACK_BRICKS;
    }

    /** A ring round the middle where there is a fight, or null beside it. */
    private static @Nullable String ring(ThemeRoom.Cell c) {
        return c.far > 3.2 && c.far < 4.3 || c.far < 1.2 ? "polished_deepslate" : null;
    }

    /** An eye in the floor of the quiet rooms, or null beside it. */
    private static @Nullable String floorEye(ThemeRoom.Cell c) {
        if (c.dx == 0 && Math.abs(c.dz) < 3) {
            return BLACK_CHISELED;
        }
        if (c.far < 2.6) {
            return "polished_blackstone";
        }
        if (c.far < 3.6) {
            return "polished_deepslate";
        }
        double lid = Math.abs(c.dz) - (5.2 - c.dx * c.dx * .12);
        return lid > -1 && lid < .4 && Math.abs(c.dx) < 7.5 ? "polished_deepslate" : null;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.x % 4 == 2) {
            return BLACK_BRICKS;
        }
        if (c.z % 6 == 3) {
            return RED_BRICKS;
        }
        return c.n < .25 ? CRACKED : BRICKS;
    }

    // Flames painted up the walls, and the watcher's eye across the whole floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || c.row == 6) {
            return CHISELED;
        }
        if (c.row == 0) {
            return RED_BRICKS;
        }
        double tongue = StrictMath.pow(Math.abs(StrictMath.cos(c.along * Math.PI / 5)), 1.7);
        double high = .9 + 3.1 * tongue + ThemeRoom.chance(c.along, c.side, 0) * 1.3;
        if (c.row > high) {
            return "black_terracotta";
        }
        return c.row > high - 1.3 ? RED_BRICKS : c.row > high - 3 ? "orange_terracotta" : "yellow_terracotta";
    }

    @Override
    String bossFrame(ThemeRoom.Cell c) {
        return c.top && c.along == 0 ? "shroomlight" : BLACK_CHISELED;
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return RED_BRICKS;
        }
        int x = Math.abs(c.dx);
        int z = Math.abs(c.dz);
        // How far the lids stand from the slit at this point along it.
        double lid = 5.6 * Math.sqrt(Math.max(0, 1 - StrictMath.pow(z / 8.4, 1.6)));
        if (z <= 8 && Math.abs(x - lid) < .6 + .02 * z) {
            return "yellow_terracotta";
        }
        if (x < lid) {
            return c.far >= 3.4 ? "black_terracotta" : x == 0 ? "black_concrete" : "orange_terracotta";
        }
        return (c.x + c.z) % 2 != 0 ? "polished_deepslate" : "black_terracotta";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        return c.bossLamp() ? "shroomlight" : c.x % 4 == 0 || c.z % 4 == 0 ? CHISELED : RED_BRICKS;
    }

    @Override
    String hiddenDoor() {
        return CRACKED;
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return CHISELED;
    }

    @Override
    Stall stall() {
        return new Stall("crimson_planks", "crimson_fence", "orange_wool", "black_wool", "lantern", BARREL);
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y == 1 || y == 7 ? BLACK_CHISELED : y == 4 ? "magma_block"
                    : y % 2 != 0 ? BLACK_BRICKS : "polished_blackstone");
        }
        for (char side : ThemeRoom.SIDES) {
            r.set(x + ThemeRoom.dx(side), 7, z + ThemeRoom.dz(side),
                    "nether_brick_stairs[facing=" + ThemeRoom.name(ThemeRoom.opposite(side)) + ",half=top]");
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, BRICKS);
        r.set(x, 2, z, i == 0 || i == 3 ? CHISELED
                : "nether_brick_fence[" + (axis == 'x' ? "east=true,west=true" : "north=true,south=true") + "]");
    }

    @Override
    void dress(ThemeRoom r) {
        Lid lid = r.k < .25 ? Lid.SHUT : r.k < .55 ? Lid.HALF : Lid.WIDE;
        for (char s : ThemeRoom.SIDES) {
            if (r.kind == ThemeRoom.Kind.SHOP && s == 'n') {
                continue;
            }
            furnace(r, s, -1);
            furnace(r, s, 1);
            // The eye in the middle of the wall, or above the doorway if there is one.
            if (!r.door(s) && !r.hides(s)) {
                eye(r, s, false, lid);
                for (int along = -2; along <= 2; along++) {
                    r.hang(s, along, 1, 1, Math.abs(along) == 2 ? "polished_blackstone_brick_wall[up=true]"
                            : "nether_brick_stairs[facing={out}]");
                }
            } else if (lid != Lid.SHUT || r.kind == ThemeRoom.Kind.START) {
                eye(r, s, true, lid);
            }
        }
        for (int[] corner : ThemeRoom.CORNERS) {
            cornerFire(r, corner[0], corner[1], corner[2], corner[3]);
        }
        basin(r, 10, 10);
        for (int[] at : new int[][]{{4, 10}, {16, 10}, {10, 4}, {10, 16}}) {
            hangingLantern(r, at[0], at[1]);
        }
        rods(r);
        switch (r.kind) {
            case START -> {
                for (int along = -3; along <= 3; along += 6) {
                    r.hang('w', along, 1, 1, "netherrack");
                    r.hang('w', along, 1, 2, "fire");
                }
            }
            case TREASURE -> {
                for (int along = -1; along <= 1; along++) {
                    r.put(r.back, along, 1, 1, along == 0 ? "chest[facing={in}]" : BLACK_CHISELED);
                }
                for (int along = -2; along <= 2; along += 4) {
                    r.put(r.back, along, 1, 1, "netherrack");
                    r.put(r.back, along, 1, 2, "fire");
                }
            }
            case SHOP -> {
                for (char s : new char[]{'s', 'w'}) {
                    r.hang(s, -3, 1, 1, BARREL);
                    r.hang(s, 3, 1, 1, BARREL);
                }
            }
            default -> {
            }
        }
    }

    /** Two pilasters on one half ({@code g}, -1 or 1) of a wall, and between them lava behind bars. */
    private static void furnace(ThemeRoom r, char s, int g) {
        for (int along = 4; along <= 8; along += 4) {
            for (int y = 1; y <= 7; y++) {
                r.hang(s, g * along, 1, y, y == 7 ? BLACK_CHISELED : y == 4 ? RED_BRICKS : BLACK_BRICKS);
            }
        }
        for (int y = 2; y <= 5; y++) {
            r.put(s, g * 5, 0, y, BRICKS);
            r.put(s, g * 6, 0, y, "lava");
            r.put(s, g * 7, 0, y, BRICKS);
            r.hang(s, g * 6, 1, y, "iron_bars[{left}=true,{right}=true]");
        }
        for (int along = 5; along <= 7; along += 2) {
            r.hang(s, g * along, 1, 1, "nether_brick_stairs[facing={out}]");
            r.hang(s, g * along, 1, 6, "nether_brick_stairs[facing={out},half=top]");
        }
        r.hang(s, g * 6, 1, 1, BRICKS);
        r.hang(s, g * 6, 1, 6, BRICKS);
    }

    /** An eye in the wall, five wide and three high: in the middle of it, or higher up over a doorway. */
    private static void eye(ThemeRoom r, char s, boolean overDoor, Lid lid) {
        int middle = overDoor ? 6 : 4;
        for (int i = -2; i <= 2; i++) {
            int off = Math.abs(i);
            if (lid == Lid.SHUT) {
                r.put(s, i, 0, off == 2 ? middle + 1 : middle, LASH);
                continue;
            }
            for (int j = -1; j <= 1; j++) {
                String part = lid == Lid.HALF && j != 0 ? halfLid(off, j, overDoor) : openEye(off, j, overDoor);
                if (part != null) {
                    r.put(s, i, 0, middle + j, part);
                }
            }
        }
    }

    /** The lids of a half open eye, {@code off} blocks beside its slit; over a doorway there is only the upper one. */
    private static @Nullable String halfLid(int off, int j, boolean overDoor) {
        return j > 0 || !overDoor && off < 2 ? LASH : null;
    }

    /** An open eye {@code off} blocks beside its slit; null leaves the wall as it is. */
    private static @Nullable String openEye(int off, int j, boolean overDoor) {
        if (off == 0 || off == 2 && j == 0) {
            return LASH;
        }
        if (off == 1) {
            return j == 0 ? "shroomlight" : "yellow_concrete";
        }
        // Over a doorway the upper corners are in the top row of the wall, which keeps its pattern.
        return overDoor && j > 0 ? null : RED_BRICKS;
    }

    /** A bowl of fire in a corner, a step to each side. */
    private static void cornerFire(ThemeRoom r, int x, int z, int dx, int dz) {
        if (!r.air(x, 1, z)) {
            return;
        }
        r.set(x, 1, z, BLACK_BRICKS);
        r.set(x, 2, z, "netherrack");
        r.set(x, 3, z, "fire");
        r.add(x + dx, 1, z, "polished_blackstone_brick_stairs[facing=" + (dx > 0 ? "west" : "east") + "]");
        r.add(x, 1, z + dz, "polished_blackstone_brick_stairs[facing=" + (dz > 0 ? "north" : "south") + "]");
    }

    /** A bowl of fire that hangs from the ceiling, 3x3, on a chain at each corner. */
    private static void basin(ThemeRoom r, int x, int z) {
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                r.set(x + i, 5, z + j, i == 0 && j == 0 ? "netherrack" : "nether_brick_slab[type=top]");
                if (i != 0 && j != 0) {
                    r.add(x + i, 6, z + j, CHAIN);
                    r.add(x + i, 7, z + j, CHAIN);
                }
            }
        }
        r.set(x, 6, z, "fire");
    }

    /** A lantern on one or two links of chain. */
    private static void hangingLantern(ThemeRoom r, int x, int z) {
        int links = 1 + (int) Math.floor(r.hash(x, z) * 2);
        for (int i = 0; i < links; i++) {
            r.add(x, 7 - i, z, CHAIN);
        }
        r.add(x, 7 - links, z, "lantern[hanging=true]");
    }

    /** Rods of the watcher hang in the air in a ring, more of them the nearer it is. */
    private static void rods(ThemeRoom r) {
        int rods = (int) Math.round((r.k - .25) * 14);
        for (int i = 0; i < rods; i++) {
            double angle = (double) i / rods * Math.PI * 2 + .4;
            int x = (int) Math.round(10 + StrictMath.cos(angle) * 7.2);
            int z = (int) Math.round(10 + StrictMath.sin(angle) * 7.2);
            r.add(x, 5 + i % 2, z, "blaze_rod[size=2,lean=" + LEANS[i % 4] + ",rotation=" + i % 8 + "]");
        }
    }
}
