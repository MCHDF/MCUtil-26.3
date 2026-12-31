package moe.mchdf.util.dungeon;

/** 녹아내리는 하수도: an old sewer whose pipes leak slime, thicker the nearer the lord. */
final class ThemeSlimeLord extends FloorTheme {

    private static final String DARK = "dark_prismarine";
    private static final String BRICKS = "prismarine_bricks";
    private static final String SLIME = "slime_block";
    private static final String LAMP = "verdant_froglight";
    private static final String BARREL = "barrel[facing=up]";

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return "stone_bricks";
        }
        if (c.corner) {
            return DARK;
        }
        int off = Math.abs(c.along);
        if (off == 6) {
            return c.row == 0 || c.row == 6 ? BRICKS : DARK;
        }
        if (c.row == 0) {
            return c.n < .6 ? "mossy_cobblestone" : "moss_block";
        }
        if (c.row == 4) {
            return off % 3 == 0 ? "chiseled_stone_bricks" : DARK;
        }
        if (c.row == 6) {
            return DARK;
        }
        // The damp rises from below.
        double wet = c.p * 1.1 - c.row * .05;
        if (wet > .55) {
            return "mossy_stone_bricks";
        }
        if (wet > .43) {
            return "mossy_cobblestone";
        }
        return c.n < .7 ? "stone_bricks" : "mossy_stone_bricks";
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (c.top) {
            return BRICKS;
        }
        if (c.boss) {
            return c.row == 1 ? LAMP : BRICKS;
        }
        return DARK;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .5 ? "mossy_cobblestone" : DARK;
        }
        // A drain in the middle where all of it runs together.
        if (!c.room.combat() && c.far < 3.4) {
            if (c.far > 2.4) {
                return BRICKS;
            }
            boolean spoke = Math.abs(c.dx) == Math.abs(c.dz) || c.dx == 0 || c.dz == 0;
            return c.far < 1.2 || spoke ? DARK : "cobbled_deepslate";
        }
        // A gutter round the room with a lid of dark stone.
        if (c.square() == 6) {
            return DARK;
        }
        if (c.path) {
            return c.n < .75 ? "stone_bricks" : "andesite";
        }
        if (c.p > .55) {
            return "mossy_cobblestone";
        }
        if (c.p > .42) {
            return "tuff";
        }
        return c.n < .5 ? "cobblestone" : "mossy_stone_bricks";
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.lamp && (c.x + c.z) % 8 == 0) {
            return LAMP;
        }
        if (Math.abs(c.dx) == 5 || Math.abs(c.dz) == 5) {
            return DARK;
        }
        return c.n < .4 ? "mossy_stone_bricks" : "stone_bricks";
    }

    // The sewer while it still ran clear: tiles, rims of light stone and a wide drain.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || ThemeRoom.mod(c.along, 5) == 0) {
            return c.row == 0 || c.row == 6 ? "chiseled_stone_bricks" : "polished_andesite";
        }
        return switch (c.row) {
            case 0, 6 -> "stone_bricks";
            case 1, 4 -> DARK;
            case 5 -> "polished_andesite";
            default -> BRICKS;
        };
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "polished_andesite";
        }
        if (c.far < 1.3) {
            return "chiseled_stone_bricks";
        }
        if (c.far < 5.4) {
            return c.far > 4.3 ? "polished_andesite" : c.ray(8, 0) < .5 ? BRICKS : DARK;
        }
        // Four gutters that lead to the drain, and one round the room.
        if (c.dx == 0 || c.dz == 0 || c.square() == 8) {
            return DARK;
        }
        return Math.abs(c.dx) == 1 || Math.abs(c.dz) == 1 ? "polished_andesite" : "stone_bricks";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        return c.bossLamp() ? LAMP : c.x % 5 == 0 || c.z % 5 == 0 ? "polished_andesite" : BRICKS;
    }

    @Override
    String hiddenDoor() {
        return "cracked_stone_bricks";
    }

    // ---- slime that runs and drips ------------------------------------------------------

    /** Slime that runs down a wall, in few lengths and shapes so that it stays few models. */
    private static String goo(String facing, double length, int seed) {
        return "goo[facing=" + facing + ",long=" + Math.max(8, Math.round(length / 5) * 5)
                + ",seed=" + Math.abs(seed) % 3 + "]";
    }

    private static void goo(ThemeRoom r, char s, int along, int depth, int y, double length, int seed) {
        r.hang(s, along, depth, y, goo("{in}", length, seed));
    }

    /** A drop that hangs from above. */
    private static void drop(ThemeRoom r, int x, int y, int z, double length) {
        r.add(x, y, z, "goo[drop=true,long=" + Math.max(9, Math.round(length / 4) * 4 + 1) + "]");
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return DARK;
    }

    @Override
    Stall stall() {
        return new Stall("stripped_warped_stem[axis=x]", "warped_fence", "cyan_wool", "light_gray_wool", "lantern", BARREL);
    }

    /** A pipe as thick as a pillar, with collars, and slime leaking out of its joint. */
    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y == 1 || y == 5 || y == 7 ? BRICKS : DARK);
        }
        for (char side : ThemeRoom.SIDES) {
            int dx = ThemeRoom.dx(side);
            int dz = ThemeRoom.dz(side);
            r.set(x + dx, 5, z + dz, "dark_prismarine_slab[type=top]");
            r.set(x + dx, 1, z + dz, "dark_prismarine_slab");
            if (r.hash(x + dx, z + dz, 2) < .8) {
                r.set(x + dx, 4, z + dz, goo(ThemeRoom.name(side), 10 + r.hash(x, dz, dx) * 18, x + dz + 3));
            }
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i % 3 != 0 ? "mossy_stone_bricks" : DARK);
        r.set(x, 2, z, i % 3 == 0 ? DARK : i == 1 ? "mossy_stone_bricks" : "stone_brick_slab");
        if (i < 2) {
            // Slime down both faces of the high end.
            char inner = axis == 'x' ? z < 10 ? 's' : 'n' : x > 10 ? 'w' : 'e';
            char outer = ThemeRoom.opposite(inner);
            r.add(x + ThemeRoom.dx(inner), 2, z + ThemeRoom.dz(inner), goo(ThemeRoom.name(inner), 18 + i * 8, x + z));
            r.add(x + ThemeRoom.dx(outer), 2, z + ThemeRoom.dz(outer), goo(ThemeRoom.name(outer), 26 - i * 9, x + z + 4));
        }
    }

    @Override
    void dress(ThemeRoom r) {
        boolean shop = r.kind == ThemeRoom.Kind.SHOP;
        drains(r);
        for (char s : ThemeRoom.SIDES) {
            if (!shop || s != 'n') {
                pipe(r, s);
            }
        }
        for (int i = 0; i < 4; i++) {
            if (!shop || ThemeRoom.CORNERS[i][1] != 1) {
                corner(r, i);
            }
        }
        drops(r);
        belongings(r);
    }

    /** The big drains, some of them running over. */
    private static void drains(ThemeRoom r) {
        switch (r.kind) {
            case START -> {
                drain(r, 'n', 0, false);
                drain(r, 's', 0, false);
            }
            case TREASURE -> {
                drain(r, 'n', 0, false);
                drain(r, 'e', 0, true);
            }
            case SHOP -> {
                drain(r, 's', 0, false);
                drain(r, 'w', 0, false);
            }
            case HARD -> {
                drain(r, 'n', -3, true);
                drain(r, 'n', 3, false);
            }
            default -> {
            }
        }
    }

    /** The mouth of a drain: a ring round a dark hole with bars, or with slime in it that wells out over the floor. */
    private static void drain(ThemeRoom r, char s, int along, boolean full) {
        if (!r.fits(s, along - 2, along + 2)) {
            return;
        }
        boolean alongX = s == 'n' || s == 's';
        String bars = "iron_bars[north=" + !alongX + ",south=" + !alongX + ",east=" + alongX + ",west=" + alongX + "]";
        for (int a = -2; a <= 2; a++) {
            for (int up = -2; up <= 2; up++) {
                int off = Math.abs(a) + Math.abs(up);
                if (off == 2) {
                    r.put(s, along + a, 0, 3 + up, DARK);
                    r.put(s, along + a, 1, 3 + up, DARK);
                } else if (off < 2) {
                    r.put(s, along + a, 0, 3 + up, full ? SLIME : "black_concrete");
                    if (!full) {
                        r.put(s, along + a, 1, 3 + up, bars);
                    }
                }
            }
        }
        if (!full) {
            goo(r, s, along, 2, 1, 12, along + 2);
            return;
        }
        for (int a = -1; a <= 1; a++) {
            r.put(s, along + a, 1, 1, SLIME);
        }
        r.put(s, along, 1, 2, SLIME);
        r.put(s, along, 1, 3, SLIME);
        r.put(s, along, 2, 1, SLIME);
        goo(r, s, along, 2, 2, 14, along + 5);
    }

    /** A pipe with collars along the wall under the ceiling, the slime that leaks from it, and what grows below. */
    private static void pipe(ThemeRoom r, char s) {
        for (int along = -9; along <= 9; along++) {
            r.hang(s, along, 1, 6, along % 4 == 0 ? BRICKS : DARK);
        }
        for (int along = -9; along <= 9; along++) {
            double g = r.hash(along, s, 3);
            boolean free = r.free(s, along);
            if (r.hash(along, s) < .18 + r.k * .6 && r.isAir(s, along, 1, 5)) {
                goo(r, s, along, 1, 5, 8 + Math.floor(g * (8 + r.k * 16)), along + 30);
                if (r.k > .5 && g > .45 && free) {
                    goo(r, s, along, 1, 4, 6 + Math.floor(g * 14), along + 60);
                }
            }
            if (free && g < .12) {
                r.hang(s, along, 1, 1, "moss_carpet");
            } else if (free && g > .9) {
                r.hang(s, along, 1, 1, "brown_mushroom");
            }
        }
    }

    /** The pipes come down in the corners, to barrels and a cauldron in every other one and to slime in the rest. */
    private static void corner(ThemeRoom r, int i) {
        int x = ThemeRoom.CORNERS[i][0];
        int z = ThemeRoom.CORNERS[i][1];
        int dx = ThemeRoom.CORNERS[i][2];
        int dz = ThemeRoom.CORNERS[i][3];
        for (int y = 1; y <= 6; y++) {
            r.set(x, y, z, y % 3 == 0 ? BRICKS : DARK);
        }
        if (i % 2 == (r.gx + r.gz) % 2) {
            r.set(x + dx, 1, z, "water_cauldron[level=3]");
            r.set(x, 1, z + dz, BARREL);
            r.set(x, 2, z + dz, BARREL);
            return;
        }
        r.set(x + dx, 1, z, SLIME);
        if (r.k > .5) {
            r.set(x + dx, 1, z + dz, SLIME);
            r.set(x, 1, z + dz, SLIME);
            r.set(x + dx, 2, z, SLIME);
        }
    }

    /** Drops from the ceiling, out of reach, and near the lord whole lumps of slime up there. */
    private static void drops(ThemeRoom r) {
        long many = Math.round(5 + r.k * 24);
        for (int i = 0; i < many; i++) {
            int x = 2 + (int) Math.floor(r.hash(i, 1) * 17);
            int z = 2 + (int) Math.floor(r.hash(i, 2) * 17);
            drop(r, x, 7, z, 8 + Math.floor(r.hash(i, 3) * (6 + r.k * 16)));
        }
        if (r.k > .6) {
            for (int[] at : new int[][]{{5, 5}, {15, 5}, {5, 15}, {15, 15}, {10, 6}, {10, 14}}) {
                if (r.air(at[0], 7, at[1]) || r.get(at[0], 7, at[1]).startsWith("goo")) {
                    r.set(at[0], 7, at[1], SLIME);
                    drop(r, at[0], 6, at[1], 10);
                }
            }
        }
    }

    /** What only one kind of room has. */
    private static void belongings(ThemeRoom r) {
        switch (r.kind) {
            case START -> {
                for (int along = -1; along <= 1; along++) {
                    r.put('w', along, 1, 1, "stone_brick_stairs[facing={out}]");
                }
                r.put('w', -3, 1, 1, BARREL);
                r.put('w', 3, 1, 1, "lantern");
            }
            case COMBAT -> {
                r.put('s', -7, 1, 1, BARREL);
                r.put('s', 7, 1, 1, BARREL);
            }
            case TREASURE -> {
                r.put(r.back, -3, 1, 1, "chest[facing={in}]");
                r.put(r.back, 3, 1, 1, "chest[facing={in}]");
                r.put(r.back, -4, 1, 1, "raw_gold_block");
                r.put(r.back, 4, 1, 1, "gold_block");
                r.put(r.back, 4, 1, 2, SLIME);
                r.put(r.back, 0, 2, 2, "skeleton_skull[rotation={look}]");
            }
            default -> {
            }
        }
    }
}
