package moe.mchdf.util.dungeon;

/** 바람이 깎은 구리 첨탑: a tower of tuff and copper that the wind scours brighter the nearer the caster. */
final class ThemeGaleCaster extends FloorTheme {

    private static final String TUFF = "tuff_bricks";
    private static final String POLISHED = "polished_tuff";
    private static final String CHISELED = "chiseled_tuff_bricks";
    private static final String BULB = "copper_bulb[lit=true]";
    private static final String HANGING_LANTERN = "copper_lantern[hanging=true]";
    /** How green copper has turned, from bright to old. */
    private static final String[] AGES = {"", "exposed_", "weathered_", "oxidized_"};
    /** A wheel of four bent blades, seven blocks across. */
    private static final String[] WHEEL = {
            ".##....",
            ".##..##",
            "..#.###",
            ".......",
            "###.#..",
            "##..##.",
            "....##."};

    // ---- copper -------------------------------------------------------------------------

    /**
     * The age of a copper block as the start of its name. The wind scours the green off: the nearer the boss, the
     * brighter; {@code n} from 0 to 1 makes blocks differ.
     */
    private static String age(double k, double n) {
        return AGES[Math.clamp(Math.round((1 - k) * 3.3 + (n - .5) * 1.7 - .15), 0, 3)];
    }

