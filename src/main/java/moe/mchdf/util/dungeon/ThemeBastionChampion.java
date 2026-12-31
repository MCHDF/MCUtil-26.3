package moe.mchdf.util.dungeon;

/** 황금이 녹는 성채: a bastion banded with gold, its loot and axes growing towards the champion. */
final class ThemeBastionChampion extends FloorTheme {

    private static final String BRICKS = "polished_blackstone_bricks";
    private static final String POLISHED = "polished_blackstone";
    private static final String CHISELED = "chiseled_polished_blackstone";
    private static final String BASALT = "polished_basalt";
    private static final String SLAB = "polished_blackstone_brick_slab";
    private static final String STAIRS_UNDER = "polished_blackstone_brick_stairs[facing={out},half=top]";
    private static final String POST = "polished_blackstone_brick_wall[up=true]";
    private static final String GOLD = "gold_block";
    private static final String RAW_GOLD = "raw_gold_block";
    private static final String LAVA = "lava[level=8]";
    private static final String CHEST = "chest[facing={in}]";
    private static final String HEAD = "piglin_head[rotation={look}]";

    /** A block of a heap: how far along the wall from its middle, how far from the wall, how high. */
    private record Piece(int along, int depth, int y, String state) {
    }

    /** A heap of gold in the order it grows. */
    private static final Piece[] HOARD = {
            new Piece(0, 1, 1, GOLD), new Piece(1, 1, 1, RAW_GOLD), new Piece(0, 1, 2, RAW_GOLD),
            new Piece(-1, 1, 1, CHEST), new Piece(0, 2, 1, RAW_GOLD), new Piece(1, 1, 2, GOLD),
            new Piece(0, 1, 3, HEAD), new Piece(1, 2, 1, GOLD), new Piece(-1, 2, 1, RAW_GOLD),
            new Piece(2, 1, 1, GOLD)};

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.under || c.over) {
            return "blackstone";
        }
        int off = Math.abs(c.along);
        boolean pillar = off == 3 || off == 7 || c.corner;
        if (c.row == 4) {
            return pillar ? CHISELED : GOLD;
        }
        if (pillar) {
            return c.row == 0 ? CHISELED : BASALT;
        }
        if (off == 5 && (c.row == 1 || c.row == 2)) {
            return LAVA;
        }
        if (c.row == 0 || c.row == 3) {
            return POLISHED;
        }
        if (c.row == 6) {
            return c.n < .35 ? "gilded_blackstone" : "blackstone";
        }
        if (c.n < .10 + c.k * .14) {
            return "gilded_blackstone";
        }
        return c.n < .2 + c.k * .3 ? "cracked_polished_blackstone_bricks" : BRICKS;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (c.top) {
            return c.along == 0 ? CHISELED : GOLD;
        }
        return c.boss ? GOLD : BASALT;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return c.n < .4 ? "gilded_blackstone" : c.n < .5 ? GOLD : "blackstone";
        }
        boolean axis = c.dx == 0 || c.dz == 0;
        if (c.room.combat()) {
            if (c.path) {
                return axis ? CHISELED : POLISHED;
            }
            return (c.x + c.z) % 4 == 0 || (c.x - c.z) % 4 == 0 ? "smooth_basalt" : BRICKS;
        }
        // An arena: two lozenges of pale stone, one inside the other.
        int d = c.diamond();
        if (d == 3 || d == 8) {
            return "polished_andesite";
        }
        if (d < 3) {
            return POLISHED;
        }
        if (d < 8) {
            return axis ? CHISELED : d == 4 || d == 7 ? POLISHED : "smooth_basalt";
        }
        if (Math.abs(c.dx) == 7 && Math.abs(c.dz) == 7) {
            return CHISELED;
        }
        return c.square() == 8 ? POLISHED : BRICKS;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        return c.z % 5 == 0 ? "polished_basalt[axis=x]" : c.n < .14 ? "gilded_blackstone" : "blackstone";
    }

    // The hall while all the gold was still on its walls.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        int m = ThemeRoom.mod(c.along, 5);
        if (c.corner || m == 0) {
            return c.row == 0 || c.row == 6 ? CHISELED : GOLD;
        }
        if (c.row == 6) {
            return GOLD;
        }
        if ((m == 2 || m == 3) && c.row >= 2 && c.row <= 4) {
            return c.row == 3 ? RAW_GOLD : "red_nether_bricks";
        }
        return POLISHED;
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return GOLD;
        }
        int d = c.diamond();
        if (d == 0) {
            return CHISELED;
        }
        if (d < 4) {
            return "cracked_polished_blackstone_bricks";
        }
        if (d == 4 || d == 9) {
            return "polished_diorite";
        }
        return d < 9 ? POLISHED : (c.x + c.z) % 2 != 0 ? CHISELED : "polished_diorite";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        return c.bossLamp() ? "shroomlight" : c.x % 4 == 0 || c.z % 4 == 0 ? GOLD : POLISHED;
    }

    @Override
    String hiddenDoor() {
        return "cracked_polished_blackstone_bricks";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return CHISELED;
    }

    @Override
    Stall stall() {
        return new Stall(BRICKS, POST, "yellow_wool", "black_wool", "lantern", GOLD);
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, switch (y) {
                case 1, 6 -> CHISELED;
                case 2, 5, 7 -> GOLD;
                default -> BASALT;
            });
        }
        for (char side : ThemeRoom.SIDES) {
            r.set(x + ThemeRoom.dx(side), 7, z + ThemeRoom.dz(side), "polished_blackstone_brick_stairs[facing="
                    + ThemeRoom.name(ThemeRoom.opposite(side)) + ",half=top]");
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        boolean end = i == 0 || i == 3;
        r.set(x, 1, z, end ? CHISELED : BRICKS);
        r.set(x, 2, z, end ? GOLD : POLISHED);
        if (end) {
            r.set(x, 3, z, SLAB);
        }
    }

    /** A basin with a stream of lava running into it from under the ceiling. */
    private static void fall(ThemeRoom r, char s, int along) {
        r.put(s, along, 0, 7, CHISELED);
        r.put(s, along, 1, 7, STAIRS_UNDER);
        for (int y = 1; y <= 6; y++) {
            r.put(s, along, 1, y, LAVA);
        }
        r.put(s, along, 2, 1, "lava_cauldron");
        for (int g = -1; g <= 1; g += 2) {
            r.put(s, along + g, 1, 1, BRICKS);
            r.put(s, along + g, 1, 2, SLAB);
            r.put(s, along + g, 2, 1, GOLD);
        }
    }

    /** A golden weapon on a frame, {@code size} times as big as an item. */
    private static void arms(ThemeRoom r, char s, int along, int y, String weapon, double size, boolean flip) {
        r.hang(s, along, 1, y, "rack[facing={in},item=golden_" + weapon + ",big=" + ThemeRoom.num(size)
                + (flip ? ",flip=true" : "") + "]");
    }

    private static void arms(ThemeRoom r, char s, int along, int y, String weapon) {
        arms(r, s, along, y, weapon, 1.7, false);
    }

    /** The gold that was won with the weapons: the first {@code size} pieces of the heap. */
    private static void hoard(ThemeRoom r, char s, int along, int size) {
        for (int i = 0; i < size; i++) {
            Piece piece = HOARD[i];
            r.hang(s, along + piece.along, piece.depth, piece.y, piece.state);
        }
    }

    /** A cauldron of molten gold on a chain. */
    private static void pot(ThemeRoom r, int x, int z) {
        int links = r.hash(x, z) < .5 ? 2 : 1;
        for (int i = 0; i < links; i++) {
            r.add(x, 7 - i, z, "iron_chain");
        }
        r.add(x, 7 - links, z, "lava_cauldron");
    }

    /** A black flag with a golden snout. */
    private static void banner(ThemeRoom r, char s, int along) {
        r.put(s, along, 1, 6, "flag[facing={in},color=black,"
                + "marks=piglin:yellow+triangles_bottom:yellow+border:yellow,big=2]");
    }

    /** One to each side of the middle of a wall. */
    private static void banners(ThemeRoom r, char s, int off) {
        banner(r, s, -off);
        banner(r, s, off);
    }

    /** A skull on a post. */
    private static void post(ThemeRoom r, char s, int along, int depth) {
        r.hang(s, along, depth, 1, CHISELED);
        r.hang(s, along, depth, 2, POST);
        r.hang(s, along, depth, 3, HEAD);
    }

    @Override
    void dress(ThemeRoom r) {
        for (char s : ThemeRoom.SIDES) {
            wallWork(r, s);
        }
        // Beams under the ceiling, and the pots that hang there.
        for (int x = 1; x <= 19; x++) {
            r.add(x, 7, 5, "polished_basalt[axis=x]");
            r.add(x, 7, 15, "polished_basalt[axis=x]");
        }
        int[][] pots = r.combat() ? new int[][]{{10, 7}, {10, 13}, {4, 10}, {16, 10}}
                : new int[][]{{5, 8}, {15, 12}, {15, 7}, {5, 13}};
        for (int[] at : pots) {
            pot(r, at[0], at[1]);
        }
        switch (r.kind) {
            case START -> dressStart(r);
            case COMBAT -> dressCombat(r);
            case HARD -> dressHard(r);
            case TREASURE -> dressTreasure(r);
            case SHOP -> dressShop(r);
            default -> {
            }
        }
    }

    /** Bars before the glowing slits, pillars that stand out, and a gallery's edge above the gold. */
    private static void wallWork(ThemeRoom r, char s) {
        for (int along = -8; along <= 8; along++) {
            int off = Math.abs(along);
            if (off == 5) {
                r.hang(s, along, 1, 2, "iron_bars[{left}=true,{right}=true]");
                r.hang(s, along, 1, 3, "iron_bars[{left}=true,{right}=true]");
            }
            if (off != 3 && off != 7) {
                r.hang(s, along, 1, 7, "polished_blackstone_brick_slab[type=top]");
            } else if (off == 7 || r.kind != ThemeRoom.Kind.SHOP || s != 'n') {
                r.hang(s, along, 1, 1, "polished_blackstone_brick_stairs[facing={out}]");
                r.hang(s, along, 1, 5, STAIRS_UNDER);
                r.hang(s, along, 1, 6, CHISELED);
                r.hang(s, along, 1, 7, GOLD);
                r.hang(s, along, 2, 7, STAIRS_UNDER);
            }
        }
    }

    private static void dressStart(ThemeRoom r) {
        fall(r, 'n', 0);
        banners(r, 'n', 5);
        banners(r, 'e', 8);
        arms(r, 'n', -8, 3, "axe");
        arms(r, 's', 0, 3, "sword");
        hoard(r, 'n', 8, 3);
        hoard(r, 'e', -8, 2);
        post(r, 'e', 8, 1);
        hoard(r, 's', -8, 4);
    }

    private static void dressCombat(ThemeRoom r) {
        banners(r, 'n', 8);
        banners(r, 'e', 8);
        arms(r, 'n', -5, 5, "axe");
        arms(r, 'e', 5, 5, "sword");
        hoard(r, 'e', -8, 4);
        hoard(r, 'n', 8, 3);
        post(r, 'n', -8, 1);
        post(r, 'e', 8, 1);
        hoard(r, 's', 8, 5);
    }

    /** Axes as tall as the wall, and more posts and gold. */
    private static void dressHard(ThemeRoom r) {
        fall(r, 'n', 0);
        arms(r, 'n', -5, 4, "axe", 3.6, false);
        arms(r, 'n', 5, 4, "axe", 3.6, true);
        arms(r, 'e', -5, 4, "axe", 3.2, false);
        arms(r, 'e', 5, 4, "axe", 3.6, true);
        arms(r, 'w', 5, 4, "axe", 3.6, false);
        hoard(r, 'n', -8, 5);
        hoard(r, 'n', 8, 7);
        hoard(r, 'e', 8, 7);
        post(r, 'e', -8, 1);
        post(r, 'n', -4, 1);
        post(r, 'n', 3, 2);
        post(r, 'w', 8, 1);
        hoard(r, 'w', -8, 5);
    }

    /** The whole heap in the east between two streams of lava, a great axe above it. */
    private static void dressTreasure(ThemeRoom r) {
        hoard(r, 'e', 0, HOARD.length);
        r.put('e', -2, 1, 1, GOLD);
        r.put('e', -2, 1, 2, CHEST);
        r.put('e', 3, 1, 1, GOLD);
        r.put('e', 3, 1, 2, RAW_GOLD);
        r.put('e', 1, 1, 3, GOLD);
        fall(r, 'e', -5);
        fall(r, 'e', 5);
        fall(r, 'n', 0);
        banners(r, 'n', 5);
        banner(r, 'n', -8);
        banners(r, 'e', 8);
        hoard(r, 'n', -8, 5);
        hoard(r, 's', 0, 7);
        post(r, 'n', 8, 1);
        arms(r, 'e', 0, 5, "axe", 2.6, false);
    }

    private static void dressShop(ThemeRoom r) {
        fall(r, 'w', 0);
        banners(r, 'n', 8);
        banners(r, 'w', 5);
        hoard(r, 'n', 8, 5);
        hoard(r, 'n', -8, 5);
        arms(r, 'n', -5, 5, "sword");
        arms(r, 'n', 5, 5, "axe");
        hoard(r, 's', 0, 6);
        post(r, 'w', 8, 1);
    }
}
