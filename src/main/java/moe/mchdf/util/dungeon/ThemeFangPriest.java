package moe.mchdf.util.dungeon;

/** 이빨 난 예배당: a chapel with ribs for pillars and a spine for a ridge, where teeth grow from the ceiling and, near the priest, from the floor. */
final class ThemeFangPriest extends FloorTheme {

    private static final String PLANKS = "dark_oak_planks";
    private static final String BONE = "bone_block";
    private static final String GUM = "purple_terracotta";
    private static final String GLOW = "pearlescent_froglight";
    private static final String BASALT = "smooth_basalt";
    private static final String BLACKSTONE = "polished_blackstone";
    private static final String BLACK_BRICKS = "polished_blackstone_bricks";
    private static final String CHISELED = "chiseled_polished_blackstone";
    private static final String DEEPSLATE = "polished_deepslate";
    private static final String CANDLE = "candle";
    private static final String PURPLE_CANDLE = "purple_candle";
    /** The cloth of the chapel: jaws, teeth above and below a throat. */
    private static final String JAWS = "flag[facing={in},color=purple,marks=triangles_top:white+triangles_bottom:white"
            + "+rhombus:magenta+circle:black+border:black,big=2]";
    /**
     * The mosaic in the middle of a floor, a quarter of it from the middle outwards: teeth round a throat. P purple
     * wool, C calcite, M magenta and K black terracotta, a point the plain floor.
     */
    private static final String[] MOUTH = {"KKMPPP", "KKMCCP", "MMMPPP", "PCPPCP", "PCPCP.", "PPPP.."};
    /** Teeth out of the walls of a hard room: along and height. */
    private static final int[][] WALL_TEETH = {{-8, 3}, {-7, 2}, {-4, 2}, {-5, 4}, {4, 2}, {5, 3}, {7, 2}, {8, 4}, {0, 3},
            {1, 2}, {-1, 2}};

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.under) {
            return PLANKS;
        }
        if (c.over) {
            return GUM;
        }
        int m = ThemeRoom.mod(c.along, 4);
        if (m == 2) {
            return BONE;
        }
        if (c.row == 6) {
            return GUM;
        }
        int off = Math.abs(c.along);
        if (off <= 1 && c.row >= 3 && c.row <= 5 && !c.room.door(c.side)) {
            return rose(c);
        }
        if (m == 0 && off > 0 && (c.row == 3 || c.row == 4)) {
            return off == 4 ? GLOW : "amethyst_block";
        }
        if (c.row == 0) {
            return "dark_oak_log[axis={axis}]";
        }
        if (c.row == 5) {
            return c.n < .2 + c.k * .5 ? GUM : BASALT;
        }
        return c.row <= 2 ? "stripped_dark_oak_log" : PLANKS;
    }

    /** The rose window in the middle of a wall without a doorway, three by three. */
    private static String rose(ThemeRoom.Cell c) {
        if (c.along == 0) {
            return c.row == 4 ? GLOW : "magenta_concrete";
        }
        return c.row == 4 ? "magenta_concrete" : "amethyst_block";
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return !c.top ? BONE : c.boss ? "magenta_terracotta" : GUM;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (!c.room.combat() && c.square() <= 5) {
            char tile = MOUTH[Math.abs(c.dz)].charAt(Math.abs(c.dx));
            if (tile != '.') {
                return switch (tile) {
                    case 'P' -> "purple_wool";
                    case 'C' -> "calcite";
                    case 'M' -> "magenta_terracotta";
                    default -> "black_terracotta";
                };
            }
        }
        if (c.path) {
            return "purple_wool";
        }
        if (hem(c)) {
            return "gray_wool";
        }
        if (c.edge == 0) {
            return PLANKS;
        }
        return (c.x + c.z) % 2 != 0 ? BASALT : c.n < .25 ? PLANKS : "polished_basalt";
    }

    /** Whether a floor block beside the ways is the hem of the cloth laid along them. */
    private static boolean hem(ThemeRoom.Cell c) {
        for (char side : ThemeRoom.SIDES) {
            if (c.room.path(c.x + ThemeRoom.dx(side), c.z + ThemeRoom.dz(side))) {
                return true;
            }
        }
        return false;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.x % 4 == 0) {
            return "bone_block[axis=z]";
        }
        return c.dz == 0 || c.n < .3 + c.k * .4 ? GUM : PLANKS;
    }

    // The chapel while it was still one: dark stone, violet windows, a rose of glass colours in the floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        int m = ThemeRoom.mod(c.along, 4);
        if (c.corner || m == 2) {
            return c.row == 0 || c.row == 5 ? CHISELED : DEEPSLATE;
        }
        if (c.row == 0) {
            return BLACKSTONE;
        }
        if (m != 0 || c.row == 6) {
            return BLACK_BRICKS;
        }
        return switch (c.row) {
            case 1, 5 -> "purple_concrete";
            case 3 -> "magenta_concrete";
            default -> "amethyst_block";
        };
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        double f = c.far;
        if (c.edge == 0) {
            return BLACKSTONE;
        }
        if (f < 1.3) {
            return "magenta_concrete";
        }
        if (f < 7.4) {
            if (f > 6.4 || f > 3.1 && f < 4) {
                return "purpur_block";
            }
            if (c.ray(8, Math.PI / 8) < .55) {
                return BLACKSTONE;
            }
            return f < 3.2 ? "purple_concrete" : "amethyst_block";
        }
        return (c.x + c.z) % 2 != 0 ? BLACKSTONE : DEEPSLATE;
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return GLOW;
        }
        return c.x % 4 == 0 ? CHISELED : c.z % 4 == 0 ? DEEPSLATE : BLACK_BRICKS;
    }

    @Override
    String hiddenDoor() {
        return "basalt";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return BONE;
    }

    @Override
    Stall stall() {
        return new Stall(PLANKS, "dark_oak_fence", "purple_wool", "gray_wool", wax(4, PURPLE_CANDLE), "barrel[facing=up]");
    }

    /** A vertebra on a vertebra, teeth to all sides. */
    @Override
    void pillar(ThemeRoom r, int x, int z) {
        r.set(x, 1, z, "dark_oak_log");
        for (int y = 2; y <= 6; y++) {
            r.set(x, y, z, BONE);
        }
        r.set(x, 7, z, GUM);
        for (char side : ThemeRoom.SIDES) {
            int px = x + ThemeRoom.dx(side);
            int pz = z + ThemeRoom.dz(side);
            r.set(px, 7, pz, fang("down", 17, 10));
            r.set(px, 5, pz, fang(ThemeRoom.name(side), 9, 9));
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        if (i == 0 || i == 3) {
            r.set(x, 1, z, BONE);
            r.set(x, 2, z, BONE);
            r.set(x, 3, z, wax(3, PURPLE_CANDLE));
        } else {
            r.set(x, 1, z, "stripped_dark_oak_log[axis=" + axis + "]");
            r.set(x, 2, z, PLANKS);
        }
    }

    private static String fang(String dir, long length, int width) {
        return "fang[dir=" + dir + ",long=" + length + ",wide=" + width + "]";
    }

    private static String wax(int count, String candle) {
        return candle + "[candles=" + count + ",lit=true]";
    }

    /** Ribs that stand out of the wall and bend over into the ceiling; over a doorway and the stall only their tops. */
    private static void ribs(ThemeRoom r, char s, boolean stall) {
        for (int along = -6; along <= 6; along += 4) {
            for (int y = stall || !r.free(s, along) ? 5 : 1; y <= 7; y++) {
                r.hang(s, along, 1, y, BONE);
            }
            r.hang(s, along, 2, 7, "bone_block[axis={thru}]");
            if (s == 'n' || s == 's') {
                r.hang(s, along, 3, 7, "bone_block[axis={thru}]");
            }
        }
    }

    /** Teeth out of the gum below the ceiling, longer the nearer the priest, and in the end out of the floor too. */
    private static void teeth(ThemeRoom r, char s) {
        for (int along = -9; along <= 9; along++) {
            int m = ThemeRoom.mod(along, 4);
            if (m == 2) {
                continue;
            }
            boolean middle = m == 0;
            double h = r.hash(along, s, 8);
            if (h < .25 + r.k * .9) {
                long length = Math.round(8 + r.k * 16 + (middle ? 7 : 0) + h * 5);
                r.hang(s, along, 1, 7, fang("down", length, middle ? 11 : 8));
            }
            if (r.k > .6 && r.free(s, along) && r.hash(along, s, 9) < r.k * .75) {
                r.hang(s, along, 1, 1, fang("up", Math.round(7 + r.k * 9 * r.hash(along, 3, s)), 9));
            }
        }
    }

    /** Benches of the choir along a wall, two rows, the back one higher. */
    private static void choir(ThemeRoom r, char s, int from, int to) {
        for (int along = from; along <= to; along++) {
            if (ThemeRoom.mod(along, 4) != 2) {
                r.hang(s, along, 1, 1, PLANKS);
                r.hang(s, along, 1, 2, "dark_oak_stairs[facing={out}]");
                r.hang(s, along, 2, 1, "dark_oak_stairs[facing={out}]");
            }
        }
    }

    private static void chandelier(ThemeRoom r, int x, int z) {
        r.add(x, 7, z, "iron_chain");
        r.add(x, 6, z, "dark_oak_slab[type=double]");
        r.add(x, 5, z, fang("down", 9, 8));
        for (char side : ThemeRoom.SIDES) {
            int px = x + ThemeRoom.dx(side);
            int pz = z + ThemeRoom.dz(side);
            r.add(px, 6, pz, "dark_oak_slab[type=top]");
            r.add(px, 7, pz, wax(4, CANDLE));
        }
    }

    /** Candles at the foot of a wall, a bigger bundle at each place and a smaller one beside it towards the middle. */
    private static void lights(ThemeRoom r, char s, int... places) {
        for (int along : places) {
            r.hang(s, along, 1, 1, wax(4, r.hash(along, s) < .5 ? CANDLE : PURPLE_CANDLE));
            r.hang(s, along + (along < 0 ? 1 : -1), 1, 1, wax(2, PURPLE_CANDLE));
        }
    }

    private static void cloths(ThemeRoom r, char s, int... places) {
        for (int along : places) {
            r.put(s, along, 1, 6, JAWS);
        }
    }

    @Override
    void dress(ThemeRoom r) {
        for (char s : ThemeRoom.SIDES) {
            boolean stall = r.kind == ThemeRoom.Kind.SHOP && s == 'n';
            ribs(r, s, stall);
            if (!stall) {
                teeth(r, s);
            }
            if (r.door(s)) {
                for (int along = -1; along <= 1; along++) {
                    r.hang(s, along, 1, 4, along == 0 ? fang("down", 12, 11) : fang("down", 8, 9));
                }
            }
        }
        // The spine.
        for (int x = 1; x < 20; x++) {
            r.add(x, 7, 10, "bone_block[axis=x]");
        }
        for (int x = 4; x < 20; x += 4) {
            r.add(x, 6, 10, fang("down", 10, 9));
        }
        if (r.combat()) {
            chandelier(r, 10, 4);
            chandelier(r, 10, 16);
        } else {
            chandelier(r, 6, 5);
            chandelier(r, 14, 15);
        }
        switch (r.kind) {
            case START -> start(r);
            case COMBAT -> {
                cloths(r, 'n', -8, 8);
                cloths(r, 'e', -8, 8);
                lights(r, 'n', -4, 4);
                lights(r, 'e', -4, 4);
                lights(r, 'w', -4, 4);
                lights(r, 's', -4, 4, 8, -8);
            }
            case HARD -> hard(r);
            case TREASURE -> treasure(r);
            case SHOP -> {
                choir(r, 'w', -9, 9);
                choir(r, 's', -9, -3);
                choir(r, 's', 3, 9);
                cloths(r, 'n', 8, -8);
                lights(r, 'n', 7, -7);
                lights(r, 'e', -4, 4);
                r.put('s', 0, 1, 1, "lectern[facing={in}]");
            }
            default -> {
            }
        }
    }

    private static void start(ThemeRoom r) {
        choir(r, 'n', -9, -3);
        choir(r, 'n', 3, 9);
        choir(r, 's', -9, 9);
        // A small altar.
        r.put('n', 0, 1, 1, BONE);
        r.put('n', 0, 1, 2, wax(4, PURPLE_CANDLE));
        r.put('n', -1, 1, 1, wax(3, CANDLE));
        r.put('n', 1, 1, 1, wax(4, CANDLE));
        cloths(r, 'e', -8, 8);
        lights(r, 'e', -5, 5);
        r.put('w', 0, 1, 1, "lectern[facing={in}]");
        lights(r, 'w', -4, 4);
    }

    /** Teeth out of the walls, too. */
    private static void hard(ThemeRoom r) {
        for (char s : new char[]{'n', 'e', 'w'}) {
            for (int[] tooth : WALL_TEETH) {
                int along = tooth[0];
                int y = tooth[1];
                if (r.free(s, along)) {
                    long length = Math.round(10 + 12 * r.hash(along, y, s));
                    r.hang(s, along, 1, y, fang("{in}", length, r.hash(y, along, 2) < .5 ? 9 : 12));
                }
            }
        }
        cloths(r, 'n', 4);
        lights(r, 'e', -5, 5);
        lights(r, 'n', -4, 8);
        lights(r, 'w', -4, 4);
        lights(r, 's', -4, 4);
    }

    /** The altar with the offerings, two steps wide before the east wall. */
    private static void treasure(ThemeRoom r) {
        for (int along = -3; along <= 3; along++) {
            r.put('e', along, 1, 1, BASALT);
            r.put('e', along, 2, 1, "dark_oak_stairs[facing={out}]");
            int off = Math.abs(along);
            r.put('e', along, 1, 2, off <= 1 ? "chest[facing={in}]" : off == 2 ? wax(4, PURPLE_CANDLE)
                    : "skeleton_skull[rotation={look}]");
        }
        choir(r, 'n', -9, 9);
        choir(r, 's', -9, 9);
        cloths(r, 'e', -8, 8);
        lights(r, 'w', -4, 4);
    }
}