    private static String age(ThemeRoom r, double a, double b, double c) {
        return age(r.k, r.hash(a, b, c));
    }

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under || c.corner || c.row == 0) {
            return POLISHED;
        }
        int off = Math.abs(c.along);
        if (off == 4 || off == 8) {
            return c.row == 6 ? POLISHED : age(c.k, c.n) + (c.row == 4 ? "chiseled_copper" : "cut_copper");
        }
        if (c.row == 5) {
            return age(c.k, c.n) + "cut_copper";
        }
        if (c.row == 6) {
            return c.along % 2 != 0 ? CHISELED : TUFF;
        }
        // Panels the wind has torn out, down to the grating behind.
        long panel = Math.round(c.along / 4.0);
        double torn = ThemeRoom.chance(panel, c.side + c.room.gx * 5, c.room.gz * 3 + 2);
        if (torn < .1 + c.k * .5 && off > 4 && off < 8 && (c.n > .2 || c.row > 1)) {
            return age(c.k, c.n2) + "copper_grate";
        }
        if (c.n > .93) {
            String age = age(c.k, c.n2);
            return age.isEmpty() ? "copper_block" : age + "copper";
        }
        return c.n < .14 ? CHISELED : c.n < .26 ? "tuff" : TUFF;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (c.top) {
            return c.along == 0 ? BULB : c.boss ? "cut_copper" : POLISHED;
        }
        if (c.row == 0) {
            return "chiseled_tuff";
        }
        return c.boss ? "chiseled_copper" : age(c.k, c.n) + "chiseled_copper";
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return age(c.k, c.n) + "cut_copper";
        }
        if (c.edge == 1) {
            return POLISHED;
        }
        if (c.far < 1.2) {
            return age(c.k, .5) + "chiseled_copper";
        }
        if (c.far < 7.9) {
            // A whirl of three arms.
            double whirl = StrictMath.sin(c.angle() * 3 + c.far * .78);
            if (whirl > .55) {
                return age(c.k, .35 + c.n * .3) + "cut_copper";
            }
            return whirl > .1 ? POLISHED : c.n < .12 ? "tuff" : TUFF;
        }
        return c.n < .16 ? "tuff" : c.n < .3 ? POLISHED : TUFF;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        // A shaft of grating over the fan, and beams with a light where they cross.
        if (c.square() <= 3) {
            return age(c.k, c.n) + (c.square() == 3 ? "cut_copper" : "copper_grate");
        }
        boolean beamX = c.x % 6 == 4;
        boolean beamZ = c.z % 6 == 4;
        if (beamX && beamZ) {
            return BULB;
        }
        return beamX || beamZ ? age(c.k, c.n) + "cut_copper" : c.n < .2 ? POLISHED : TUFF;
    }

    // The tower before the storm: every sheet of copper in its place, rubbed bright by the wind.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || ThemeRoom.mod(c.along, 4) == 0) {
            return c.row == 0 || c.row == 6 ? CHISELED : POLISHED;
        }
        return switch (c.row) {
            case 0 -> "chiseled_tuff";
            case 3 -> "chiseled_copper";
            case 5 -> "copper_block";
            case 6 -> POLISHED;
            default -> "cut_copper";
        };
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "chiseled_tuff";
        }
        if (c.far < 1.3) {
            return "chiseled_copper";
        }
        boolean arm = StrictMath.sin(c.angle() * 4 + c.far * .62) > .15;
        return c.far <= 8.4 && arm ? "cut_copper" : POLISHED;
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return BULB;
        }
        if (c.edge == 0) {
            return CHISELED;
        }
        boolean arm = StrictMath.sin(c.angle() * 4 - c.far * .5) > .2;
        return c.far < 8.6 && arm ? "copper_block" : POLISHED;
    }

    @Override
    String hiddenDoor() {
        return "chiseled_tuff";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return CHISELED;
    }

    @Override
    Stall stall() {
        return new Stall("cut_copper", "tuff_brick_wall[up=true]", "cyan_wool", "white_wool", "copper_lantern",
                "barrel[facing=up]");
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, switch (y) {
                case 1, 7 -> POLISHED;
                case 4 -> BULB;
                case 3, 5 -> age(r, x, y, z) + "chiseled_copper";
                default -> age(r, x, y, z) + "cut_copper";
            });
        }
        for (char side : ThemeRoom.SIDES) {
            int dx = ThemeRoom.dx(side);
            int dz = ThemeRoom.dz(side);
            String facing = ThemeRoom.name(ThemeRoom.opposite(side));
            r.set(x + dx, 7, z + dz, age(r, x, dx, dz) + "cut_copper_stairs[facing=" + facing + ",half=top]");
            r.set(x + dx, 1, z + dz, "tuff_brick_stairs[facing=" + facing + "]");
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i == 0 ? CHISELED : TUFF);
        r.set(x, 2, z, switch (i) {
            case 0 -> age(r.k, .4) + "chiseled_copper";
            case 3 -> "tuff_brick_slab";
            default -> age(r, x, z, 0) + "copper_grate";
        });
    }

    @Override
    void dress(ThemeRoom r) {
        boolean shop = r.kind == ThemeRoom.Kind.SHOP;
        fan(r);
        for (char s : ThemeRoom.SIDES) {
            boolean stall = shop && s == 'n';
            for (int g = -1; g <= 1; g += 2) {
                pilaster(r, s, g * 8);
                if (!stall) {
                    pilaster(r, s, g * 4);
                    r.hang(s, g * 4, 1, 6, age(r, g * 4, 5, 0) + "copper_chain[axis=y]");
                    r.hang(s, g * 4, 1, 5, HANGING_LANTERN);
                    between(r, s, g * 6);
                }
            }
        }
        for (int[] corner : ThemeRoom.CORNERS) {
            if (shop && corner[1] == 1) {
                r.add(corner[0], 1, corner[1], "barrel[facing=up]");
            } else {
                shaft(r, corner[0], corner[1], corner[2], corner[3]);
            }
        }
        // Chains from the ceiling beams, longer towards the boss.
        int links = r.k > .6 ? 2 : 1;
        for (int[] at : new int[][]{{4, 10}, {16, 10}, {10, 4}, {10, 16}}) {
            for (int i = 0; i < links; i++) {
                r.add(at[0], 7 - i, at[1], age(r, at[0], at[1], i) + "copper_chain[axis=y]");
            }
            r.add(at[0], 7 - links, at[1], HANGING_LANTERN);
        }
        if (r.kind == ThemeRoom.Kind.START && r.fits('w', -3, 3)) {
            windmill(r);
        }
        if (r.kind == ThemeRoom.Kind.TREASURE) {
            vault(r);
        }
    }

    /** A great fan under the ceiling with a light in its hub, the blades bent the way it turns. */
    private static void fan(ThemeRoom r) {
        r.set(10, 7, 10, age(r, 1, 0, 0) + "chiseled_copper");
        r.set(10, 6, 10, BULB);
        r.add(10, 5, 10, age(r, 3, 0, 0) + "copper_grate");
        // Smaller where pillars stand round it.
        int length = r.kind == ThemeRoom.Kind.COMBAT ? 3 : 4;
        for (char side : ThemeRoom.SIDES) {
            int dx = ThemeRoom.dx(side);
            int dz = ThemeRoom.dz(side);
            char bend = ThemeRoom.right(side);
            for (int i = 1; i <= length; i++) {
                int wide = i == 1 ? 0 : i < length ? 1 : 2;
                for (int j = 0; j <= wide; j++) {
                    String half = wide > 0 && j == wide ? "top" : "bottom";
                    r.set(10 + dx * i + ThemeRoom.dx(bend) * j, 7, 10 + dz * i + ThemeRoom.dz(bend) * j,
                            age(r, i, dx, dz + j) + "cut_copper_slab[type=" + half + "]");
                }
            }
        }
    }

    /** Head and foot of a pilaster before a copper band of the wall. */
    private static void pilaster(ThemeRoom r, char s, int along) {
        r.hang(s, along, 1, 7, age(r, along, 7, 0) + "cut_copper_stairs[facing={out},half=top]");
        r.hang(s, along, 1, 1, age(r, along, 1, 0) + "cut_copper_stairs[facing={out}]");
    }

    /** What stands between two pilasters, what the wind has pulled out of the wall there, and a torn cloth it has left. */
    private static void between(ThemeRoom r, char s, int along) {
        double h = r.hash(along, s);
        if (h < .4) {
            r.hang(s, along, 1, 1, "decorated_pot[sherd=" + (h < .2 ? "guster" : "flow") + "]");
        } else if (h < .7) {
            r.hang(s, along, 1, 1, "tuff_brick_slab");
            r.hang(s, along + 1, 1, 1, "tuff_brick_stairs[facing={left}]");
        } else if (h < .85) {
            r.hang(s, along, 1, 1, "barrel[facing=up]");
        }
        if (r.k > .5) {
            r.hang(s, along - 1, 1, 1, "tuff_brick_stairs[facing={right}]");
            r.hang(s, along, 2, 1, age(r, along, 2, 0) + "cut_copper_slab");
        }
        if (r.k > .6) {
            r.hang(s, along + 1, 2, 1, "tuff_brick_slab");
        }
        if (r.hash(along, s, 5) < .55) {
            r.hang(s, along, 1, 5, "cloth[facing={in},color=" + (along > 0 ? "cyan" : "white")
                    + ",torn=" + (1 + (int) Math.floor(r.k * 3)) + "]");
        }
    }

    /** A pipe of grating up a corner, with a light in it, on a stepped foot. */
    private static void shaft(ThemeRoom r, int x, int z, int dx, int dz) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y == 1 ? CHISELED : y == 4 ? BULB : age(r, x, y, z) + "copper_grate");
        }
        String alongX = "stairs[facing=" + (dx > 0 ? "west" : "east");
        String alongZ = "stairs[facing=" + (dz > 0 ? "north" : "south");
        r.add(x + dx, 1, z, "tuff_brick_" + alongX + "]");
        r.add(x, 1, z + dz, "tuff_brick_" + alongZ + "]");
        r.add(x + dx, 7, z, age(r, x, 0, 0) + "cut_copper_" + alongX + ",half=top]");
        r.add(x, 7, z + dz, age(r, z, 0, 0) + "cut_copper_" + alongZ + ",half=top]");
    }

    /** A small windmill in the west wall that greets the party. */
    private static void windmill(ThemeRoom r) {
        for (int along = -3; along <= 3; along++) {
            for (int up = -3; up <= 3; up++) {
                boolean rim = Math.abs(along) == 3 || Math.abs(up) == 3;
                String state = along == 0 && up == 0 ? BULB
                        : WHEEL[3 - up].charAt(along + 3) == '#' ? "oxidized_copper" : rim ? POLISHED : ThemeRoom.AIR;
                r.put('w', along, 0, 4 + up, "black_concrete");
                r.put('w', along, 1, 4 + up, state);
            }
        }
    }

    /** A vault between two posts of copper with lanterns. */
    private static void vault(ThemeRoom r) {
        r.put(r.back, 0, 1, 1, CHISELED);
        r.put(r.back, 0, 1, 2, "vault[facing={in},vault_state=active]");
        r.put(r.back, 0, 1, 3, "tuff_brick_slab");
        for (int g = -1; g <= 1; g += 2) {
            r.put(r.back, g, 1, 1, POLISHED);
            r.put(r.back, g, 1, 2, age(r, g, 0, 0) + "chiseled_copper");
            r.put(r.back, g, 1, 3, "copper_lantern");
            r.put(r.back, g * 2, 1, 1, "tuff_brick_stairs[facing={out}]");
        }
    }
}
