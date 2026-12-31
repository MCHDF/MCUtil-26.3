package moe.mchdf.util.dungeon;

/** 얼어붙은 사냥터: a hunting ground under snow and old ice, where the hunter keeps the catch frozen in the walls. */
final class ThemeFrostHunter extends FloorTheme {

    private static final String LOG = "spruce_log";
    private static final String BEAM = "stripped_spruce_log[axis={axis}]";
    private static final String LYING_LOG = "spruce_log[axis={axis}]";
    private static final String LEAVES = "spruce_leaves";
    private static final String PACKED_ICE = "packed_ice";
    private static final String BLUE_ICE = "blue_ice";
    private static final String THIN_ICICLE = "light_blue_stained_glass_pane";
    private static final String SNOW = "snow_block";
    private static final String HANGING_LANTERN = "soul_lantern[hanging=true]";
    private static final String BARREL = "barrel[facing=up]";
    private static final String SKULL = "skeleton_skull[rotation={look}]";

    /** A layer of snow, 1 to 8 high. */
    private static String snow(int layers) {
        return "snow[layers=" + layers + "]";
    }

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.under) {
            return SNOW;
        }
        if (c.over) {
            return BLUE_ICE;
        }
        if (c.corner) {
            return LOG;
        }
        int off = Math.abs(c.along);
        if (off == 4 || off == 8) {
            return c.row == 6 ? "stripped_spruce_log" : LOG;
        }
        // Snow blown against the foot, old ice above it, darker the higher.
        double drift = .4 + 3.2 * ThemeRoom.patches(c.along * .45 + 7 + c.room.gx * 9, c.side + c.room.gz * 5, 0);
        if (c.row < drift) {
            return SNOW;
        }
        if (c.row >= 5) {
            return c.p > .42 ? BLUE_ICE : PACKED_ICE;
        }
        return c.p > .60 ? "calcite" : c.p < .36 && c.row > 2 ? BLUE_ICE : PACKED_ICE;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (c.top) {
            return c.boss && c.along == 0 ? "bone_block" : BEAM;
        }
        return c.boss ? "bone_block" : "stripped_spruce_log";
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (!c.room.combat() && c.far < 6.6 && flake(c)) {
            return "clay";
        }
        if (c.edge == 0) {
            return SNOW;
        }
        if (c.path) {
            return c.n < .45 ? "calcite" : c.n < .7 ? "polished_diorite" : "white_wool";
        }
        return c.p > .56 ? SNOW : c.p > .40 ? "white_wool" : c.n < .5 ? "polished_diorite" : "calcite";
    }

    /** A snowflake of eight arms and a broken ring, trodden into the snow. */
    private static boolean flake(ThemeRoom.Cell c) {
        boolean ring = Math.abs(c.far - 3.6) < .5 && Math.abs(StrictMath.sin(c.angle() * 4)) > .3;
        return c.far < 1.2 || c.ray(8, 0) < .42 || ring;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.x == 2 || c.x == 6 || c.x == 14 || c.x == 18) {
            return "spruce_log[axis=z]";
        }
        boolean lampX = c.x == 4 || c.x == 10 || c.x == 16;
        boolean lampZ = c.z == 4 || c.z == 10 || c.z == 16;
        // No lamp over the middle of a fight.
        boolean dark = c.x == 10 && c.z == 10 && c.room.combat();
        if (lampX && lampZ && !dark) {
            return "sea_lantern";
        }
        return c.p > .55 ? PACKED_ICE : BLUE_ICE;
    }

    // The hunter's lodge before the snow gets in: dark logs, frost on the boards and a flake in the floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || ThemeRoom.mod(c.along, 4) == 0) {
            return "spruce_log[axis=y]";
        }
        if (c.row == 0) {
            return BEAM;
        }
        double frost = 6.2 - ThemeRoom.patches(c.along * .55 + 9, c.side, 0) * 4.6;
        if (c.row > frost + 1) {
            return "light_blue_concrete_powder";
        }
        return c.row > frost ? "white_concrete_powder" : "spruce_planks";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "spruce_log[axis=" + c.lies() + "]";
        }
        double turn = c.angle() * 4;
        boolean twig = (Math.abs(c.far - 4.4) < .55 || Math.abs(c.far - 6.9) < .5)
                && Math.abs(StrictMath.sin(turn)) > .1 && Math.abs(StrictMath.cos(turn)) > .3;
        boolean flake = c.far < 1.2 || c.far < 8.4 && (c.ray(8, 0) < .45 || twig);
        return flake ? SNOW : "cyan_terracotta";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return "sea_lantern";
        }
        if (c.x % 4 == 0) {
            return "spruce_log[axis=z]";
        }
        double frost = c.edge + ThemeRoom.patches(c.x * .5, c.z * .5, 4) * 3;
        return frost < 1.7 ? "light_blue_concrete_powder" : frost < 2.7 ? "white_concrete_powder" : "spruce_planks";
    }

    @Override
    String hiddenDoor() {
        return "calcite";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return "stripped_spruce_log";
    }

    @Override
    Stall stall() {
        return new Stall("spruce_planks", "spruce_fence", "light_gray_wool", "brown_wool", "soul_lantern", BARREL);
    }

    /** A dead spruce, the stubs of its branches full of snow. */
    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, LOG);
        }
        for (char side : ThemeRoom.SIDES) {
            int bx = x + ThemeRoom.dx(side);
            int bz = z + ThemeRoom.dz(side);
            double h = r.hash(bx, bz);
            int y = 4 + (int) Math.floor(h * 3);
            r.set(bx, y, bz, "spruce_fence[" + ThemeRoom.name(ThemeRoom.opposite(side)) + "=true]");
            r.set(bx, y + 1, bz, snow(2));
            r.set(bx, 1, bz, snow(h < .5 ? 4 : 2));
            if (h > .6) {
                r.set(bx, y - 1, bz, HANGING_LANTERN);
            }
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i == 0 ? LOG : i == 3 ? SNOW : PACKED_ICE);
        r.set(x, 2, z, i == 0 ? LOG : i == 1 ? PACKED_ICE : i == 2 ? SNOW : snow(5));
    }

    @Override
    void dress(ThemeRoom r) {
        icicles(r);
        for (int i = 0; i < ThemeRoom.CORNERS.length; i++) {
            int[] corner = ThemeRoom.CORNERS[i];
            if (r.kind == ThemeRoom.Kind.SHOP && corner[1] == 1) {
                continue;
            }
            if ((i + r.gx + r.gz) % 2 == 0) {
                spruce(r, corner[0] + corner[2], corner[1] + corner[3]);
            } else {
                snowHeap(r, corner[0], corner[1], corner[2], corner[3]);
            }
        }
        looseSnow(r);
        // Lanterns at the trunks in the walls.
        for (char s : ThemeRoom.SIDES) {
            if (r.kind == ThemeRoom.Kind.SHOP && s == 'n') {
                continue;
            }
            for (int along = -4; along <= 4; along += 8) {
                r.put(s, along, 1, 5, "spruce_fence[{out}=true]");
                r.put(s, along, 1, 4, HANGING_LANTERN);
            }
        }
        switch (r.kind) {
            case START -> camp(r);
            case COMBAT -> {
                target(r, 'n', 6);
                target(r, 'e', -6);
                target(r, 'e', 6);
                r.put('n', -6, 1, 1, "bone_block[axis={axis}]");
                r.put('n', -7, 1, 1, SKULL);
            }
            case HARD -> huntingGround(r);
            case TREASURE -> {
                prison(r, r.back, 0, "goat", ",size=1");
                prison(r, r.back == 'n' ? 'e' : 'n', 3, "stray", ",arms=60");
                r.put(r.back, 3, 1, 1, "chest[facing={in}]");
                r.put(r.back, -3, 1, 1, BARREL);
            }
            case SHOP -> furTrader(r);
            default -> {
            }
        }
    }

    /** Icicles from the ice of the ceiling, denser at the walls and towards the boss. */
    private static void icicles(ThemeRoom r) {
        for (int x = 1; x < 20; x++) {
            for (int z = 1; z < 20; z++) {
                int edge = ThemeRoom.edge(x, z);
                boolean atWall = edge == 0;
                boolean stall = r.kind == ThemeRoom.Kind.SHOP && z < 5;
                double share = atWall ? .20 + r.k * .24 : .05 + r.k * .06;
                if (edge >= 3 || stall || r.hash(x, z, 4) >= share || !r.air(x, 7, z)) {
                    continue;
                }
                boolean thick = atWall || r.hash(z, x, 3) < .3;
                r.set(x, 7, z, thick ? PACKED_ICE : THIN_ICICLE);
                if (thick && r.hash(x, z, 8) < .4 + r.k * .3) {
                    r.add(x, 6, z, atWall && r.hash(z, x) < .5 ? PACKED_ICE : THIN_ICICLE);
                    if (atWall && r.hash(x, z, 9) < .4) {
                        r.add(x, 5, z, THIN_ICICLE);
                    }
                }
            }
        }
    }

    /** A living spruce, squeezed against the wall and heavy with snow. */
    private static void spruce(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 5; y++) {
            r.set(x, y, z, LOG);
        }
        branches(r, x, 2, z, 2);
        branches(r, x, 3, z, 1);
        branches(r, x, 4, z, 1);
        r.add(x, 6, z, LEAVES);
        // Snow on the topmost leaves of every column.
        for (int lx = x - 2; lx <= x + 2; lx++) {
            for (int lz = z - 2; lz <= z + 2; lz++) {
                for (int y = 7; y > 2; y--) {
                    if (r.get(lx, y - 1, lz).equals(LEAVES) && r.air(lx, y, lz)) {
                        r.set(lx, y, lz, snow(1 + (int) Math.floor(r.hash(lx, lz) * 3)));
                        break;
                    }
                }
            }
        }
    }

    /** Leaves round a trunk, as a diamond that reaches {@code reach} blocks out. */
    private static void branches(ThemeRoom r, int x, int y, int z, int reach) {
        for (int i = -reach; i <= reach; i++) {
            for (int j = -reach; j <= reach; j++) {
                if (Math.abs(i) + Math.abs(j) <= reach) {
                    r.add(x + i, y, z + j, LEAVES);
                }
            }
        }
    }

    /** Snow heaped up in a corner. */
    private static void snowHeap(ThemeRoom r, int x, int z, int dx, int dz) {
        for (int a = 0; a < 4; a++) {
            for (int b = 0; b < 4 - a; b++) {
                int out = a + b;
                r.add(x + dx * a, 1, z + dz * b, out < 2 ? SNOW : snow(out == 2 ? 5 : 2));
                if (out < 2) {
                    r.add(x + dx * a, 2, z + dz * b, out == 0 ? SNOW : snow(3));
                }
            }
        }
        r.add(x, 3, z, snow(4));
        if (r.k > .3) {
            r.add(x + dx * 2, 2, z, snow(1));
        }
    }

    /** Loose snow along the walls, not in the ways in. */
    private static void looseSnow(ThemeRoom r) {
        for (int x = 1; x < 20; x++) {
            for (int z = 1; z < 20; z++) {
                int edge = ThemeRoom.edge(x, z);
                if (edge < 2 && !r.path(x, z) && r.hash(x, z, 2) < (edge == 0 ? .8 : .3)) {
                    r.add(x, 1, z, snow(edge == 0 ? 1 + (int) Math.floor(r.hash(z, x) * 3) : 1));
                }
            }
        }
    }

    /** A target on a bale of hay, a bolt in it. */
    private static void target(ThemeRoom r, char s, int along) {
        r.put(s, along, 1, 1, "hay_block[axis={axis}]");
        r.put(s, along, 1, 2, "target");
        r.put(s, along, 2, 2, "lightning_rod[facing={in}]");
    }

    /**
     * A block of ice against the wall with somebody inside, lit from behind: three wide, two deep, three high and
     * snow on top.
     *
     * @param more further properties of the frozen mob, each with a comma before it
     */
    private static void prison(ThemeRoom r, char s, int along, String mob, String more) {
        if (!r.fits(s, along - 1, along + 1)) {
            return;
        }
        for (int i = -1; i <= 1; i++) {
            for (int depth = 1; depth <= 2; depth++) {
                for (int y = 1; y <= 3; y++) {
                    boolean window = i == 0 && depth == 2 && y < 3;
                    r.put(s, along + i, depth, y, window ? "glass" : depth == 2 || y == 3 ? "ice" : PACKED_ICE);
                }
                if (i == 0 && depth == 1) {
                    r.put(s, along, 1, 4, "ice");
                } else if (r.hash(along + i, 4, depth) < .5) {
                    r.put(s, along + i, depth, 4, snow(3));
                }
            }
        }
        r.put(s, along, 1, 1, "frozen[mob=" + mob + ",facing={in}" + more + "]");
        r.put(s, along, 1, 2, ThemeRoom.AIR);
        r.put(s, along, 0, 2, "sea_lantern");
    }

    /** The camp somebody left: a low tent, a fire, wood. */
    private static void camp(ThemeRoom r) {
        for (int along = -3; along <= 3; along++) {
            int height = 4 - Math.abs(along);
            String roof = along == 0 ? "spruce_slab"
                    : along < 0 ? "spruce_stairs[facing={right}]" : "spruce_stairs[facing={left}]";
            for (int depth = 1; depth <= 3; depth++) {
                r.put('w', along, depth, height, roof);
                if (r.hash(along, depth) < .75) {
                    r.hang('w', along, depth, height + 1, snow(1));
                }
            }
            for (int y = 1; y < height; y++) {
                r.put('w', along, 1, y, "white_wool");
            }
        }
        r.put('w', 0, 1, 1, BARREL);
        r.put('w', 0, 1, 2, "soul_lantern");
        r.put('w', -1, 2, 1, "white_carpet");
        r.put('w', 1, 2, 1, "white_carpet");
        r.put('n', -5, 2, 1, "soul_campfire[lit=true]");
        r.put('n', -6, 1, 1, LYING_LOG);
        r.put('n', -5, 1, 1, LYING_LOG);
        target(r, 'n', 2);
        r.put('n', 5, 1, 1, "barrel[facing={in}]");
        r.put('n', 6, 1, 1, BARREL);
        r.put('n', 6, 1, 2, snow(2));
    }

    /** Close to the hunter: two of the catch in the ice, bones, and bolts all over the walls. */
    private static void huntingGround(ThemeRoom r) {
        prison(r, 'n', 0, "zombie", ",arms=80");
        prison(r, 'n', -6, "goat", "");
        target(r, 'n', 6);
        target(r, 'w', 6);
        r.put('e', 6, 1, 1, "bone_block");
        r.put('e', 6, 1, 2, SKULL);
        r.put('w', -6, 1, 1, "bone_block[axis={axis}]");
        for (char s : new char[]{'n', 'e', 'w'}) {
            for (int along : new int[]{-5, 3, 5, 7}) {
                if (r.isAir(s, along, 1, 3)) {
                    r.put(s, along, 1, along > 4 ? 4 : 3, "lightning_rod[facing={in}]");
                }
            }
        }
    }

    /** What the merchant has about besides the stall: barrels, furs on a rail, firewood. */
    private static void furTrader(ThemeRoom r) {
        r.put('w', -7, 1, 1, BARREL);
        r.put('w', -6, 1, 1, BARREL);
        r.put('w', -6, 1, 2, "soul_lantern");
        r.put('w', -1, 1, 5, "cloth[facing={in},color=brown]");
        r.put('w', 1, 1, 5, "cloth[facing={in},color=light_gray]");
        for (int along = -2; along <= 2; along++) {
            r.hang('w', along, 1, 6, "spruce_fence[{left}=true,{right}=true]");
        }
        target(r, 'w', 5);
        r.put('n', 7, 1, 1, LYING_LOG);
        r.put('n', 6, 1, 1, LYING_LOG);
        r.put('n', 7, 1, 2, snow(2));
    }
}
