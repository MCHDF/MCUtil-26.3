package moe.mchdf.util.dungeon;

/** 가라앉은 늪길: an outpost the swamp has swallowed, with more targets and arrows the nearer the archer. */
final class ThemeBogArcher extends FloorTheme {

    private static final String BRICKS = "mud_bricks";
    private static final String PACKED_MUD = "packed_mud";
    private static final String MUDDY_ROOTS = "muddy_mangrove_roots";
    private static final String ROOTS = "mangrove_roots";
    private static final String LOG = "mangrove_log[axis=y]";
    private static final String LEAVES = "mangrove_leaves";
    private static final String FENCE = "mangrove_fence";
    private static final String MOSS = "moss_block";
    private static final String FIREFLIES = "firefly_bush";
    /** Where glow berries hang: x, z and how long the vine is, 1 or 2. */
    private static final int[][] BERRIES = {{10, 10, 2}, {9, 10, 1}, {10, 9, 1}, {4, 10, 2}, {16, 10, 1}, {10, 4, 2},
            {10, 16, 1}, {4, 4, 2}, {16, 16, 2}, {5, 4, 1}, {16, 15, 1}};

    /** Arrows that stick in something; {@code seed} tells how they lie. */
    private static String arrows(String facing, long count, int seed) {
        return "arrows[facing=" + facing + ",n=" + count + ",seed=" + seed + "]";
    }

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return PACKED_MUD;
        }
        int off = Math.abs(c.along);
        if (off == 5 || c.corner) {
            return LOG;
        }
        // How high the swamp has climbed.
        double damp = .6 + ThemeRoom.patches(c.along * .5 + 30, c.room.gx * 9 + c.side, 0) * 2.4;
        if (c.row < damp) {
            return c.n < .6 ? MUDDY_ROOTS : c.n < .85 ? MOSS : PACKED_MUD;
        }
        if (c.row == 6 || c.row == 5 && c.n < .55) {
            return c.n2 < .72 ? MOSS : MUDDY_ROOTS;
        }
        if (c.row == 4 && off < 5) {
            return PACKED_MUD;
        }
        return c.n < .16 ? PACKED_MUD : BRICKS;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return c.top ? "mangrove_log[axis={axis}]" : c.boss ? "target" : LOG;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .62 ? MOSS : MUDDY_ROOTS;
        }
        if (c.edge == 1 && c.n < .3) {
            return MUDDY_ROOTS;
        }
        // A path of bricks sunk in the mud, wider in the middle.
        if (c.path || c.far < 3.6) {
            boolean rim = c.far > 2.5 && c.far < 3.6;
            return rim || c.n >= .8 ? PACKED_MUD : BRICKS;
        }
        return c.p > .56 ? "podzol" : c.p > .42 ? "coarse_dirt" : c.n < .55 ? "rooted_dirt" : PACKED_MUD;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.z % 6 == 4) {
            return "mangrove_log[axis=x]";
        }
        return c.p > .52 ? MOSS : c.n < .5 ? MUDDY_ROOTS : "rooted_dirt";
    }

    // An outpost of stone and boards that has not sunk yet; a target as wide as the room lies in the floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || ThemeRoom.mod(c.along, 4) == 0) {
            return LOG;
        }
        if (c.row == 3) {
            return "stripped_jungle_log[axis={axis}]";
        }
        if (c.row > 3) {
            return "spruce_planks";
        }
        return c.p > .5 ? "mossy_cobblestone" : "mossy_stone_bricks";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .5 ? "mossy_cobblestone" : "mossy_stone_bricks";
        }
        if (c.far < 1.2) {
            return "dark_oak_planks";
        }
        if (c.far >= 8.2) {
            return "mossy_stone_bricks";
        }
        // Rings, light and dark in turn.
        boolean light = c.far < 2.9 || c.far >= 4.6 && c.far < 6.4;
        return light ? "birch_planks" : "spruce_planks";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return "ochre_froglight";
        }
        return c.x % 4 == 0 ? "mangrove_log[axis=z]" : c.p > .62 ? MOSS : "spruce_planks";
    }

    @Override
    String hiddenDoor() {
        return MUDDY_ROOTS;
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return BRICKS;
    }

    @Override
    Stall stall() {
        return new Stall("mangrove_planks", FENCE, "green_wool", "brown_wool", "lantern", "barrel[facing=up]");
    }

    /** A mangrove with roots at its foot and leaves under the ceiling, arrows in the side towards the middle. */
    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, LOG);
        }
        for (char side : ThemeRoom.SIDES) {
            int dx = ThemeRoom.dx(side);
            int dz = ThemeRoom.dz(side);
            if (r.hash(x + dx, z + dz) < .75) {
                r.set(x + dx, 1, z + dz, ROOTS);
            }
            r.set(x + dx, 7, z + dz, LEAVES);
            if (r.hash(x + dx, z + dz, 4) < .5) {
                r.set(x + dx * 2, 7, z + dz * 2, LEAVES);
            }
        }
        r.set(x < 10 ? x + 1 : x - 1, 4, z, arrows(x < 10 ? "east" : "west", 2, x + z));
    }

    /** Arrows stick in the outer side of the first three blocks. */
    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i % 2 != 0 ? PACKED_MUD : BRICKS);
        r.set(x, 2, z, i == 0 || i == 3 ? LOG : i == 1 ? BRICKS : "mud_brick_slab");
        if (i < 3) {
            char outer = axis == 'x' ? (z < 10 ? 'n' : 's') : (x > 10 ? 'e' : 'w');
            r.add(x + ThemeRoom.dx(outer), i == 1 ? 2 : 1, z + ThemeRoom.dz(outer),
                    arrows(ThemeRoom.name(outer), 1 + i, x * 3 + z));
        }
    }

    @Override
    void dress(ThemeRoom r) {
        hangings(r);
        corners(r);
        for (char s : ThemeRoom.SIDES) {
            for (int along = -9; along <= 9; along++) {
                if (Math.abs(along) == 5) {
                    post(r, s, along);
                } else if (r.free(s, along)) {
                    growth(r, s, along);
                } else if (Math.abs(along) == 2) {
                    r.hang(s, along, 1, 7, LEAVES);
                }
            }
        }
        // Targets the archer has shot at: more of them the nearer its room.
        switch (r.kind) {
            case START -> {
                target(r, 'n', 0, 2);
                for (int along = -1; along <= 1; along++) {
                    r.put('w', along, 1, 1, "mangrove_slab");
                }
                r.put('w', 3, 1, 1, ROOTS);
                r.put('w', -3, 1, 1, FIREFLIES);
                r.put('w', 0, 1, 2, "lantern");
            }
            case COMBAT -> target(r, 's', -7, 2);
            case HARD -> {
                target(r, 'n', -3, 2);
                target(r, 'n', 0, 3);
                target(r, 'n', 3, 2);
                r.put('n', -1, 1, 1, ROOTS);
                r.put('n', 1, 1, 1, ROOTS);
            }
            case TREASURE -> {
                target(r, 'n', 3, 2);
                mudBank(r);
            }
            case SHOP -> target(r, 's', 0, 2);
            default -> {
            }
        }
    }

    /** Glow berries in clumps under the ceiling, between them it stays dim; roots and leaves here and there. */
    private static void hangings(ThemeRoom r) {
        for (int[] vine : BERRIES) {
            int x = vine[0];
            int z = vine[1];
            int length = vine[2];
            if (r.kind == ThemeRoom.Kind.SHOP && z <= 5) {
                continue;
            }
            if (length > 1) {
                r.add(x, 7, z, "cave_vines_plant[berries=false]");
            }
            r.add(x, 8 - length, z, "cave_vines[berries=true]");
        }
        for (int i = 0; i < 26; i++) {
            int x = 1 + (int) Math.floor(r.hash(i, 1) * 19);
            int z = 1 + (int) Math.floor(r.hash(i, 2) * 19);
            r.add(x, 7, z, r.hash(i, 3) < .75 ? "hanging_roots" : LEAVES);
        }
    }

    /** Pools in two of the corners, near the boss in all of them; roots in the others, leaves over each. */
    private static void corners(ThemeRoom r) {
        for (int i = 0; i < ThemeRoom.CORNERS.length; i++) {
            int[] corner = ThemeRoom.CORNERS[i];
            int x = corner[0];
            int z = corner[1];
            int dx = corner[2];
            int dz = corner[3];
            boolean wet = r.k > .6 || (r.k > .35 ? i == 1 || i == 2 : i == 1 || i == 3);
            if (wet && !(r.kind == ThemeRoom.Kind.SHOP && z == 1)) {
                pool(r, x, z, dx, dz);
            } else {
                r.add(x, 1, z, ROOTS);
                r.add(x + dx, 1, z, ROOTS);
                r.add(x, 2, z, ROOTS);
                r.add(x, 1, z + dz, FIREFLIES);
            }
            for (int a = 0; a < 4; a++) {
                for (int b = 0; b < 4 - a; b++) {
                    r.add(x + dx * a, 7, z + dz * b, LEAVES);
                    if (a + b < 2) {
                        r.add(x + dx * a, 6, z + dz * b, LEAVES);
                    }
                }
            }
        }
    }

    /** Water in a corner, held by a rim of mud bricks, with sugar cane and a lily pad. */
    private static void pool(ThemeRoom r, int x, int z, int dx, int dz) {
        int width = 3;
        int depth = r.k > .6 ? 3 : 2;
        for (int i = 0; i <= width; i++) {
            for (int j = 0; j <= depth; j++) {
                if (i == width && j == depth) {
                    continue;
                }
                boolean rim = i == width || j == depth;
                r.set(x + dx * i, 1, z + dz * j,
                        !rim ? "water" : r.hash(i, j, x) < .3 ? MUDDY_ROOTS : "mud_brick_slab");
            }
        }
        r.set(x + dx, 2, z + dz, "lily_pad");
        r.set(x, 1, z, MUDDY_ROOTS);
        r.set(x, 2, z, "sugar_cane");
        r.set(x, 3, z, "sugar_cane");
    }

    /** A post of the wall: roots run out from its foot, leaves hang at its head, a lantern on two of the sides. */
    private static void post(ThemeRoom r, char s, int along) {
        boolean stall = r.kind == ThemeRoom.Kind.SHOP && s == 'n';
        if ((s == 'n' || s == 's') && !stall) {
            r.hang(s, along, 1, 6, FENCE);
            r.hang(s, along, 1, 5, "lantern[hanging=true]");
        }
        r.hang(s, along, 1, 1, ROOTS);
        if (r.hash(along, s) < .5) {
            r.hang(s, along, 2, 1, ROOTS);
        }
        r.hang(s, along, 1, 7, LEAVES);
        if (r.isAir(s, along, 1, 3) && r.hash(along, s, 5) < .4 + r.k) {
            r.hang(s, along, 1, 4, arrows("{in}", 2, along + 40));
        }
    }

    /** What grows at the foot of the wall and down from its top, and the arrows in it. */
    private static void growth(ThemeRoom r, char s, int along) {
        double h = r.hash(along, s);
        double g = r.hash(along, s, 5);
        if (h < .18) {
            r.hang(s, along, 1, 1, g < .5 ? "red_mushroom" : "brown_mushroom");
        } else if (h < .42) {
            r.hang(s, along, 1, 1, "fern");
        } else if (h < .5) {
            r.hang(s, along, 1, 1, FIREFLIES);
        }
        boolean stall = r.kind == ThemeRoom.Kind.SHOP && s == 'n';
        if (g < .22 && !stall) {
            r.hang(s, along, 1, 6, "vine[{out}=true]");
            if (g < .14) {
                r.hang(s, along, 1, 5, "vine[{out}=true]");
            }
        }
        if (g > 1 - r.k * .8) {
            r.hang(s, along, 1, 2 + (int) Math.floor(h * 3),
                    arrows("{in}", 1 + (int) Math.floor(r.k * 2.6), along + 20));
        }
    }

    /** A target on a post, {@code y} high, arrows in it; near the boss a skull on top. */
    private static void target(ThemeRoom r, char s, int along, int y) {
        for (int below = 1; below < y; below++) {
            r.put(s, along, 1, below, FENCE);
        }
        r.put(s, along, 1, y, "target");
        r.put(s, along, 2, y, arrows("{in}", 2 + Math.round(r.k * 3), along + 9));
        if (r.k > .6) {
            r.put(s, along, 1, y + 1, "skeleton_skull[rotation={look}]");
        }
    }

    /** The treasure stands before a bank of mud with a sunken chest in it. */
    private static void mudBank(ThemeRoom r) {
        for (int along = -3; along <= 3; along++) {
            r.put(r.back, along, 1, 1, Math.abs(along) == 3 ? ROOTS : PACKED_MUD);
        }
        r.put(r.back, 0, 1, 2, "chest[facing={in}]");
        for (int g = -1; g <= 1; g += 2) {
            r.put(r.back, g, 1, 2, "mud_brick_slab");
            r.put(r.back, g * 2, 1, 2, "fern");
        }
        r.put(r.back, -2, 2, 1, "raw_gold_block");
        r.put(r.back, 2, 2, 1, ROOTS);
    }
}
