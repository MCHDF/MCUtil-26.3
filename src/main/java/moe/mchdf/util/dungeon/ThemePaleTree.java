package moe.mchdf.util.dungeon;

/** 숨죽인 창백한 숲: a pale wood without a sound, with more roots and orange eyes the nearer the old tree. */
final class ThemePaleTree extends FloorTheme {

    private static final String LOG = "pale_oak_log";
    private static final String WOOD = "pale_oak_wood";
    private static final String LEAVES = "pale_oak_leaves";
    private static final String MOSS = "pale_moss_block";
    private static final String CARPET = "pale_moss_carpet[bottom=true]";
    private static final String HEART = "creaking_heart[axis=y,creaking_heart_state=awake]";
    private static final String RESIN_ON_TRUNK = "resin_clump[{out}=true]";
    private static final int[] TRUNKS = {-7, -4, 4, 7};
    /** The pairs of eyes in the walls. */
    private static final Eyes[] EYES = {new Eyes(1, 'n', 6), new Eyes(1, 's', -6), new Eyes(.6, 'w', 6),
            new Eyes(.6, 'n', -2), new Eyes(.6, 'e', -6), new Eyes(.4, 'e', 5), new Eyes(.4, 'n', 2),
            new Eyes(.3, 's', 5), new Eyes(.3, 'w', -6), new Eyes(.9, 's', 0), new Eyes(.9, 's', 7),
            new Eyes(.9, 'n', -6)};

