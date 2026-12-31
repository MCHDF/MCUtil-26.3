package moe.mchdf.util.dungeon;

/** 심장이 뛰는 고대 도시: a city of deepslate with paths of wool that swallow the steps, eaten by sculk that climbs its walls the nearer the warden. */
final class ThemeDeepWarden extends FloorTheme {

    private static final String POLISHED = "polished_deepslate";
    private static final String CHISELED = "chiseled_deepslate";
    private static final String TILES = "deepslate_tiles";
    private static final String BRICKS = "deepslate_bricks";
    private static final String REINFORCED = "reinforced_deepslate";
    private static final String STEP = "deepslate_tile_stairs[facing={out}]";
    private static final String SCULK = "sculk";
    private static final String SENSOR = "sculk_sensor";
    private static final String SHRIEKER = "sculk_shrieker";
    private static final String CATALYST = "sculk_catalyst";
    private static final String GRAY_WOOL = "gray_wool";
    private static final String CYAN_WOOL = "cyan_wool";
    /** The lamps over the paths: x, z and how many links their chain has. */
    private static final int[][] LAMPS = {{6, 10, 1}, {14, 10, 2}, {10, 6, 2}, {10, 14, 1}};

    // ---- walls, floor and ceiling -------------------------------------------------------

    /** How high the sculk has climbed at that place of the wall. */
    private static double grown(ThemeRoom.Cell c) {
        double patch = ThemeRoom.patches(c.along * .42 + 30, c.room.gx * 9 + c.room.gz * 5 + c.side, 3);
        return (patch * 7.2 - 2.2) * (.35 + c.k * .95) + c.n * 1.1;
    }

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return TILES;
        }
        if (c.row < grown(c)) {
            return SCULK;
        }
        if (c.corner || c.row == 0) {
            return POLISHED;
        }
        if (c.row == 5) {
            return c.along % 3 == 0 ? CHISELED : BRICKS;
        }
        if (c.row == 6) {
            return "cobbled_deepslate";
        }
        return c.n < .13 ? "cracked_deepslate_tiles" : c.n < .3 ? BRICKS : TILES;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return c.boss ? REINFORCED : c.top && c.along == 0 ? CHISELED : POLISHED;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        // Sculk creeps in from the walls, but not over the doorsteps.
        double creep = c.edge + ThemeRoom.patches(c.x * .5 + 3, c.z * .5 + 9, c.room.gx + c.room.gz * 3) * 2.2;
        if (creep < .5 + c.k * 1.7 && !(c.path && c.edge < 2)) {
            return SCULK;
        }
        // Grey wool that swallows the steps, edged with light stone.
        int off = Math.min(Math.abs(c.dx), Math.abs(c.dz));
        if (c.path || c.far < 2.3) {
            if (off == 1 && c.far > 2.3) {
                return c.n < .82 ? "light_gray_wool" : POLISHED;
            }
            return GRAY_WOOL;
        }
        if (off == 2 || c.far < 3.4) {
            return POLISHED;
        }
        return c.p > .66 ? "cobbled_deepslate" : c.n < .14 ? "cracked_deepslate_bricks" : BRICKS;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        double patch = ThemeRoom.patches(c.x * .33 + c.room.gx * 7, c.z * .33 + c.room.gz * 11, 5);
        if (patch > .92 - c.k * .5) {
            return SCULK;
        }
        return c.x % 5 == 0 || c.z % 5 == 0 ? POLISHED : TILES;
    }

    // The hall lined with wool against every sound, before the sculk finds it: a sound runs along the walls, rings
    // over the floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || ThemeRoom.mod(c.along, 5) == 0) {
            return c.row == 0 || c.row == 6 ? CHISELED : POLISHED;
        }
        if (c.row == 0) {
            return POLISHED;
        }
        if (c.row == 6) {
            return "dark_oak_planks";
        }
        long swing = Math.round(2.3 * Math.abs(StrictMath.sin(c.along * .62 + .5)));
        return Math.abs(c.row - 3) <= swing && c.along % 2 != 0 ? CYAN_WOOL : GRAY_WOOL;
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return POLISHED;
        }
        double f = c.far;
        if (f < 1.3 || f >= 2.6 && f < 3.6 || f >= 7.4 && f < 8.4) {
            return CYAN_WOOL;
        }
        return f >= 5 && f < 6 ? "light_gray_wool" : GRAY_WOOL;
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        return c.bossLamp() ? "sea_lantern" : c.x % 4 == 0 || c.z % 4 == 0 ? "dark_oak_planks" : GRAY_WOOL;
    }

    @Override
    String hiddenDoor() {
        return "cracked_deepslate_tiles";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return CHISELED;
    }

    @Override
    Stall stall() {
        return new Stall("dark_oak_planks", "dark_oak_fence", CYAN_WOOL, GRAY_WOOL, "soul_lantern", "barrel[facing=up]");
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        r.set(x, 1, z, SCULK);
        r.set(x, 2, z, r.hash(x, z) < .6 ? SCULK : POLISHED);
        for (int y = 3; y <= 6; y++) {
            r.set(x, y, z, y == 5 ? CHISELED : POLISHED);
        }
        r.set(x, 7, z, REINFORCED);
        for (char side : ThemeRoom.SIDES) {
            r.set(x + ThemeRoom.dx(side), 7, z + ThemeRoom.dz(side),
                    "deepslate_tile_stairs[facing=" + ThemeRoom.name(ThemeRoom.opposite(side)) + ",half=top]");
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i == 1 ? SCULK : BRICKS);
        r.set(x, 2, z, i == 0 ? CHISELED : i == 2 ? TILES : "deepslate_tile_slab");
    }

    /** A buttress against the wall; the inner ones are thinner and hold a lamp on an arm. */
    private static void buttress(ThemeRoom r, char s, int along, boolean inner) {
        r.hang(s, along, 1, 1, POLISHED);
        for (int y = 2; y <= 5; y++) {
            r.hang(s, along, 1, y, inner ? "deepslate_brick_wall[up=true]" : TILES);
        }
        r.hang(s, along, 1, 6, BRICKS);
        r.hang(s, along, 1, 7, CHISELED);
        if (inner) {
            r.hang(s, along, 2, 7, "deepslate_tile_stairs[facing={out},half=top]");
            r.hang(s, along, 2, 6, "soul_lantern[hanging=true]");
        }
    }

    /** What grows between the two buttresses of one half of a wall ({@code g}: -1 the left, 1 the right). */
    private static void growth(ThemeRoom r, char s, int g) {
        double h = r.hash(g * 6, s, 2);
        if (h < r.k * .9) {
            r.hang(s, g * 6, 1, 1, SCULK);
            r.hang(s, g * 6, 1, 2, h < r.k * .45 ? SHRIEKER : SENSOR);
        } else {
            r.hang(s, g * 6, 1, 1, CHISELED);
            r.hang(s, g * 6, 1, 2, h < .75 ? "candle[candles=3,lit=true]" : "gray_candle[candles=2,lit=true]");
        }
        for (int off = 5; off <= 7; off += 2) {
            r.hang(s, g * off, 1, 1, r.k > .5 ? SCULK : STEP);
            if (r.k > .6 && r.hash(off, g, s) < .5) {
                r.hang(s, g * off, 1, 2, SENSOR);
            }
        }
        // Veins above where the sculk ends.
        for (int off = 5; off <= 7; off++) {
            for (int y = 3; y <= 6; y++) {
                if (r.hash(g * off, y, s) < r.k * .7) {
                    r.hang(s, g * off, 1, y, "sculk_vein[{out}=true]");
                }
            }
        }
    }

    /** A blind arch in the middle of a wall: a frame round the place of a statue that the sculk has taken. */
    private static void arch(ThemeRoom r, char s) {
        for (int y = 1; y <= 4; y++) {
            r.hang(s, -2, 1, y, REINFORCED);
            r.hang(s, 2, 1, y, REINFORCED);
        }
        for (int along = -2; along <= 2; along++) {
            r.hang(s, along, 1, 5, REINFORCED);
        }
        for (int along = -1; along <= 1; along++) {
            r.hang(s, along, 1, 1, SCULK);
            for (int y = 2; y <= 4; y++) {
                r.put(s, along, 0, y, SCULK);
            }
        }
        if (r.k > .35) {
            r.hang(s, 0, 1, 2, CATALYST);
        } else {
            r.hang(s, 0, 1, 2, CHISELED);
            r.hang(s, 0, 1, 3, "soul_lantern");
        }
        for (int along = -1; along <= 1; along += 2) {
            r.hang(s, along, 1, 2, r.k > .5 ? SHRIEKER : "candle[candles=2,lit=true]");
        }
    }

    /** A heap of sculk in a corner, wider and higher the nearer the warden. */
    private static void heap(ThemeRoom r, int[] corner) {
        int x = corner[0];
        int z = corner[1];
        int deep = 1 + (int) Math.round(r.k * 2);
        for (int i = 0; i <= deep; i++) {
            for (int j = 0; j <= deep - i; j++) {
                r.add(x + corner[2] * i, 1, z + corner[3] * j, SCULK);
                if (i + j < deep - 1) {
                    r.add(x + corner[2] * i, 2, z + corner[3] * j, SCULK);
                }
            }
        }
        if (deep < 3) {
            r.add(x, 2, z, SENSOR);
        } else {
            r.add(x, 3, z, CATALYST);
        }
    }

    @Override
    void dress(ThemeRoom r) {
        for (char s : ThemeRoom.SIDES) {
            if (r.kind == ThemeRoom.Kind.SHOP && s == 'n') {
                continue;
            }
            for (int g = -1; g <= 1; g += 2) {
                buttress(r, s, g * 4, true);
                buttress(r, s, g * 8, false);
                growth(r, s, g);
            }
            if (r.door(s) || r.hides(s)) {
                r.hang(s, -3, 1, 1, STEP);
                r.hang(s, 3, 1, 1, STEP);
            } else {
                arch(r, s);
            }
        }
        for (int[] corner : ThemeRoom.CORNERS) {
            heap(r, corner);
        }
        for (int[] lamp : LAMPS) {
            int links = lamp[2];
            for (int i = 0; i < links; i++) {
                r.add(lamp[0], 7 - i, lamp[1], "iron_chain[axis=y]");
            }
            r.add(lamp[0], 7 - links, lamp[1], "soul_lantern[hanging=true]");
        }
        if (r.kind == ThemeRoom.Kind.TREASURE) {
            r.put(r.back, -1, 2, 1, "chest[facing={in}]");
            r.put(r.back, 1, 2, 1, "chest[facing={in}]");
        }
    }
}
