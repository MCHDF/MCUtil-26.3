package moe.mchdf.util.dungeon;

/** 약탈단의 목책 요새: a raiders' den of tents and loot behind logs something with horns breaks through. */
final class ThemeRaidChief extends FloorTheme {

    private static final String BARREL = "barrel[facing=up]";
    /** A barrel that lies on its side, its lid towards the room. */
    private static final String BARREL_LYING = "barrel[facing={in}]";
    private static final String CAMPFIRE = "campfire[lit=true]";
    private static final String LANTERN = "lantern[hanging=true]";
    /** The raiders' banner, without the closing bracket. */
    private static final String OMEN = "flag[facing={in},color=white,marks=rhombus:cyan+stripe_bottom:light_gray"
            + "+stripe_center:gray+border:light_gray+stripe_middle:black+half_horizontal:light_gray+circle:light_gray"
            + "+border:black,big=2.1";
    private static final String FLAG = OMEN + "]";
    /** A hole one could walk through, as steps along the wall and heights. */
    private static final int[][] HOLE = {{-2, 2}, {-1, 1}, {-1, 2}, {-1, 3}, {0, 1}, {0, 2}, {0, 3}, {0, 4},
            {1, 1}, {1, 2}, {1, 3}, {1, 4}, {2, 2}, {2, 3}};

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.under) {
            return "cobblestone";
        }
        if (c.over) {
            return "blue_terracotta";
        }
        if (c.corner) {
            return "dark_oak_log";
        }
        // Trunk beside trunk, some a block higher than others, and the evening sky over them.
        int high = c.room.hash(c.along, c.side, 4) < .45 ? 6 : 5;
        if (c.row >= high) {
            return "blue_terracotta";
        }
        if (c.row == 3) {
            return "stripped_spruce_log[axis={axis}]";
        }
        if (c.row == 0 && c.n < .7) {
            return c.n < .34 ? "mossy_cobblestone" : "cobblestone";
        }
        return trunk(c);
    }

    /** The wood of the trunk at that place of the palisade. */
    private static String trunk(ThemeRoom.Cell c) {
        double h = c.room.hash(c.side * 3.1, c.along);
        return h < .34 ? "spruce_log" : h < .62 ? "oak_log" : h < .82 ? "dark_oak_log" : "stripped_spruce_log";
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return c.top ? "stripped_dark_oak_log[axis={axis}]" : "stripped_dark_oak_log";
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .4 ? "cobblestone" : c.n < .6 ? "mossy_cobblestone" : "podzol";
        }
        // Boards laid over the mud where everyone walks.
        if (c.path || !c.room.combat() && c.far < 3.4) {
            return c.n < .1 ? "coarse_dirt" : c.z % 4 == 1 ? "dark_oak_planks" : "spruce_planks";
        }
        return c.p > .58 ? "podzol" : c.p > .38 ? "coarse_dirt" : "packed_mud";
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        return c.z % 4 == 2 ? "dark_oak_log[axis=x]" : c.x % 4 < 2 ? "light_gray_wool" : "gray_wool";
    }

    // The raiders' great tent on a quiet day: striped cloth, bales along the walls, a floor of boards.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        int m = ThemeRoom.mod(c.along, 5);
        if (c.corner || m == 0) {
            return "stripped_spruce_log[axis=y]";
        }
        if (c.row == 0) {
            return "hay_block[axis={axis}]";
        }
        if (c.row == 3) {
            return "stripped_dark_oak_log[axis={axis}]";
        }
        if (c.row < 3) {
            return "spruce_planks";
        }
        return m % 2 != 0 ? "cyan_terracotta" : "white_wool";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "stripped_spruce_log[axis=" + c.lies() + "]";
        }
        int d = c.diamond();
        if (d < 2 || d == 4 || d == 8) {
            return "white_wool";
        }
        if (d < 9) {
            return "cyan_terracotta";
        }
        return c.z % 3 == 0 ? "stripped_dark_oak_log[axis=x]" : "spruce_planks";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return "shroomlight";
        }
        if (c.x % 4 == 0) {
            return "stripped_spruce_log[axis=z]";
        }
        return c.z / 2 % 2 != 0 ? "cyan_terracotta" : "white_wool";
    }

    @Override
    String hiddenDoor() {
        return "spruce_planks";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return BARREL;
    }

    @Override
    Stall stall() {
        return new Stall("dark_oak_planks", "dark_oak_fence", "gray_wool", "white_wool", "lantern", BARREL);
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y == 3 || y == 6 ? "dark_oak_log" : "stripped_spruce_log");
        }
        for (char side : ThemeRoom.SIDES) {
            int dx = ThemeRoom.dx(side);
            r.set(x + dx, 7, z + ThemeRoom.dz(side), "dark_oak_log[axis=" + (dx != 0 ? "x" : "z") + "]");
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        String log = "spruce_log[axis=" + axis + "]";
        r.set(x, 1, z, log);
        r.set(x, 2, z, i == 0 || i == 3 ? BARREL : i == 1 ? "hay_block[axis=" + axis + "]" : log);
    }

    @Override
    void dress(ThemeRoom r) {
        // Beams under the canvas, with lanterns on chains.
        for (int z : new int[]{6, 14}) {
            for (int x = 1; x < 20; x++) {
                r.add(x, 7, z, "stripped_spruce_log[axis=x]");
            }
            for (int x = 4; x <= 16; x += 6) {
                r.add(x, 6, z, "iron_chain");
                r.add(x, 5, z, LANTERN);
            }
        }
        // Props that hold the palisade up.
        for (char s : ThemeRoom.SIDES) {
            for (int along = -5; along <= 5; along += 10) {
                if (!r.free(s, along)) {
                    continue;
                }
                for (int y = 1; y <= 7; y++) {
                    r.hang(s, along, 1, y, y == 4 ? "stripped_dark_oak_log[axis={thru}]" : "dark_oak_log");
                }
            }
        }
        switch (r.kind) {
            case START -> camp(r);
            case COMBAT -> yard(r);
            case TREASURE -> loot(r);
            case SHOP -> market(r);
            case HARD -> ruin(r);
            default -> {
            }
        }
        knit(r);
    }

    // ---- the rooms ----------------------------------------------------------------------

    /** The start: a camp whose guard has only just left. */
    private static void camp(ThemeRoom r) {
        tent(r, 'n', 0, 4);
        tower(r, ThemeRoom.CORNERS[1]);
        r.put('n', 4, 3, 1, CAMPFIRE);
        r.put('n', 3, 5, 1, "stripped_spruce_log[axis={axis}]");
        r.put('n', 6, 3, 1, "stripped_spruce_log[axis={thru}]");
        gored(r, 'e', -6);
        r.put('e', 7, 1, 6, FLAG);
        r.put('n', -7, 1, 1, BARREL);
        r.put('n', -8, 1, 1, BARREL_LYING);
        r.put('n', -8, 1, 2, BARREL);
        r.put('n', -7, 2, 1, "hay_block");
        r.put('n', -7, 1, 6, FLAG);
    }

    /** A fight: two watchtowers, targets and fires. */
    private static void yard(ThemeRoom r) {
        tower(r, ThemeRoom.CORNERS[1]);
        tower(r, ThemeRoom.CORNERS[2]);
        r.hang('n', -7, 1, 6, tornFlag(3));
        r.hang('n', 7, 1, 6, tornFlag(6));
        r.hang('e', 7, 1, 6, FLAG);
        gored(r, 'e', -6);
        gored(r, 'n', -4);
        r.put('n', -8, 1, 1, BARREL);
        r.put('n', -8, 2, 1, "hay_block");
        r.put('n', -7, 1, 1, BARREL_LYING);
        r.put('n', -8, 1, 2, BARREL);
        for (int g = -1; g <= 1; g += 2) {
            r.hang('w', g * 4, 1, 1, CAMPFIRE);
            r.hang('e', g * 4, 1, 1, CAMPFIRE);
            r.hang('s', g * 7, 1, 1, "target");
            r.hang('s', g * 7, 1, 2, "target");
        }
    }

    /** The treasure: what was raided piled up at the east wall, beside a cage. */
    private static void loot(ThemeRoom r) {
        cage(r, 'n', 1);
        tower(r, ThemeRoom.CORNERS[1]);
        stock(r, ThemeRoom.CORNERS[1]);
        tent(r, 's', 2, 3);
        r.put('s', -7, 1, 1, "hay_block");
        r.put('s', -7, 1, 2, BARREL);
        r.put('s', -8, 1, 1, BARREL_LYING);
        for (int along = -3; along <= 3; along++) {
            r.put('e', along, 1, 1, BARREL_LYING);
            if (Math.abs(along) < 3) {
                r.put('e', along, 1, 2, along % 2 != 0 ? "hay_block[axis={axis}]" : BARREL);
            }
            if (Math.abs(along) < 2) {
                r.put('e', along, 2, 1, along != 0 ? "gold_block" : "raw_gold_block");
            }
        }
        r.put('e', 0, 1, 3, "chest[facing=west]");
        r.put('e', 2, 2, 1, "chest[facing=west]");
        r.put('e', -2, 2, 1, "chest[facing=west]");
        r.put('e', 6, 1, 6, FLAG);
        r.put('n', -7, 1, 6, FLAG);
        r.put('n', -7, 1, 1, CAMPFIRE);
        r.put('n', -3, 1, 1, "hay_block");
        gored(r, 'n', -4);
    }

    /** The shop: the merchant has rented a place among the tents. */
    private static void market(ThemeRoom r) {
        tower(r, ThemeRoom.CORNERS[0]);
        tent(r, 'w', 0, 4);
        r.put('n', 7, 1, 6, FLAG);
        r.put('n', 7, 1, 1, CAMPFIRE);
        r.put('n', 8, 1, 1, "hay_block");
        r.put('w', 4, 3, 1, CAMPFIRE);
        gored(r, 'e', -6);
        gored(r, 's', 5);
        cage(r, 's', 0);
    }

    /** A hard fight: something has gone straight through the walls. */
    private static void ruin(ThemeRoom r) {
        breach(r, 'n', -1);
        breach(r, 'e', 6);
        gored(r, 'w', -6);
        tower(r, ThemeRoom.CORNERS[1]);
        cage(r, 'n', -7);
        r.hang('n', 4, 1, 6, tornFlag(7));
        r.hang('n', 4, 1, 1, CAMPFIRE);
        r.hang('e', 3, 1, 1, CAMPFIRE);
        r.hang('e', -4, 1, 1, CAMPFIRE);
        r.hang('w', 7, 1, 1, "hay_block");
        r.hang('w', 7, 1, 2, BARREL);
        r.hang('s', 7, 1, 1, CAMPFIRE);
        r.hang('w', 5, 2, 1, "spruce_log[axis={axis}]");
    }

    // ---- the pieces ---------------------------------------------------------------------

    private static String tornFlag(int torn) {
        return OMEN + ",torn=" + torn + "]";
    }

    /** A block of a tower, {@code i} and {@code j} steps from its corner into the room. */
    private static void inCorner(ThemeRoom r, int[] corner, int i, int j, int y, String state) {
        r.set(corner[0] + corner[2] * i, y, corner[1] + corner[3] * j, state);
    }

    /** A watchtower in a corner: four posts, a deck with a rail, a canvas roof. */
    private static void tower(ThemeRoom r, int[] corner) {
        for (int i = 0; i <= 2; i += 2) {
            for (int j = 0; j <= 2; j += 2) {
                for (int y = 1; y <= 7; y++) {
                    inCorner(r, corner, i, j, y, y > 4 ? "dark_oak_fence" : "dark_oak_log");
                }
            }
        }
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                inCorner(r, corner, i, j, 4, "spruce_planks");
                inCorner(r, corner, i, j, 7, (i + j) % 2 != 0 ? "gray_wool" : "light_gray_wool");
            }
        }
        inCorner(r, corner, 2, 1, 5, "dark_oak_fence");
        inCorner(r, corner, 1, 2, 5, "dark_oak_fence");
        inCorner(r, corner, 1, 0, 5, BARREL);
        inCorner(r, corner, 0, 1, 5, "target");
        inCorner(r, corner, 1, 1, 6, LANTERN);
        inCorner(r, corner, 0, 1, 1, "hay_block");
        inCorner(r, corner, 1, 0, 1, BARREL);
    }

    /** More supplies under a tower. */
    private static void stock(ThemeRoom r, int[] corner) {
        inCorner(r, corner, 1, 1, 1, BARREL);
        inCorner(r, corner, 1, 0, 2, "hay_block[axis=x]");
    }

    /** A tent of striped canvas, {@code length} blocks deep, its back against the wall. */
    private static void tent(ThemeRoom r, char s, int along, int length) {
        for (int d = 1; d <= length; d++) {
            String cloth = d % 2 != 0 ? "white_wool" : "gray_wool";
            for (int y = 1; y <= 2; y++) {
                r.put(s, along - 3 + y, d, y, cloth + "_stairs[facing={right}]");
                r.put(s, along + 3 - y, d, y, cloth + "_stairs[facing={left}]");
            }
            r.put(s, along, d, 3, cloth + "_slab");
        }
        r.put(s, along, 1, 2, "black_wool");
        r.put(s, along - 1, 1, 1, "black_wool");
        r.put(s, along, 1, 1, "hay_block");
        r.put(s, along + 1, 1, 1, "black_wool");
        r.put(s, along, length, 2, LANTERN);
        r.put(s, along + 1, 2, 1, "hay_block");
    }

    /** A cage of iron, and what is left of whoever sat in it. */
    private static void cage(ThemeRoom r, char s, int along) {
        for (int i = -1; i <= 1; i++) {
            for (int y = 1; y <= 3; y++) {
                if (i != 0) {
                    r.put(s, along + i, 1, y, "iron_bars");
                    r.put(s, along + i, 2, y, "iron_bars");
                }
                r.put(s, along + i, 3, y, i != 0 ? "dark_oak_log" : "iron_bars");
            }
            r.put(s, along + i, 1, 4, "spruce_slab");
            r.put(s, along + i, 2, 4, "spruce_slab");
            r.put(s, along + i, 3, 4, "dark_oak_log[axis={axis}]");
        }
        r.put(s, along, 2, 1, "skeleton_skull[rotation={look}]");
        r.put(s, along, 1, 1, "hay_block");
    }

    /** Two holes where a pair of horns came through the logs. */
    private static void gored(ThemeRoom r, char s, int along) {
        if (!r.fits(s, along - 1, along + 1)) {
            return;
        }
        for (int i = -1; i <= 1; i += 2) {
            r.put(s, along + i, 0, 3, "black_concrete");
            r.hang(s, along + i, 1, 3, splinter("{in}", 7, 5));
        }
    }

    /** Where something has broken in through the logs: the hole, splinters round it and rubble before it. */
    private static void breach(ThemeRoom r, char s, int along) {
        if (!r.fits(s, along - 2, along + 3)) {
            return;
        }
        for (int[] at : HOLE) {
            r.put(s, along + at[0], 0, at[1], "black_concrete");
        }
        r.put(s, along - 2, 1, 3, splinter("{right}", 18, 6));
        r.put(s, along - 2, 1, 1, splinter("{right}", 14, 8));
        r.put(s, along + 2, 1, 4, splinter("{left}", 17, 6));
        r.put(s, along + 3, 1, 2, splinter("{left}", 20, 7));
        r.put(s, along, 1, 5, splinter("down", 16, 7));
        r.put(s, along - 1, 1, 4, splinter("down", 12, 6));
        r.hang(s, along - 1, 2, 1, "spruce_log[axis={thru}]");
        r.hang(s, along + 1, 1, 1, "cobblestone");
        r.hang(s, along + 2, 1, 1, "spruce_slab");
        r.hang(s, along + 1, 2, 1, "spruce_slab");
        r.hang(s, along, 2, 1, "cobblestone_slab");
    }

    private static String splinter(String dir, int length, int width) {
        return "fang[dir=" + dir + ",of=stripped_oak_log,long=" + length + ",wide=" + width + "]";
    }

    /** Bars and fences take hold of what stands beside them. */
    private static void knit(ThemeRoom r) {
        for (int x = 1; x < 20; x++) {
            for (int z = 1; z < 20; z++) {
                for (int y = 1; y < 8; y++) {
                    String state = r.get(x, y, z);
                    if (!state.equals("iron_bars") && !state.equals("dark_oak_fence")) {
                        continue;
                    }
                    StringBuilder held = new StringBuilder();
                    for (char side : ThemeRoom.SIDES) {
                        if (holds(state, r.get(x + ThemeRoom.dx(side), y, z + ThemeRoom.dz(side)))) {
                            held.append(held.isEmpty() ? "" : ",").append(ThemeRoom.name(side)).append("=true");
                        }
                    }
                    if (!held.isEmpty()) {
                        r.set(x, y, z, state + "[" + held + "]");
                    }
                }
            }
        }
    }

    /** Whether a bar or fence takes hold of that neighbour: its own kind, or something whole. */
    private static boolean holds(String state, String beside) {
        return beside.startsWith(state) || beside.contains("log") || beside.contains("planks")
                || beside.endsWith("cobblestone") || beside.contains("concrete");
    }
}
