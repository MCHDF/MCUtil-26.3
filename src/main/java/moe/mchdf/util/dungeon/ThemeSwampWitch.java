package moe.mchdf.util.dungeon;

import java.util.List;

/** 마녀의 오두막: a timbered hut by the swamp, full of herbs and books, with more cauldrons, violet candles and cobwebs the nearer the witch. */
final class ThemeSwampWitch extends FloorTheme {

    private static final String PLANKS = "dark_oak_planks";
    private static final String MOSSY = "mossy_cobblestone";
    private static final String POST = "stripped_dark_oak_log[axis=y]";
    private static final String BEAM = "stripped_dark_oak_log[axis={axis}]";
    private static final String BARREL = "barrel[facing=up]";
    private static final String BREWING_STAND = "brewing_stand[has_bottle_0=true,has_bottle_1=true,has_bottle_2=true]";
    private static final String CHAIN = "iron_chain[axis=y]";
    private static final String LANTERN = "lantern[hanging=true]";
    private static final String COBWEB = "cobweb";
    private static final String[] POTS = {"potted_red_mushroom", "potted_brown_mushroom", "potted_fern", "potted_dead_bush",
            "potted_allium", "potted_azure_bluet"};

    /** Shelves along a wall from one place to another, so many blocks high. */
    private record Rack(char side, int from, int to, int height) {
    }

