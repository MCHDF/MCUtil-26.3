package moe.mchdf.util.dungeon;

/** 별 없는 밤: a plain old hall of deepslate whose windows show nothing but black. The nearer the queen, the more lamps are out and the more stones are gone. */
final class ThemeVoidQueen extends FloorTheme {

    private static final String BRICKS = "deepslate_bricks";
    private static final String CRACKED = "cracked_deepslate_bricks";
    private static final String TILES = "deepslate_tiles";
    private static final String POLISHED = "polished_deepslate";
    private static final String CHISELED = "chiseled_deepslate";
    private static final String LAMP = "ochre_froglight";
    /** What is behind the stones: nothing. */
    private static final String NIGHT = "black_concrete";
    private static final String GLASS = "black_stained_glass_pane[{left}=true,{right}=true]";
    /** Where a lantern hangs, x and z, or only its chain. */
    private static final int[][] CHAINS = {{6, 10}, {14, 10}, {10, 6}, {10, 14}};

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return BRICKS;
        }
        if (c.corner || c.row == 0) {
            return POLISHED;
        }
        if (c.row == 6) {
            return c.along % 2 == 0 ? CHISELED : BRICKS;
        }
        if (gone(c)) {
            return NIGHT;
        }
        return c.n < .1 + c.k * .1 ? CRACKED : c.n2 < c.k * .7 ? TILES : BRICKS;
    }

    /** Where stones have fallen out of the wall. */
    private static boolean gone(ThemeRoom.Cell c) {
        double patch = ThemeRoom.patches(c.along * .6 + c.room.gx * 9 + 20, c.row * .7 + c.room.gz * 5 + c.side, 4);
        return Math.abs(c.along) > 3 && patch * .8 + c.n3 * .2 > .97 - c.k * .3;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return c.boss || c.top && c.along == 0 ? CHISELED : POLISHED;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return POLISHED;
        }
        if (c.path) {
            return line(c) ? CHISELED : POLISHED;
        }
        if (c.edge < 4 && c.n3 < (c.k - .4) * .15) {
            return NIGHT;
        }
        return c.n < .08 + c.k * .1 ? CRACKED : c.p > .75 - c.k * .5 ? TILES : BRICKS;
    }

    /** Every second block of the two lines through the middle: the only ornament on her own floor. */
    private static boolean line(ThemeRoom.Cell c) {
        return (c.dx == 0 || c.dz == 0) && (c.x + c.z) % 2 == 0;
    }

    /** The lamps are the stars of this ceiling, and they go out one by one on the way to her. */
    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return c.n3 < 1 - c.k * .9 ? LAMP : NIGHT;
        }
        return c.x % 4 == 0 || c.z % 4 == 0 ? POLISHED : c.n < .1 ? CRACKED : c.n2 < c.k * .7 ? TILES : BRICKS;
    }

    // Her own room says nothing: whole walls, all lamps lit. The void behind them opens only when she comes.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.row == 3 && Math.abs(c.along) == 5) {
            return LAMP;
        }
        return c.n > .9 ? CRACKED : c.row == 6 && c.along % 2 == 0 ? CHISELED : BRICKS;
    }

    @Override
    String bossFrame(ThemeRoom.Cell c) {
        return POLISHED;
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        return line(c) ? CHISELED : POLISHED;
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        return c.dx == 0 && c.dz == 0 || Math.abs(c.dx) == 5 && Math.abs(c.dz) == 5 ? LAMP : BRICKS;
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
        return new Stall("dark_oak_planks", "dark_oak_fence", "black_wool", "gray_wool", "lantern", "barrel[facing=up]");
    }

    /** Near the queen a stone is missing, and what was on it still hangs there. */
    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y % 3 == 1 ? CHISELED : POLISHED);
        }
        if (r.hash(x, z) < r.k * 1.3 - .2) {
            r.set(x, 5, z, ThemeRoom.AIR);
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i == 1 ? CRACKED : BRICKS);
        r.set(x, 2, z, i == 0 ? CHISELED : i == 2 ? "deepslate_brick_slab" : TILES);
    }

    private static void pilaster(ThemeRoom r, char s, int along) {
        for (int y = 1; y <= 7; y++) {
            r.hang(s, along, 1, y, y == 1 || y == 7 ? CHISELED : POLISHED);
        }
    }

    /** A window between two pilasters. Of its glass there is less the nearer the queen, and behind it no star at all. */
    private static void window(ThemeRoom r, char s, int middle) {
        for (int along = middle - 1; along <= middle + 1; along++) {
            r.hang(s, along, 1, 1, "deepslate_brick_stairs[facing={out}]");
            r.hang(s, along, 1, 7, BRICKS);
            r.hang(s, along, 1, 6, "deepslate_brick_stairs[facing={out},half=top]");
            for (int y = 2; y <= 5; y++) {
                r.put(s, along, 0, y, NIGHT);
                if (r.hash(along, y, s) > r.k * .8) {
                    r.hang(s, along, 1, y, GLASS);
                }
            }
        }
    }

    /** A round window without glass, the largest piece of the night in a room. */
    private static void round(ThemeRoom r, char s) {
        for (int along = -3; along <= 3; along++) {
            for (int y = 1; y <= 7; y++) {
                double far = StrictMath.hypot(along, y - 4);
                if (far < 2.5) {
                    r.put(s, along, 0, y, NIGHT);
                } else if (far < 3.5) {
                    r.hang(s, along, 1, y, along == 0 || y == 4 ? CHISELED : POLISHED);
                }
            }
        }
    }

    /** Stones out of the walls that have forgotten to fall. */
    private static void adrift(ThemeRoom r, int[] corner) {
        for (int i = 0; i < Math.round(r.k * 5) - 1; i++) {
            int x = corner[0] + corner[2] * (1 + (int) Math.floor(r.hash(i, corner[0], corner[1]) * 3));
            int z = corner[1] + corner[3] * (1 + (int) Math.floor(r.hash(i + 10, corner[0], corner[1]) * 3));
            double h = r.hash(i + 20, corner[0], corner[1]);
            r.add(x, h < .5 ? 5 : 6, z, h % .25 < .1 ? "deepslate_brick_slab[type=top]" : h % .25 < .18 ? TILES : BRICKS);
        }
    }

    @Override
    void dress(ThemeRoom r) {
        String candles = r.k < .5 ? "candle[candles=3,lit=true]" : "candle[candles=2]";
        for (char s : ThemeRoom.SIDES) {
            if (r.kind == ThemeRoom.Kind.SHOP && s == 'n') {
                continue;
            }
            for (int g = -1; g <= 1; g += 2) {
                pilaster(r, s, g * 4);
                pilaster(r, s, g * 8);
                if (r.hash(g, s) < .3 + r.k * .7) {
                    window(r, s, g * 6);
                } else {
                    r.hang(s, g * 6, 1, 1, CHISELED);
                    r.hang(s, g * 6, 1, 2, candles);
                }
            }
            if (s == r.back && r.fits(s, -3, 3)) {
                round(r, s);
            } else if (r.free(s, 0)) {
                r.hang(s, 0, 1, 1, CHISELED);
                r.hang(s, 0, 1, 2, candles);
            }
        }
        for (int[] corner : ThemeRoom.CORNERS) {
            adrift(r, corner);
        }
        for (int[] at : CHAINS) {
            r.add(at[0], 7, at[1], "iron_chain[axis=y]");
            if (r.hash(at[0], at[1]) > r.k) {
                r.add(at[0], 6, at[1], "lantern[hanging=true]");
            }
        }
        if (r.kind == ThemeRoom.Kind.TREASURE) {
            r.put(r.back, -1, 2, 1, "chest[facing={in}]");
            r.put(r.back, 1, 2, 1, "chest[facing={in}]");
        }
    }
}
