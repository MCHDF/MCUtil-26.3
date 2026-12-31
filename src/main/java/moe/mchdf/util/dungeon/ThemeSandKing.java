package moe.mchdf.util.dungeon;

/** 모래에 묻힌 왕릉: a king's tomb of sandstone and gold; sand seeps in and its coffins open one by one. */
final class ThemeSandKing extends FloorTheme {

    private static final String CHISELED = "chiseled_sandstone";
    private static final String[] SHERDS = {"skull", "archer", "prize", "mourner", "heart", "arms_up"};
    /** Where a pot can stand by a wall. */
    private static final int[] POTS = {8, -8, 3, -3, 1, -1};

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return "smooth_sandstone";
        }
        if (c.corner) {
            return "cut_sandstone";
        }
        if (c.along != 0 && c.along % 6 == 0) {
            return column(c.row);
        }
        return switch (c.row) {
            case 0 -> "smooth_sandstone";
            case 5 -> c.along % 2 != 0 ? CHISELED : "blue_terracotta";
            case 6 -> "cut_sandstone";
            default -> c.p > .66 ? "sandstone" : "cut_sandstone";
        };
    }

    /** A painted column in the wall. */
    private static String column(int row) {
        return switch (row) {
            case 0, 6 -> CHISELED;
            case 4 -> "gold_block";
            case 3, 5 -> "lapis_block";
            default -> "cut_sandstone";
        };
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (c.top) {
            return c.along == 0 ? "gold_block" : "lapis_block";
        }
        if (c.boss) {
            return c.row % 2 != 0 ? "gold_block" : "lapis_block";
        }
        return CHISELED;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .3 + c.k * .6 ? "sand" : "sandstone";
        }
        int square = c.square();
        int diamond = c.diamond();
        if (square == 7) {
            return diamond % 2 != 0 ? "cut_sandstone" : "yellow_terracotta";
        }
        if (diamond == 0) {
            return "gold_block";
        }
        if (diamond == 3) {
            return "blue_terracotta";
        }
        if (square == 4 && diamond < 6) {
            return "yellow_terracotta";
        }
        return c.p > .60 ? "sandstone" : "smooth_sandstone";
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.x % 5 == 0 || c.z % 5 == 0) {
            return "cut_sandstone";
        }
        int mx = c.x % 10;
        if (mx == c.z % 10 && (mx == 2 || mx == 8)) {
            return "glowstone";
        }
        return c.n < .3 ? "sandstone" : "smooth_sandstone";
    }

    // The painted tomb, before the sand comes: a night sky with gold stars above, a sun in the floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner) {
            return "gold_block";
        }
        if (c.row == 0 || c.row == 6) {
            return "cut_red_sandstone";
        }
        if (c.row == 5) {
            return c.along % 2 != 0 ? "lapis_block" : "gold_block";
        }
        int m = ThemeRoom.mod(c.along, 5);
        if (m == 0) {
            return c.row == 1 || c.row == 4 ? "gold_block" : "lapis_block";
        }
        if (m == 2 || m == 3) {
            if (c.row == 3) {
                return "chiseled_red_sandstone";
            }
            if (c.row == 2) {
                return "orange_terracotta";
            }
        }
        return "cut_sandstone";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return (c.x + c.z) % 2 != 0 ? "lapis_block" : "cut_red_sandstone";
        }
        if (c.edge == 1) {
            return "cut_red_sandstone";
        }
        if (c.far < 2.1) {
            return "gold_block";
        }
        // The sun's disc, and eight rays that grow thinner outwards.
        boolean ray = c.far < 8 && c.ray(8, 0) < 1.35 * (1 - (c.far - 3) / 6.5);
        return c.far < 3.3 || ray ? "yellow_terracotta" : "smooth_sandstone";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return "glowstone";
        }
        return c.edge == 0 || c.lamp || (c.x * 3 + c.z * 5) % 13 == 0 ? "gold_block" : "lapis_block";
    }

    @Override
    String hiddenDoor() {
        return "sandstone";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return CHISELED;
    }

    @Override
    Stall stall() {
        return new Stall("cut_sandstone", "acacia_fence", "blue_wool", "yellow_wool", "lantern", "barrel[facing=up]");
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, switch (y) {
                case 1, 7 -> CHISELED;
                case 5 -> "gold_block";
                case 4, 6 -> "lapis_block";
                default -> "cut_sandstone";
            });
        }
        for (char side : ThemeRoom.SIDES) {
            r.set(x + ThemeRoom.dx(side), 7, z + ThemeRoom.dz(side),
                    "sandstone_stairs[facing=" + ThemeRoom.name(ThemeRoom.opposite(side)) + ",half=top]");
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i % 3 != 0 ? "cut_sandstone" : CHISELED);
        r.set(x, 2, z, i == 3 ? "smooth_sandstone_slab" : i != 0 ? "smooth_sandstone" : "lapis_block");
    }

    @Override
    void dress(ThemeRoom r) {
        for (char s : ThemeRoom.SIDES) {
            brazier(r, s, -6);
            brazier(r, s, 6);
            if (r.kind != ThemeRoom.Kind.SHOP || s != 'n') {
                coffins(r, s);
                pots(r, s);
            }
        }
        for (int[] corner : ThemeRoom.CORNERS) {
            drift(r, corner);
        }
        if (r.kind == ThemeRoom.Kind.START) {
            lyingCoffin(r, 8, 2);
        }
        if (r.kind == ThemeRoom.Kind.TREASURE) {
            gold(r);
        }
    }

    private static void brazier(ThemeRoom r, char s, int along) {
        r.hang(s, along, 1, 1, CHISELED);
        r.hang(s, along, 1, 2, "campfire[lit=true]");
    }

    /** The coffins along a wall, more of them and more of them open the nearer the king. */
    private static void coffins(ThemeRoom r, char s) {
        for (int along = -4; along <= 4; along += 8) {
            if (r.kind != ThemeRoom.Kind.START && r.free(s, along, 1) && r.hash(along, s, 1) < .5 + r.k * .4) {
                standingCoffin(r, s, along, r.hash(along, s, 2) < r.k * 1.1 - .15);
            }
        }
        if (r.kind != ThemeRoom.Kind.TREASURE && !r.door(s) && !r.hides(s)) {
            standingCoffin(r, s, 0, r.k > .6);
        }
    }

    /** A coffin on its feet: with a painted lid, or black and empty. */
    private static void standingCoffin(ThemeRoom r, char s, int along, boolean open) {
        for (int g = -1; g <= 1; g += 2) {
            for (int y = 1; y <= 3; y++) {
                r.hang(s, along + g, 1, y, "smooth_sandstone");
            }
            r.hang(s, along + g, 1, 4, "smooth_sandstone_stairs[facing={out}]");
        }
        for (int y = 1; y <= 3; y++) {
            r.hang(s, along, 1, y, open ? "black_concrete" : y == 2 ? "lapis_block" : "gold_block");
        }
        r.hang(s, along, 1, 4, CHISELED);
    }

    /** A closed coffin on the ground, its head at x and the rest of it to the east. */
    private static void lyingCoffin(ThemeRoom r, int x, int z) {
        for (int i = 0; i < 3; i++) {
            r.set(x + i, 1, z, i == 0 ? CHISELED : "cut_sandstone");
            r.set(x + i, 2, z, i == 0 ? "gold_block" : "smooth_quartz_slab");
        }
    }

    private static void pots(ThemeRoom r, char s) {
        for (int along : POTS) {
            if (r.free(s, along) && r.hash(along, s) < .4) {
                String sherd = SHERDS[(int) Math.floor(r.hash(along, s, 3) * SHERDS.length)];
                r.hang(s, along, 1, 1, "decorated_pot[sherd=" + sherd + "]");
            }
        }
    }

    /** Sand that has run into a corner, deeper towards the king, and cobwebs over it. */
    private static void drift(ThemeRoom r, int[] corner) {
        int x = corner[0];
        int z = corner[1];
        int deep = r.k > .9 ? 5 : r.k > .45 ? 4 : 3;
        for (int i = 0; i < deep; i++) {
            for (int j = 0; j < deep - i; j++) {
                // The height in half blocks.
                int halves = deep - i - j;
                int top = (halves + 1) / 2;
                for (int y = 1; y <= top; y++) {
                    boolean half = y == top && halves % 2 != 0;
                    r.add(x + corner[2] * i, y, z + corner[3] * j, half ? "sandstone_slab" : "sand");
                }
            }
        }
        r.add(x, 7, z, "cobweb");
        if (r.k > .4) {
            r.add(x + corner[2] * 3, 7, z, "cobweb");
        }
    }

    /** The king's gold in a heap before the back wall, highest in the middle. */
    private static void gold(ThemeRoom r) {
        for (int along = -4; along <= 4; along++) {
            int off = Math.abs(along);
            long high = 1 + Math.round(2.2 * (1 - off / 5.0) + r.hash(along, 4) * .8);
            for (int y = 1; y <= high; y++) {
                r.hang(r.back, along, 1, y, r.hash(along, y) < .3 ? "raw_gold_block" : "gold_block");
            }
            if (off < 4 && r.hash(along, 9) < .7) {
                r.hang(r.back, along, 2, 1, "gold_block");
            }
        }
        r.hang(r.back, 3, 2, 1, "chest[facing={in}]");
        r.hang(r.back, -3, 2, 1, "chest[facing={in}]");
    }
}