    /** A window, two blocks wide from {@code along} on. */
    private record Window(char side, int along) {
    }

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under) {
            return PLANKS;
        }
        if (c.corner || Math.abs(c.along) == 5) {
            return "dark_oak_log[axis=y]";
        }
        if (c.row == 0) {
            return c.n < .65 ? MOSSY : "cobblestone";
        }
        if (c.row == 5) {
            return BEAM;
        }
        if (c.row == 6) {
            return PLANKS;
        }
        // The boards between the posts, mossy from below.
        if (c.row == 1 && c.p > .55) {
            return MOSSY;
        }
        return c.n < .10 ? PLANKS : c.n > .93 && c.row < 4 ? "moss_block" : "spruce_planks";
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return c.top ? BEAM : c.boss ? "purpur_pillar[axis=y]" : POST;
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0 && c.n < .4) {
            return c.n2 < .5 ? MOSSY : "moss_block";
        }
        if (!c.room.combat() && c.far < 4.4) {
            return rug(c);
        }
        if (Math.abs(c.dx) == 5) {
            return "stripped_dark_oak_log[axis=z]";
        }
        if (Math.abs(c.dz) == 5) {
            return "stripped_dark_oak_log[axis=x]";
        }
        return (c.x + 1) / 2 % 2 != 0 || c.n < .12 ? PLANKS : "spruce_planks";
    }

    /** A round rug with a star in it. */
    private static String rug(ThemeRoom.Cell c) {
        if (c.far > 3.5) {
            return "black_wool";
        }
        boolean point = (c.dx == 0 || c.dz == 0) && c.far > 2;
        boolean ring = c.far > 1.2 && c.far < 1.5;
        return point || ring ? "magenta_wool" : "purple_wool";
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        return c.z % 5 == 0 ? "dark_oak_log[axis=x]" : c.p > .66 ? "moss_block" : PLANKS;
    }

    // The witch's study in order: books all round and a star on its rug.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner || ThemeRoom.mod(c.along, 5) == 0) {
            return POST;
        }
        if (c.row == 0 || c.row == 6) {
            return PLANKS;
        }
        return c.row == 5 ? "purple_terracotta" : "bookshelf";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "stripped_dark_oak_log[axis=" + c.lies() + "]";
        }
        if (c.far > 8.6) {
            return PLANKS;
        }
        // Two squares, one across the other.
        int square = c.square();
        int diamond = c.diamond();
        if (c.far < 1.2 || square == 5 || diamond == 7) {
            return "magenta_wool";
        }
        return square < 5 || diamond < 7 ? "purple_wool" : "black_wool";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return "pearlescent_froglight";
        }
        if (c.x % 5 == 0) {
            return "stripped_dark_oak_log[axis=z]";
        }
        return c.z % 5 == 0 ? "stripped_dark_oak_log[axis=x]" : "purple_terracotta";
    }

    @Override
    String hiddenDoor() {
        return "bookshelf";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return "chiseled_bookshelf[facing=west,slot_0_occupied=true,slot_1_occupied=true,slot_4_occupied=true]";
    }

    @Override
    Stall stall() {
        return new Stall(PLANKS, "dark_oak_fence", "purple_wool", "black_wool", "lantern", BARREL);
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        r.set(x, 1, z, "chiseled_bookshelf[facing=west,slot_0_occupied=true,slot_1_occupied=true,slot_3_occupied=true,"
                + "slot_5_occupied=true]");
        for (int y = 2; y <= 6; y++) {
            r.set(x, y, z, POST);
        }
        r.set(x, 7, z, "dark_oak_log[axis=y]");
        for (char side : ThemeRoom.SIDES) {
            int px = x + ThemeRoom.dx(side);
            int pz = z + ThemeRoom.dz(side);
            r.set(px, 7, pz, "dark_oak_stairs[facing=" + ThemeRoom.name(ThemeRoom.opposite(side)) + ",half=top]");
            if (r.hash(px, pz) < .5) {
                r.set(px, 6, pz, "dark_oak_fence");
                r.set(px, 5, pz, LANTERN);
            }
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i % 2 != 0 ? "bookshelf" : PLANKS);
        r.set(x, 2, z, i == 1 ? "bookshelf" : i == 2 ? "dark_oak_slab" : BARREL);
        if (i == 0) {
            r.set(x, 3, z, candles(3));
        } else if (i == 1) {
            r.set(x, 3, z, POTS[(x + z) % 6]);
        }
    }

    private static String candles(int count) {
        return "purple_candle[candles=" + count + ",lit=true]";
    }

    /** Shelves against the wall: books, jars and candles; the tall ones reach the beams of the ceiling. */
    private static void shelves(ThemeRoom r, Rack rack) {
        char s = rack.side;
        for (int along = rack.from; along <= rack.to; along++) {
            for (int y = 1; y <= rack.height; y++) {
                double h = r.hash(along * 3 + y, s, 7);
                if (y == 1) {
                    r.hang(s, along, 1, y, h < .5 ? "barrel[facing={in}]" : "bookshelf");
                } else {
                    r.hang(s, along, 1, y, h < .62 ? "bookshelf" : "chiseled_bookshelf[facing={in},slot_0_occupied=true,"
                            + "slot_2_occupied=true,slot_3_occupied=true,slot_4_occupied=true]");
                }
            }
            double h = r.hash(along, s, 8);
            if (h < .75) {
                r.hang(s, along, 1, rack.height + 1, h < .3 ? candles(3) : h < .6 ? POTS[(int) (h * 20) % 6] : COBWEB);
            }
        }
    }

    /** A window with the moon of the swamp behind it, its shutters open. */
    private static void window(ThemeRoom r, char s, int along) {
        if (!r.fits(s, along - 1, along + 2)) {
            return;
        }
        String bars = "dark_oak_fence[" + (s == 'n' || s == 's' ? "east=true,west=true" : "north=true,south=true") + "]";
        String shutter = "dark_oak_trapdoor[facing={in},half=bottom,open=true]";
        for (int y = 3; y <= 4; y++) {
            for (int i = 0; i <= 1; i++) {
                r.put(s, along + i, 0, y, "pearlescent_froglight");
                r.put(s, along + i, 1, y, bars);
            }
            r.put(s, along - 1, 1, y, shutter);
            r.put(s, along + 2, 1, y, shutter);
        }
    }

    private static List<Window> windows(ThemeRoom.Kind kind) {
        return switch (kind) {
            case START -> List.of(new Window('n', -2), new Window('s', 1), new Window('n', 6));
            case COMBAT -> List.of(new Window('s', -8));
            case HARD -> List.of(new Window('n', -1));
            case TREASURE -> List.of(new Window('n', 1), new Window('s', -2));
            case SHOP -> List.of(new Window('s', -2), new Window('w', 1));
            default -> List.of();
        };
    }

    private static List<Rack> racks(ThemeRoom.Kind kind) {
        return switch (kind) {
            case START -> List.of(new Rack('n', 1, 3, 2), new Rack('w', -2, 2, 3), new Rack('e', 6, 8, 3));
            case COMBAT -> List.of(new Rack('s', 3, 4, 4), new Rack('s', -4, -3, 4), new Rack('w', 6, 8, 3),
                    new Rack('e', -8, -6, 3));
            case HARD -> List.of(new Rack('n', -4, -3, 5), new Rack('n', 2, 4, 5), new Rack('w', -8, -6, 4),
                    new Rack('e', 6, 8, 4), new Rack('n', 7, 8, 3));
            case TREASURE -> List.of(new Rack('e', -4, -2, 4), new Rack('e', 2, 4, 4), new Rack('n', -4, -2, 3),
                    new Rack('s', 2, 4, 3));
            case SHOP -> List.of(new Rack('w', -4, -2, 4), new Rack('n', 6, 8, 4), new Rack('n', -8, -6, 3),
                    new Rack('s', 2, 4, 3));
            default -> List.of();
        };
    }

    @Override
    void dress(ThemeRoom r) {
        boolean shop = r.kind == ThemeRoom.Kind.SHOP;
        for (char s : ThemeRoom.SIDES) {
            if (!shop || s != 'n') {
                eaves(r, s);
            }
        }
        herbs(r);
        for (Window window : windows(r.kind)) {
            window(r, window.side, window.along);
        }
        for (Rack rack : racks(r.kind)) {
            shelves(r, rack);
        }
        for (int i = 0; i < ThemeRoom.CORNERS.length; i++) {
            if (!shop || ThemeRoom.CORNERS[i][1] != 1) {
                corner(r, i);
            }
        }
        for (char s : ThemeRoom.SIDES) {
            if (!shop || s != 'n') {
                clutter(r, s);
            }
        }
        if (r.kind == ThemeRoom.Kind.START) {
            // Her worktable.
            for (int along = -3; along <= -1; along++) {
                r.put('s', along, 1, 1, "dark_oak_slab[type=top]");
            }
            r.put('s', -3, 1, 2, "brewing_stand[has_bottle_0=true,has_bottle_2=true]");
            r.put('s', -1, 1, 2, candles(2));
        }
        if (r.kind == ThemeRoom.Kind.TREASURE) {
            r.put(r.back, -1, 1, 1, "chest[facing={in}]");
            r.put(r.back, 0, 1, 1, "enchanting_table");
            r.put(r.back, 1, 1, 1, "chest[facing={in}]");
            r.put(r.back, 0, 1, 2, "dark_oak_slab[type=top]");
            r.put(r.back, 0, 1, 3, "amethyst_cluster[facing=up]");
        }
    }

    /** The roof comes down over the wall; below it something hangs at the two posts. */
    private static void eaves(ThemeRoom r, char s) {
        for (int along = -9; along <= 9; along++) {
            r.hang(s, along, 1, 7, "spruce_stairs[facing={out},half=top]");
        }
        for (int along = -5; along <= 5; along += 10) {
            r.hang(s, along, 1, 6, "dark_oak_fence");
            r.hang(s, along, 1, 5, r.hash(along, s) < .5 ? LANTERN : COBWEB);
        }
    }

    /** Bundles of herbs and lanterns under the beams, more soul lanterns the nearer the witch. */
    private static void herbs(ThemeRoom r) {
        for (int z = 5; z <= 15; z += 5) {
            for (int x = 3; x <= 17; x += 2) {
                double h = r.hash(x, z, 4);
                if (h < .42) {
                    r.add(x, 7, z, "hanging_roots");
                } else if (h < .56) {
                    r.add(x, 7, z, COBWEB);
                } else if (h < .66) {
                    r.add(x, 7, z, CHAIN);
                    r.add(x, 6, z, LANTERN);
                } else if (h < .70 + r.k * .2) {
                    r.add(x, 7, z, CHAIN);
                    r.add(x, 6, z, "soul_lantern[hanging=true]");
                }
            }
        }
        r.set(10, 7, 10, CHAIN);
        r.set(10, 6, 10, LANTERN);
    }

    /** A cauldron in the corner, in more corners the nearer the witch, or else barrels and a carved pumpkin. */
    private static void corner(ThemeRoom r, int i) {
        int x = ThemeRoom.CORNERS[i][0];
        int z = ThemeRoom.CORNERS[i][1];
        int dx = ThemeRoom.CORNERS[i][2];
        int dz = ThemeRoom.CORNERS[i][3];
        if (r.air(x, 1, z) && (i + r.gx) % 3 < 1 + r.k * 2) {
            r.set(x + dx, 1, z + dz, r.k > .25 ? "soul_campfire[lit=true]" : MOSSY);
            r.set(x + dx, 2, z + dz, "water_cauldron[level=3]");
            r.set(x, 1, z, MOSSY);
            r.add(x, 2, z, candles(4));
            r.add(x + dx, 1, z, COBWEB);
        } else {
            r.add(x, 1, z, BARREL);
            r.add(x, 2, z, BARREL);
            r.add(x + dx, 1, z, BARREL);
            r.add(x + dx, 2, z, POTS[i]);
            r.add(x, 3, z, COBWEB);
            r.add(x, 1, z + dz, "jack_o_lantern[facing=" + (dx > 0 ? "east" : "west") + "]");
        }
        r.add(x, 6, z, COBWEB);
        if (r.k > .6) {
            r.add(x + dx, 6, z, COBWEB);
            r.add(x, 5, z, COBWEB);
        }
    }

    /** What stands about where the foot of the wall is still free: brewing stands, candles and mushrooms. */
    private static void clutter(ThemeRoom r, char s) {
        for (int along = -8; along <= 8; along++) {
            if (!r.free(s, along) || !r.isAir(s, along, 1, 1)) {
                continue;
            }
            double h = r.hash(along, s, 5);
            if (h < .10) {
                r.hang(s, along, 1, 1, "dark_oak_fence");
                r.hang(s, along, 1, 2, BREWING_STAND);
            } else if (h < .10 + r.k * .25) {
                r.hang(s, along, 1, 1, candles(1 + (int) (h * 40) % 4));
            } else if (h > .86) {
                r.hang(s, along, 1, 1, h > .93 ? "red_mushroom" : "brown_mushroom");
            }
        }
    }
}