    /** Two eyes in a wall, the left one at {@code along}, in rooms where {@link ThemeRoom#k} is at least {@code k}. */
    private record Eyes(double k, char side, int along) {
    }

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.under || c.corner && !c.over) {
            return WOOD;
        }
        if (c.over || c.row < .3 + ThemeRoom.patches(c.along * .6, c.side + c.room.gx, 0) * 2.2) {
            return MOSS;
        }
        // Trunk beside trunk; where one is missing, only the pale haze behind.
        double trunk = ThemeRoom.chance(c.along * 1.73 + c.room.gx * 7, c.side + c.room.gz * 3, 0);
        if (trunk < .30) {
            return c.row > 5 ? MOSS : "light_gray_wool";
        }
        if (c.row == 6) {
            return c.n < .6 ? MOSS : LOG;
        }
        if (trunk > .86) {
            return "stripped_pale_oak_log";
        }
        return c.row > 1 && c.row < 5 && c.n3 < c.k * .055 ? HEART : LOG;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        if (c.boss) {
            if (!c.top || Math.abs(c.along) > 1) {
                return "chiseled_resin_bricks";
            }
            return c.along == 0 ? "creaking_heart[axis={axis},creaking_heart_state=awake]" : "pale_oak_log[axis={axis}]";
        }
        return c.top ? "stripped_pale_oak_log[axis={axis}]" : "stripped_pale_oak_log";
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (!c.room.combat() && c.far < 6.4) {
            return stump(c.far);
        }
        if (root(c)) {
            return WOOD;
        }
        if (c.edge < 1 + c.n * 1.2) {
            return MOSS;
        }
        if (c.path && c.n < .5) {
            return "light_gray_wool";
        }
        if (c.p > .47) {
            return c.p > .60 ? "andesite" : "dead_brain_coral_block";
        }
        return c.n < .5 ? "light_gray_wool" : "dead_fire_coral_block";
    }

    /** The stump of a tree as large as the room: ring in ring, the bark around them. */
    private static String stump(double far) {
        if (far > 5.4) {
            return WOOD;
        }
        if (far < .6) {
            return "stripped_pale_oak_log";
        }
        return (int) Math.floor(far * 1.02 + .4) % 2 != 0 ? "pale_oak_planks" : "stripped_pale_oak_wood";
    }

    /** Roots under the floor: they all come from the old tree, and are thicker the nearer it is. */
    private static boolean root(ThemeRoom.Cell c) {
        int x = c.x + c.room.gx * Room.SIZE;
        int z = c.z + c.room.gz * Room.SIZE;
        double vein = ThemeRoom.patches(x * .23 + 3, z * .23 + 11, 2) * .65
                + ThemeRoom.patches(x * .51 + 40, z * .51 + 7, 3) * .35;
        return Math.abs(vein - .5) < .016 + c.k * .03;
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        if (c.lamp && (c.x + c.z) % 8 == 0) {
            return "ochre_froglight";
        }
        int x = c.x + c.room.gx * Room.SIZE;
        int z = c.z + c.room.gz * Room.SIZE;
        if (Math.abs(ThemeRoom.patches(x * .3 + 60, z * .3 + 20, 5) - .5) < .045) {
            return WOOD;
        }
        return c.n < .55 ? LEAVES : MOSS;
    }

    // The clearing before anything stirs: peeled trunks in the haze, resin on them, and one great stump for a floor.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        if (c.corner) {
            return "stripped_pale_oak_log";
        }
        double trunk = ThemeRoom.chance(c.along * 1.73 + 4, c.side, 0);
        if (trunk < .38) {
            return c.row > 4 ? "gray_wool" : "light_gray_wool";
        }
        int sap = 1 + (int) Math.floor(ThemeRoom.chance(c.along, c.side, 3) * 3);
        if (trunk > .78 && (c.row == sap || c.row == sap + 1)) {
            return "resin_block";
        }
        return trunk > .58 ? "stripped_pale_oak_log" : "pale_oak_planks";
    }

    @Override
    String bossFrame(ThemeRoom.Cell c) {
        return c.top && c.along == 0 ? "resin_block" : "chiseled_resin_bricks";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.far > 9.6) {
            return "gray_wool";
        }
        if (c.far > 8.4) {
            return WOOD;
        }
        // Rings that are not quite round.
        double ring = c.far + (ThemeRoom.patches(c.x * .4, c.z * .4, 8) - .5) * .9;
        if (ring < 1) {
            return "resin_block";
        }
        return ThemeRoom.mod(ring, 2.4) < 1 ? WOOD : "stripped_pale_oak_wood";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        if (c.bossLamp()) {
            return "ochre_froglight";
        }
        if (Math.abs(ThemeRoom.patches(c.x * .3 + 60, c.z * .3 + 20, 5) - .5) < .07) {
            return "stripped_pale_oak_wood";
        }
        return ThemeRoom.patches(c.x * .22 + 4, c.z * .22, 6) > .46 ? "light_gray_wool" : "gray_wool";
    }

    @Override
    String hiddenDoor() {
        return "stripped_pale_oak_log";
    }

    // ---- what stands in a room ----------------------------------------------------------

    @Override
    String pedestal() {
        return "resin_bricks";
    }

    @Override
    Stall stall() {
        return new Stall("pale_oak_planks", "pale_oak_fence", "orange_wool", "light_gray_wool", "lantern",
                "barrel[facing=up]");
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y == 4 && r.hash(x, z) < .6 ? HEART : LOG);
        }
        for (char side : ThemeRoom.SIDES) {
            int px = x + ThemeRoom.dx(side);
            int pz = z + ThemeRoom.dz(side);
            String trunk = ThemeRoom.name(ThemeRoom.opposite(side));
            double n = r.hash(px, pz);
            r.set(px, 7, pz, LEAVES);
            if (n < .7) {
                r.set(px, 6, pz, LEAVES);
            }
            r.set(px, 1, pz, n > .5 ? "pale_oak_stairs[facing=" + trunk + "]" : CARPET);
            if (n < .35) {
                r.set(px, 3, pz, "resin_clump[" + trunk + "=true]");
            }
        }
        for (int dx = -1; dx <= 1; dx += 2) {
            for (int dz = -1; dz <= 1; dz += 2) {
                if (r.hash(x + dx, z + dz) < .7) {
                    r.set(x + dx, 7, z + dz, LEAVES);
                }
            }
        }
    }

    /** A fallen trunk, cut into two layers, moss on it. */
    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        String lying = "pale_oak_log[axis=" + axis + "]";
        r.set(x, 1, z, i == 0 ? WOOD : lying);
        r.set(x, 2, z, i == 0 ? "stripped_pale_oak_log" : i == 3 ? CARPET : lying);
        if (i == 1) {
            r.set(x, 3, z, CARPET);
        }
    }

    @Override
    void dress(ThemeRoom r) {
        for (char s : ThemeRoom.SIDES) {
            for (int along : TRUNKS) {
                double n = r.hash(along, s);
                if (n <= .78 && !atStall(r, s, along)) {
                    trunk(r, s, along, n);
                }
            }
        }
        for (Eyes eyes : EYES) {
            if (r.k >= eyes.k) {
                watch(r, eyes.side, eyes.along);
            }
        }
        hangingMoss(r);
        undergrowth(r);
        lanterns(r);
        switch (r.kind) {
            case START -> resting(r);
            case TREASURE -> resin(r);
            case SHOP -> wares(r);
            case HARD -> {
                heart(r, 'n', 0);
                heart(r, 'w', 5);
                heart(r, 'e', -5);
            }
            default -> {
            }
        }
    }

    private static boolean atStall(ThemeRoom r, char s, int along) {
        return r.kind == ThemeRoom.Kind.SHOP && s == 'n' && Math.abs(along) < 5;
    }

    /** A trunk that stands out of the wall, a crown under the ceiling, roots at the foot. */
    private static void trunk(ThemeRoom r, char s, int along, double n) {
        for (int y = 1; y <= 7; y++) {
            r.put(s, along, 1, y, y > 1 && y < 6 && r.hash(along, y, s) < r.k * .16 ? HEART : LOG);
        }
        for (int g = -1; g <= 1; g += 2) {
            r.hang(s, along + g, 1, 7, LEAVES);
            if (r.hash(along + g, 6, s) < .75) {
                r.hang(s, along + g, 1, 6, LEAVES);
            }
            if (r.hash(along + g, 1, s) < .6) {
                r.hang(s, along + g, 1, 1, "pale_oak_stairs[facing=" + (g > 0 ? "{left}" : "{right}") + "]");
            }
        }
        r.hang(s, along, 2, 7, LEAVES);
        if (n < .4) {
            r.hang(s, along, 2, 6, LEAVES);
        }
        if (n > .3) {
            r.hang(s, along, 2, 1, WOOD);
        }
        if (n < .5) {
            r.hang(s, along, 2, 3 + (int) Math.floor(n * 5), RESIN_ON_TRUNK);
        }
    }

    /** Eyes in the wall, where nothing stands before them. */
    private static void watch(ThemeRoom r, char s, int along) {
        if (atStall(r, s, along) || !r.free(s, along, 1) || !r.isAir(s, along, 1, 4)) {
            return;
        }
        int y = 3 + (int) Math.floor(r.hash(along, s) * 2.4);
        r.put(s, along, 0, y, "shroomlight");
        if (r.isAir(s, along + 2, 1, y)) {
            r.put(s, along + 2, 0, y, "shroomlight");
        }
    }

    /** Moss that hangs down, longest at the walls. */
    private static void hangingMoss(ThemeRoom r) {
        for (int x = 1; x < 20; x++) {
            for (int z = r.kind == ThemeRoom.Kind.SHOP ? 5 : 1; z < 20; z++) {
                int edge = ThemeRoom.edge(x, z);
                if (r.hash(x, z, 4) > (edge < 2 ? .42 : edge < 5 ? .22 : .12)) {
                    continue;
                }
                int length = 1 + (int) Math.floor(r.hash(x, z, 6) * (edge < 2 ? 4 : edge < 5 ? 2.6 : 2));
                for (int y = 7; y > 7 - length && r.air(x, y, z); y--) {
                    boolean tip = y == 8 - length || !r.air(x, y - 1, z);
                    r.set(x, y, z, "pale_hanging_moss[tip=" + tip + "]");
                }
            }
        }
    }

    /** The floor along the walls: carpets of moss, eyeblossoms in patches. */
    private static void undergrowth(ThemeRoom r) {
        for (int x = 1; x < 20; x++) {
            for (int z = 1; z < 20; z++) {
                int edge = ThemeRoom.edge(x, z);
                if (edge > 2 || r.path(x, z) || !r.air(x, 1, z)) {
                    continue;
                }
                double n = r.hash(x, z, 7);
                if (r.noise(x, z, .4, 9) > .52 && n < .5 - edge * .12) {
                    r.set(x, 1, z, "open_eyeblossom");
                } else if (edge < 2 && n < .75) {
                    r.set(x, 1, z, n < .12 ? "pale_oak_sapling" : CARPET);
                }
            }
        }
    }

    /** Lanterns somebody brave once hung up. */
    private static void lanterns(ThemeRoom r) {
        if (r.combat()) {
            for (char side : ThemeRoom.SIDES) {
                r.set(10 + 4 * ThemeRoom.dx(side), 7, 10 + 4 * ThemeRoom.dz(side), "lantern[hanging=true]");
            }
            return;
        }
        for (int at = 5; at <= 15; at += 10) {
            r.set(at, 7, at, "iron_chain[axis=y]");
            r.set(at, 6, at, "lantern[hanging=true]");
        }
    }

    /** The start: a stump with a lantern, a bench of a split trunk. */
    private static void resting(ThemeRoom r) {
        r.put('n', 1, 2, 1, LOG);
        r.put('n', 1, 2, 2, "lantern");
        r.put('n', -2, 2, 1, "pale_oak_slab");
        r.put('n', -1, 2, 1, "pale_oak_slab");
        for (int along = -1; along <= 1; along++) {
            r.put('w', along, 2, 1, "pale_oak_log[axis={axis}]");
        }
        r.put('w', 0, 2, 2, CARPET);
    }

    /** The treasure: resin at the back wall that has half swallowed a chest. */
    private static void resin(ThemeRoom r) {
        char s = r.back;
        for (int along = -2; along <= 2; along++) {
            for (int y = 1; y <= 4 - Math.abs(along); y++) {
                boolean light = along == 0 && y == 2;
                r.put(s, along, 1, y, light ? "shroomlight" : r.hash(along, y) < .6 ? "resin_block" : "resin_bricks");
            }
        }
        r.put(s, 0, 2, 1, "chest[facing={in}]");
        for (int g = -1; g <= 1; g += 2) {
            r.put(s, g, 2, 1, "resin_block");
            r.put(s, g * 2, 2, 1, "resin_brick_slab");
        }
        r.put(s, 0, 2, 3, RESIN_ON_TRUNK);
    }

    /** The shop: what the merchant keeps at the west wall. */
    private static void wares(ThemeRoom r) {
        r.put('w', 5, 1, 1, "barrel[facing=up]");
        r.put('w', 6, 1, 1, "barrel[facing=up]");
        r.put('w', 5, 1, 2, "potted_open_eyeblossom");
        r.put('w', 0, 1, 1, LOG);
        r.put('w', 0, 1, 2, "lantern");
    }

    /** A hard fight: a heart that beats in a piece of trunk. */
    private static void heart(ThemeRoom r, char s, int along) {
        r.put(s, along, 1, 1, WOOD);
        r.put(s, along, 1, 2, HEART);
        r.put(s, along, 1, 3, WOOD);
        r.put(s, along, 2, 2, RESIN_ON_TRUNK);
    }

    /** A heart only glows between two logs; the game darkens any other, so those become trunk. */
    @Override
    void settle(ThemeRoom r) {
        for (int y = 0; y < Room.HEIGHT; y++) {
            for (int z = 0; z < Room.SIZE; z++) {
                for (int x = 0; x < Room.SIZE; x++) {
                    if (r.get(x, y, z).equals(HEART) && !(log(r.get(x, y - 1, z)) && log(r.get(x, y + 1, z)))) {
                        r.set(x, y, z, LOG);
                    }
                }
            }
        }
    }

    private static boolean log(String state) {
        return state.equals(LOG) || state.equals(WOOD) || state.equals("stripped_pale_oak_log")
                || state.equals("stripped_pale_oak_wood");
    }
}
