package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds a {@link ThemeRoom} from a {@link FloorTheme}: walls, floor and ceiling with the doorways cut, the cover
 * of a combat room, the merchant's stall and the theme's decoration. The boss room gets its shell and nothing
 * else.
 *
 * <p>The themes put their big pieces against certain sides, and a floor's rooms have their doors anywhere. So a
 * room is drawn as seen from each of the four sides and the one that loses the least decoration to its doors is
 * kept ({@link ThemeRoom#turn}); what still stands in the way in, or where the room's own things go
 * ({@link #clear}), is taken out together with what it hung on.
 */
final class ThemeKit {

    /** What nobody sees and nobody walks through: before lava that runs down in a wall. */
    static final String BARRIER = "barrier";
    /** How far from a cut piece the rest of it is looked for, and up to which height. */
    private static final int CUT_REACH = 3;
    private static final int CUT_TOP = 5;
    /** Where the eight spawn points of a fight would be in an empty room. */
    private static final int[][] SPAWNS = {{3, 3}, {17, 3}, {3, 17}, {17, 17}, {10, 3}, {10, 17}, {3, 10}, {17, 10}};

    private ThemeKit() {
    }

    /** A box of blocks, both corners included. */
    private record Box(int x1, int y1, int z1, int x2, int y2, int z2) {
    }

    /**
     * @param doors  the sides of the world with an open doorway
     * @param hidden those with a doorway that is still wall
     * @param boss   the side that leads to the boss room, or null
     * @param layout the cover of a combat room: 0 none, 1 four pillars, 2 a block in the middle, 3 low walls
     */
    static ThemeRoom build(FloorTheme theme, ThemeRoom.Kind kind, double k, int gx, int gz, Iterable<Dir> doors,
                           Iterable<Dir> hidden, @Nullable Dir boss, int layout) {
        ThemeRoom best = null;
        int least = Integer.MAX_VALUE;
        for (int turn = 0; turn < 4; turn++) {
            String open = seen(doors, turn);
            String shut = seen(hidden, turn);
            if (kind == ThemeRoom.Kind.SHOP && (open + shut).indexOf('n') >= 0 && !(best == null && turn == 3)) {
                // The stall's side. (A shop never has four doors, FloorPlan sees to that; if it had, the stall loses.)
                continue;
            }
            char bossSide = boss == null ? ' ' : seen(List.of(boss), turn).charAt(0);
            ThemeRoom room = new ThemeRoom(kind, k, gx, gz, open, shut, bossSide);
            room.turn = turn;
            draw(room, theme, layout);
            int lost = kind == ThemeRoom.Kind.BOSS ? 0 : room.missed + cut(room, clear(room, layout));
            if (lost < least) {
                least = lost;
                best = room;
            }
            if (lost == 0) {
                break;
            }
        }
        if (kind != ThemeRoom.Kind.BOSS) {
            theme.settle(best);
        }
        shutLava(best);
        return best;
    }

    /** The sides of the world as letters of a room that is put into the world turned by {@code turn} quarters clockwise. */
    private static String seen(Iterable<Dir> sides, int turn) {
        boolean[] has = new boolean[4];
        for (Dir dir : sides) {
            has[(dir.ordinal() - turn + 4) % 4] = true;
        }
        StringBuilder letters = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (has[i]) {
                letters.append(ThemeRoom.SIDES[i]);
            }
        }
        return letters.toString();
    }

    // ---- drawing ------------------------------------------------------------------------

    private static void draw(ThemeRoom room, FloorTheme theme, int layout) {
        shell(room, theme);
        if (room.kind == ThemeRoom.Kind.BOSS) {
            return;
        }
        if (room.combat()) {
            cover(room, theme, layout);
        }
        if (room.kind == ThemeRoom.Kind.SHOP) {
            theme.buildStall(room);
        }
        theme.dress(room);
        reopen(room, theme);
    }

    /** Walls, floor and ceiling, with the doorways cut. */
    private static void shell(ThemeRoom room, FloorTheme theme) {
        boolean boss = room.kind == ThemeRoom.Kind.BOSS;
        for (int x = 0; x < Room.SIZE; x++) {
            for (int z = 0; z < Room.SIZE; z++) {
                if (x == 0 || z == 0 || x == Room.SIZE - 1 || z == Room.SIZE - 1) {
                    for (int y = 0; y < Room.HEIGHT; y++) {
                        String state = wall(new ThemeRoom.Cell(room, x, y, z, y), theme, boss);
                        if (state != null) {
                            room.set(x, y, z, state);
                        }
                    }
                } else {
                    ThemeRoom.Cell floor = new ThemeRoom.Cell(room, x, 0, z, 0);
                    ThemeRoom.Cell ceiling = new ThemeRoom.Cell(room, x, Room.HEIGHT - 1, z, 0);
                    room.set(x, 0, z, boss ? theme.bossFloor(floor) : theme.floor(floor));
                    room.set(x, Room.HEIGHT - 1, z, boss ? theme.bossCeiling(ceiling) : theme.ceiling(ceiling));
                }
            }
        }
    }

    /** Null in an open doorway. */
    private static String wall(ThemeRoom.Cell c, FloorTheme theme, boolean boss) {
        ThemeRoom room = c.room;
        int off = Math.abs(c.along);
        if (off <= 1 && c.y >= 1 && c.y <= 3) {
            if (room.door(c.side)) {
                return null;
            }
            if (room.hides(c.side)) {
                return ThemeRoom.say(c.side, theme.hiddenDoor());
            }
        }
        String state = null;
        if (room.door(c.side) && off <= 2 && c.y >= 1 && c.y <= 4) {
            state = boss ? theme.bossFrame(c) : theme.frame(c);
        }
        if (state == null) {
            state = boss ? theme.bossWall(c) : theme.wall(c);
        }
        return ThemeRoom.say(c.side, state);
    }

    private static void cover(ThemeRoom room, FloorTheme theme, int layout) {
        switch (layout) {
            case 1 -> {
                for (int[] at : new int[][]{{6, 6}, {14, 6}, {6, 14}, {14, 14}}) {
                    theme.pillar(room, at[0], at[1]);
                }
            }
            case 2 -> {
                // A low block in the middle to circle around.
                for (int x = 9; x <= 11; x++) {
                    for (int z = 9; z <= 11; z++) {
                        theme.low(room, x, z, (x + z - 18) % 4, 'x');
                    }
                }
            }
            case 3 -> {
                // Four short walls, as cover from archers.
                for (int i = 5; i <= 8; i++) {
                    theme.low(room, i, 7, i - 5, 'x');
                    theme.low(room, 20 - i, 13, i - 5, 'x');
                    theme.low(room, 13, i, i - 5, 'z');
                    theme.low(room, 7, 20 - i, i - 5, 'z');
                }
            }
            default -> {
            }
        }
    }

    // ---- keeping the ways free ----------------------------------------------------------

    /** Decoration may go into the wall itself: gives the doorways back what belongs there. */
    private static void reopen(ThemeRoom room, FloorTheme theme) {
        for (char side : ThemeRoom.SIDES) {
            if (!room.door(side) && !room.hides(side)) {
                continue;
            }
            String way = room.door(side) ? ThemeRoom.AIR : ThemeRoom.say(side, theme.hiddenDoor());
            for (int along = -1; along <= 1; along++) {
                int[] at = ThemeRoom.on(side, along, 0);
                for (int y = 1; y <= 3; y++) {
                    if (!room.get(at[0], y, at[1]).equals(way)) {
                        room.set(at[0], y, at[1], way);
                        room.missed++;
                    }
                }
            }
        }
    }

    /** What has to stay clear: the way in from every door, and the places of what the room is for. */
    private static List<Box> clear(ThemeRoom room, int layout) {
        List<Box> boxes = new ArrayList<>();
        for (char side : ThemeRoom.SIDES) {
            boolean hidden = room.hides(side);
            if (!room.door(side) && !hidden) {
                continue;
            }
            int far = hidden ? 3 : room.combat() && layout == 2 ? 6 : room.kind == ThemeRoom.Kind.TREASURE ? 5 : 8;
            int[] a = ThemeRoom.on(side, -1, 1);
            int[] b = ThemeRoom.on(side, 1, far);
            boxes.add(new Box(Math.min(a[0], b[0]), 1, Math.min(a[1], b[1]), Math.max(a[0], b[0]), 3, Math.max(a[1], b[1])));
        }
        switch (room.kind) {
            // Where the party arrives.
            case START -> boxes.add(new Box(9, 1, 9, 11, 3, 11));
            // The pedestals and the silver before them (TreasureRooms).
            case TREASURE -> boxes.add(new Box(3, 1, 9, 17, 4, 13));
            // What the secret is (SecretRoom), and the way round it.
            case SECRET -> boxes.add(new Box(6, 1, 6, 14, 4, 14));
            // The merchant, and the customers.
            case SHOP -> {
                boxes.add(new Box(8, 1, 2, 12, 3, 2));
                boxes.add(new Box(7, 1, 4, 13, 3, 6));
            }
            default -> {
            }
        }
        return boxes;
    }

    /** Takes whatever stands in a box out of the room, together with what it hangs on nearby. Returns how much that was. */
    private static int cut(ThemeRoom room, List<Box> boxes) {
        int cut = 0;
        for (Box box : boxes) {
            ArrayDeque<int[]> open = new ArrayDeque<>();
            for (int y = box.y1; y <= box.y2; y++) {
                for (int z = box.z1; z <= box.z2; z++) {
                    for (int x = box.x1; x <= box.x2; x++) {
                        if (!room.air(x, y, z)) {
                            cut += take(room, x, y, z);
                            open.push(new int[]{x, y, z});
                        }
                    }
                }
            }
            while (!open.isEmpty()) {
                int[] at = open.pop();
                for (int i = 0; i < 6; i++) {
                    int step = i % 2 == 0 ? 1 : -1;
                    int x = at[0] + (i / 2 == 0 ? step : 0);
                    int y = at[1] + (i / 2 == 1 ? step : 0);
                    int z = at[2] + (i / 2 == 2 ? step : 0);
                    boolean far = x < Math.max(1, box.x1 - CUT_REACH) || x > Math.min(Room.SIZE - 2, box.x2 + CUT_REACH)
                            || z < Math.max(1, box.z1 - CUT_REACH) || z > Math.min(Room.SIZE - 2, box.z2 + CUT_REACH)
                            || y < 1 || y > CUT_TOP;
                    // The stall itself stays.
                    boolean stall = room.kind == ThemeRoom.Kind.SHOP && z <= 4 && x >= 6 && x <= 14;
                    if (!far && !stall && !room.air(x, y, z)) {
                        cut += take(room, x, y, z);
                        open.push(new int[]{x, y, z});
                    }
                }
            }
        }
        return cut;
    }

    /** Takes a block out, with the candle or the flower pot on it. Returns how many blocks that were. */
    private static int take(ThemeRoom room, int x, int y, int z) {
        room.set(x, y, z, ThemeRoom.AIR);
        String above = room.get(x, y + 1, z);
        if (!above.contains("candle[") && !above.startsWith("potted_")) {
            return 1;
        }
        room.set(x, y + 1, z, ThemeRoom.AIR);
        return 2;
    }

    /** Lava in a wall is no wall: {@link #BARRIER} keeps the players out of it, and out of what is behind. */
    private static void shutLava(ThemeRoom room) {
        for (char side : ThemeRoom.SIDES) {
            for (int along = -10; along <= 10; along++) {
                for (int y = 0; y < Room.HEIGHT; y++) {
                    int[] at = ThemeRoom.on(side, along, 0);
                    if (room.get(at[0], y, at[1]).startsWith("lava") && room.isAir(side, along, 1, y)) {
                        room.put(side, along, 1, y, BARRIER);
                    }
                }
            }
        }
    }

    // ---- places -------------------------------------------------------------------------

    /**
     * Where mobs come in, as x and z of the room: near the eight places of an empty room, where three blocks
     * each way are free.
     */
    static List<int[]> spawns(ThemeRoom room) {
        List<int[]> spawns = new ArrayList<>();
        for (int[] wanted : SPAWNS) {
            int[] best = null;
            int least = Integer.MAX_VALUE;
            for (int x = 2; x <= 18; x++) {
                for (int z = 2; z <= 18; z++) {
                    int far = (x - wanted[0]) * (x - wanted[0]) + (z - wanted[1]) * (z - wanted[1]);
                    if (far < least && roomy(room, x, z)) {
                        least = far;
                        best = new int[]{x, z};
                    }
                }
            }
            if (best != null) {
                int bx = best[0];
                int bz = best[1];
                if (spawns.stream().noneMatch(at -> at[0] == bx && at[1] == bz)) {
                    spawns.add(best);
                }
            }
        }
        return spawns;
    }

    /** The eight places of a room with nothing in it. */
    static int[][] emptySpawns() {
        return SPAWNS;
    }

    private static boolean roomy(ThemeRoom room, int x, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = 1; y <= 3; y++) {
                    if (!room.air(x + dx, y, z + dz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
