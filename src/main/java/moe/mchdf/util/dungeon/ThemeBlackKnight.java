package moe.mchdf.util.dungeon;

/** 불 꺼진 검은 성: a hall of black stone lit by blue fire, its red banners torn, more swords in the floor the nearer the knight. */
final class ThemeBlackKnight extends FloorTheme {

    private static final String BRICKS = "polished_blackstone_bricks";
    private static final String CHISELED = "chiseled_polished_blackstone";
    private static final String[] BLADES = {"iron", "stone", "netherite", "iron"};

    // ---- walls, floor and ceiling -------------------------------------------------------

    @Override
    String wall(ThemeRoom.Cell c) {
        if (c.over || c.under || c.corner) {
            return BRICKS;
        }
        if (c.row == 0) {
            return "polished_blackstone";
        }
        if (c.row == 6) {
            return "blackstone";
        }
        if (c.row == 5) {
            return c.along % 2 != 0 ? CHISELED : "polished_blackstone";
        }
        return c.n < .13 ? "cracked_polished_blackstone_bricks" : c.n < .19 ? "gray_concrete" : BRICKS;
    }

    @Override
    String frame(ThemeRoom.Cell c) {
        return c.top && c.along == 0 ? CHISELED : "polished_deepslate";
    }

    @Override
    String floor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "polished_blackstone";
        }
        if (c.edge == 1) {
            return "gray_concrete";
        }
        // A chequered hall.
        boolean dark = ((c.x + 1) / 2 + (c.z + 1) / 2) % 2 != 0;
        if (c.n < .07) {
            return dark ? "cracked_polished_blackstone_bricks" : "cobbled_deepslate";
        }
        return dark ? "polished_blackstone" : "polished_andesite";
    }

    @Override
    String ceiling(ThemeRoom.Cell c) {
        return c.x % 5 == 0 || c.z % 5 == 0 ? BRICKS : "blackstone";
    }

    // The hall as it was when its lights still burned.

    @Override
    String bossWall(ThemeRoom.Cell c) {
        int m = ThemeRoom.mod(c.along, 5);
        if (c.corner || m == 0) {
            return c.row == 0 || c.row == 6 ? "chiseled_deepslate" : "polished_deepslate";
        }
        if (c.row == 0) {
            return "deepslate_bricks";
        }
        if (c.row == 6) {
            return "chiseled_deepslate";
        }
        if ((m == 2 || m == 3) && c.row >= 2) {
            return c.row == 5 ? "gold_block" : "red_wool";
        }
        return "deepslate_bricks";
    }

    @Override
    String bossFloor(ThemeRoom.Cell c) {
        if (c.edge == 0) {
            return "chiseled_deepslate";
        }
        if (c.edge == 1) {
            return "polished_andesite";
        }
        return ((c.x - 1) / 2 + (c.z - 1) / 2) % 2 != 0 ? "polished_andesite" : "black_concrete";
    }

    @Override
    String bossCeiling(ThemeRoom.Cell c) {
        return c.bossLamp() ? "sea_lantern" : c.x % 4 == 0 ? "stripped_dark_oak_log[axis=z]" : "dark_oak_planks";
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
        return new Stall("dark_oak_planks", "dark_oak_fence", "red_wool", "black_wool", "soul_lantern", "barrel[facing=up]");
    }

    @Override
    void pillar(ThemeRoom r, int x, int z) {
        for (int y = 1; y <= 7; y++) {
            r.set(x, y, z, y == 1 || y == 5 ? CHISELED : "polished_basalt[axis=y]");
        }
        for (char side : new char[]{'e', 'w', 's', 'n'}) {
            int dx = ThemeRoom.dx(side);
            int dz = ThemeRoom.dz(side);
            String arch = "polished_blackstone_brick_stairs[facing=" + ThemeRoom.name(ThemeRoom.opposite(side)) + ",half=top]";
            r.set(x + dx, 7, z + dz, BRICKS);
            r.set(x + dx, 6, z + dz, arch);
            r.set(x + 2 * dx, 7, z + 2 * dz, arch);
        }
    }

    @Override
    void low(ThemeRoom r, int x, int z, int i, char axis) {
        r.set(x, 1, z, i % 3 != 0 ? BRICKS : CHISELED);
        r.set(x, 2, z, i == 0 ? CHISELED : i == 2 ? "polished_blackstone_brick_slab" : BRICKS);
    }

    /** A pillar of the hall before the wall, with half an arch to each side under the ceiling. */
    private static void shaft(ThemeRoom r, char s, int along) {
        r.hang(s, along, 1, 1, CHISELED);
        for (int y = 2; y <= 7; y++) {
            r.hang(s, along, 1, y, y == 7 ? CHISELED : "polished_basalt[axis=y]");
        }
        for (int g = -1; g <= 1; g += 2) {
            r.hang(s, along + g, 1, 7, BRICKS);
            r.hang(s, along + g, 1, 6, "polished_blackstone_brick_stairs[facing=" + (g > 0 ? "{left}" : "{right}") + ",half=top]");
        }
    }

    /** A knight of stone on a block, its sword before it. */
    private static void statue(ThemeRoom r, char s, int along) {
        r.put(s, along, 1, 1, "chiseled_stone_bricks");
        r.put(s, along, 1, 2, "andesite_wall[up=true]");
        r.put(s, along, 1, 3, "andesite_wall[up=true,{left}=low,{right}=low]");
        r.put(s, along, 1, 4, "skeleton_skull[rotation={look}]");
        r.put(s, along, 2, 1, "sword[kind=stone,facing={in},size=34,deep=4]");
    }

    private static void banner(ThemeRoom r, char s, int along, int y, long torn, long length) {
        if (r.isAir(s, along, 1, y)) {
            r.put(s, along, 1, y, "cloth[facing={in},color=red,torn=" + torn + ",long=" + length + "]");
        }
    }

    @Override
    void dress(ThemeRoom r) {
        boolean shop = r.kind == ThemeRoom.Kind.SHOP;
        long torn = Math.round(r.k * 5);
        for (char s : ThemeRoom.SIDES) {
            if (shop && s == 'n') {
                continue;
            }
            for (int g = -1; g <= 1; g += 2) {
                shaft(r, s, g * 3);
                shaft(r, s, g * 7);
                // Between the pillars a banner, and under it fire, a sword or a skull.
                banner(r, s, g * 5, 6, torn + (g > 0 ? 1 : 0) + (r.k > .6 ? 1 : 0), 60 - Math.round(r.k * 14));
                double h = r.hash(g * 5, s);
                if (h < .34) {
                    r.put(s, g * 5, 1, 1, CHISELED);
                    r.put(s, g * 5, 1, 2, "soul_fire");
                } else if (h < .34 + r.k * .7) {
                    r.hang(s, g * 5, 1, 1, h < .6 ? "sword[kind=iron,facing={in},lean=" + Math.round(h * 10 - 4) * 4 + "]"
                            : "wither_skeleton_skull[rotation={look}]");
                }
            }
            if (r.door(s) || r.hides(s)) {
                r.hang(s, 0, 1, 7, "cloth[facing={in},color=red,torn=" + torn + ",long=34]");
            } else {
                statue(r, s, 0);
                banner(r, s, 0, 7, torn, 40);
                r.hang(s, -1, 1, 1, "polished_blackstone_brick_stairs[facing={out}]");
                r.hang(s, 1, 1, 1, "polished_blackstone_brick_stairs[facing={out}]");
            }
        }
        for (int[] corner : ThemeRoom.CORNERS) {
            int x = corner[0];
            int z = corner[1];
            if (r.air(x, 1, z)) {
                r.set(x, 1, z, BRICKS);
                r.set(x, 2, z, "soul_soil");
                r.set(x, 3, z, "soul_fire");
            }
            r.add(x, 7, z, "cobweb");
        }
        if (r.combat()) {
            chandelier(r, 10, 10);
        } else {
            chandelier(r, 6, 10);
            chandelier(r, 14, 10);
        }
        // Swords of those who came before, thicker towards the boss; in the corners only.
        for (int i = 0; i < Math.round(r.k * 26); i++) {
            int[] corner = ThemeRoom.CORNERS[i % 4];
            int x = corner[0] + corner[2] * (1 + (int) Math.floor(r.hash(i, 1) * 3));
            int z = corner[1] + corner[3] * (1 + (int) Math.floor(r.hash(i, 2) * 3));
            if (!r.path(x, z)) {
                r.add(x, 1, z, "sword[kind=" + BLADES[i % 4] + ",rotation=" + (int) Math.floor(r.hash(i, 3) * 8) * 2
                        + ",lean=" + Math.round(r.hash(i, 4) * 4 - 2) * 9 + "]");
            }
        }
        if (r.kind == ThemeRoom.Kind.TREASURE) {
            for (int along = -2; along <= 2; along += 4) {
                r.put(r.back, along, 1, 1, "smithing_table");
                r.put(r.back, along, 1, 2, "sword[kind=" + (along < 0 ? "netherite" : "golden") + ",facing={in},deep=2]");
            }
            r.put(r.back, -1, 1, 1, "chest[facing={in}]");
            r.put(r.back, 1, 1, 1, "chest[facing={in}]");
        }
        if (r.kind == ThemeRoom.Kind.START) {
            for (int along = -2; along <= 2; along += 4) {
                r.put('w', along, 1, 1, "polished_blackstone_brick_wall[up=true]");
                r.put('w', along, 1, 2, "soul_lantern");
            }
        }
    }

    /** Four arms of chain, most of them dark. */
    private static void chandelier(ThemeRoom r, int x, int z) {
        r.add(x, 7, z, "iron_chain[axis=y]");
        r.add(x, 6, z, "iron_chain[axis=y]");
        r.set(x, 5, z, "polished_blackstone_slab[type=top]");
        for (char side : new char[]{'e', 'w', 's', 'n'}) {
            int dx = ThemeRoom.dx(side);
            int dz = ThemeRoom.dz(side);
            r.set(x + dx, 5, z + dz, "iron_chain[axis=" + (dx != 0 ? "x" : "z") + "]");
            boolean lit = r.hash(x + dx, z + dz) < .6;
            r.set(x + 2 * dx, 5, z + 2 * dz, lit ? "soul_lantern[hanging=true]" : "iron_chain[axis=y]");
            r.add(x + 2 * dx, 6, z + 2 * dz, "iron_chain[axis=y]");
            r.add(x + 2 * dx, 7, z + 2 * dz, "iron_chain[axis=y]");
        }
    }
}
