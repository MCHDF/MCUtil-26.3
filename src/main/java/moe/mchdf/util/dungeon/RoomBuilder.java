package moe.mchdf.util.dungeon;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.structure.Structure;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.Random;

/**
 * Puts rooms into the world and takes them out again. A room is either a hand-built template (saved with the
 * structure API) or one of the built-in layouts; either way the doors are cut and the unused ones walled here,
 * so one template serves every door arrangement.
 */
final class RoomBuilder {

    /**
     * Fills a doorway while its room is being fought. A full block: doors are placed without block updates, so
     * iron bars never joined up and left gaps a player could walk through.
     */
    static final Material DOOR_LOCK = Material.BLACK_STAINED_GLASS;
    static final Material EXIT_BLOCK = Material.LODESTONE;

    /** Wall, floor, hidden-door and light blocks per floor of a run (the fourth and later floors share the last). */
    private static final Material[][] THEMES = {
            {Material.STONE_BRICKS, Material.POLISHED_ANDESITE, Material.CRACKED_STONE_BRICKS, Material.SEA_LANTERN},
            {Material.DEEPSLATE_BRICKS, Material.POLISHED_DEEPSLATE, Material.CRACKED_DEEPSLATE_BRICKS, Material.OCHRE_FROGLIGHT},
            {Material.POLISHED_BLACKSTONE_BRICKS, Material.POLISHED_BLACKSTONE, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS,
                    Material.PEARLESCENT_FROGLIGHT},
            {Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS, Material.CRACKED_NETHER_BRICKS, Material.SHROOMLIGHT}};

    /**
     * The blocks that belong to a floor look, one row per kind, one column per look (the order of
     * {@link #THEMES}): a template built in one look is put up in another by swapping each block for the one in
     * the same row ({@link #retheme}). Null where a look has no such block; those are left as they are.
     */
    private static final Material[][] PALETTE = {
            column(0), column(1), column(2), column(3),
            {Material.STONE_BRICK_STAIRS, Material.DEEPSLATE_BRICK_STAIRS, Material.POLISHED_BLACKSTONE_BRICK_STAIRS,
                    Material.NETHER_BRICK_STAIRS},
            {Material.STONE_BRICK_SLAB, Material.DEEPSLATE_BRICK_SLAB, Material.POLISHED_BLACKSTONE_BRICK_SLAB,
                    Material.NETHER_BRICK_SLAB},
            {Material.STONE_BRICK_WALL, Material.DEEPSLATE_BRICK_WALL, Material.POLISHED_BLACKSTONE_BRICK_WALL,
                    Material.NETHER_BRICK_WALL},
            {Material.CHISELED_STONE_BRICKS, Material.CHISELED_DEEPSLATE, Material.CHISELED_POLISHED_BLACKSTONE,
                    Material.CHISELED_NETHER_BRICKS},
            {Material.POLISHED_ANDESITE_STAIRS, Material.POLISHED_DEEPSLATE_STAIRS, Material.POLISHED_BLACKSTONE_STAIRS,
                    Material.RED_NETHER_BRICK_STAIRS},
            {Material.POLISHED_ANDESITE_SLAB, Material.POLISHED_DEEPSLATE_SLAB, Material.POLISHED_BLACKSTONE_SLAB,
                    Material.RED_NETHER_BRICK_SLAB},
            {null, Material.POLISHED_DEEPSLATE_WALL, Material.POLISHED_BLACKSTONE_WALL, Material.RED_NETHER_BRICK_WALL}};

    private static Material[] column(int kind) {
        Material[] row = new Material[THEMES.length];
        for (int look = 0; look < THEMES.length; look++) {
            row[look] = THEMES[look][kind];
        }
        return row;
    }

    /** Spawn points of the built-in layouts (room coordinates); the layouts keep these spots free. */
    private static final int[][] DEFAULT_MARKERS = {{3, 3}, {17, 3}, {3, 17}, {17, 17}, {10, 3}, {10, 17}, {3, 10}, {17, 10}};

    private RoomBuilder() {
    }

    private static Material[] theme(int floor) {
        return THEMES[Math.clamp(floor - 1, 0, THEMES.length - 1)];
    }

    static Material hiddenDoor(int floor) {
        return theme(floor)[2];
    }

    /** Whether two floors share their look (floors past the last look all do). */
    static boolean sameLook(int floorA, int floorB) {
        return theme(floorA) == theme(floorB);
    }

    /**
     * Swaps the blocks of one floor's look for another's across the room's box: each block in a row of
     * {@link #PALETTE} under the look of {@code fromFloor} becomes the block of that row under {@code toFloor},
     * keeping its shape (stairs keep facing, slabs their half). Every other block stays.
     */
    static void retheme(Location origin, int fromFloor, int toFloor) {
        int from = Math.clamp(fromFloor - 1, 0, THEMES.length - 1);
        int to = Math.clamp(toFloor - 1, 0, THEMES.length - 1);
        if (from == to) {
            return;
        }
        java.util.Map<Material, Material> swap = new java.util.EnumMap<>(Material.class);
        for (Material[] row : PALETTE) {
            if (row[from] != null && row[to] != null) {
                swap.put(row[from], row[to]);
            }
        }
        World world = origin.getWorld();
        for (int x = 0; x < Room.SIZE; x++) {
            for (int y = 0; y < Room.HEIGHT; y++) {
                for (int z = 0; z < Room.SIZE; z++) {
                    Block block = world.getBlockAt(origin.getBlockX() + x, origin.getBlockY() + y, origin.getBlockZ() + z);
                    Material into = swap.get(block.getType());
                    if (into != null) {
                        block.setBlockData(reshape(block.getBlockData(), into), false);
                    }
                }
            }
        }
    }

    /** The block {@code into} in the shape of {@code data} where the two have the same states, else plain. */
    private static BlockData reshape(BlockData data, Material into) {
        String text = data.getAsString();
        int states = text.indexOf('[');
        if (states >= 0) {
            try {
                return Bukkit.createBlockData(into.getKey() + text.substring(states));
            } catch (IllegalArgumentException e) {
                // Different states (a froglight's axis on a sea lantern): the plain block will do.
            }
        }
        return into.createBlockData();
    }

    /**
     * The floor look a structure is mostly built in, by counting its blocks in each look's column of
     * {@link #PALETTE}: for templates saved before the look was recorded. The first floor when none is found.
     */
    static int guessLook(Structure structure) {
        java.util.Map<Material, Integer> lookOf = new java.util.EnumMap<>(Material.class);
        for (Material[] row : PALETTE) {
            for (int look = 0; look < row.length; look++) {
                if (row[look] != null) {
                    lookOf.put(row[look], look);
                }
            }
        }
        int[] counts = new int[THEMES.length];
        if (!structure.getPalettes().isEmpty()) {
            for (org.bukkit.block.BlockState state : structure.getPalettes().getFirst().getBlocks()) {
                Integer look = lookOf.get(state.getType());
                if (look != null) {
                    counts[look]++;
                }
            }
        }
        int best = 0;
        for (int look = 1; look < counts.length; look++) {
            if (counts[look] > counts[best]) {
                best = look;
            }
        }
        return best + 1;
    }

    /** The wall block of a floor's look (the icon of that floor in the template workshop). */
    static Material wall(int floor) {
        return theme(floor)[0];
    }

    /** How many floor looks there are; floors past the last share it. */
    static int looks() {
        return THEMES.length;
    }

    /**
     * Opens the room's own doorways and walls up the rest in that floor's wall block: for the workshop, where a
     * template or preview has opened all four. A run cuts and walls every doorway again, so this is not saved
     * into anything that matters.
     */
    static void fitDoors(Room room, int floor) {
        for (Dir dir : Dir.values()) {
            fillDoor(room, dir, room.doors.contains(dir) ? Material.AIR : wall(floor));
        }
    }

    /**
     * Builds the room at {@code room.origin}, overwriting the whole box, and fills in its spawn markers.
     * {@code floor} (1-based, within the run) picks the look; a template built in another look
     * ({@code templateLook}, a floor number) has its look's blocks swapped for this floor's. What stands inside
     * beyond the template is up to the room type's {@link RoomHandler}.
     */
    static void build(Room room, int floor, @Nullable Structure template, int templateLook, Random random) {
        Location origin = room.origin;
        World world = origin.getWorld();
        removeEntities(room);
        room.markers.clear();
        room.spots.clear();
        Material[] theme = theme(floor);
        if (template != null) {
            template.place(origin, false, StructureRotation.NONE, Mirror.NONE, 0, 1f, random);
            retheme(origin, templateLook, floor);
            readMarks(room);
        } else {
            shell(origin, theme);
            if (room.type == RoomType.COMBAT) {
                obstacles(origin, theme[0], random.nextInt(4));
            }
        }
        if (room.markers.isEmpty()) {
            for (int[] marker : DEFAULT_MARKERS) {
                room.markers.add(origin.clone().add(marker[0] + 0.5, 1, marker[1] + 0.5));
            }
        }
        for (Dir dir : Dir.values()) {
            Material fill = !room.doors.contains(dir) ? theme[0] : room.hidden.contains(dir) ? theme[2] : Material.AIR;
            fillDoor(room, dir, fill);
        }
    }

    /** Takes the marks of the room's type out of the freshly placed template and notes where they stood. */
    private static void readMarks(Room room) {
        Location origin = room.origin;
        for (int x = 1; x < Room.SIZE - 1; x++) {
            for (int z = 1; z < Room.SIZE - 1; z++) {
                // The bottom of the stack of marks we are in; everything in it means that place.
                int base = 0;
                for (int y = 1; y < Room.HEIGHT - 1; y++) {
                    Block block = origin.getWorld().getBlockAt(origin.getBlockX() + x, origin.getBlockY() + y,
                            origin.getBlockZ() + z);
                    RoomSpot spot = RoomSpot.of(room.type, block.getType());
                    if (spot == null) {
                        base = 0;
                        continue;
                    }
                    if (base == 0) {
                        base = y;
                    }
                    block.setType(Material.AIR, false);
                    Location at = origin.clone().add(x + 0.5, base, z + 0.5);
                    if (spot == RoomSpot.MOBS) {
                        room.markers.add(at);
                        continue;
                    }
                    java.util.List<Location> marked = room.spots.computeIfAbsent(spot, key -> new java.util.ArrayList<>());
                    if (marked.size() < spot.count) {
                        marked.add(at);
                    }
                }
            }
        }
    }

    /** How many of each mark of that room type stand in the box. */
    static java.util.Map<RoomSpot, Integer> countMarks(Location origin, RoomType type) {
        java.util.Map<RoomSpot, Integer> counts = new java.util.EnumMap<>(RoomSpot.class);
        for (int x = 1; x < Room.SIZE - 1; x++) {
            for (int y = 1; y < Room.HEIGHT - 1; y++) {
                for (int z = 1; z < Room.SIZE - 1; z++) {
                    RoomSpot spot = RoomSpot.of(type, origin.getWorld().getBlockAt(origin.getBlockX() + x,
                            origin.getBlockY() + y, origin.getBlockZ() + z).getType());
                    if (spot != null) {
                        counts.merge(spot, 1, Integer::sum);
                    }
                }
            }
        }
        return counts;
    }

    /** Puts the built-in places of a room type down as marks, to be moved; those that share a block are stacked. */
    private static void placeMarks(Location origin, RoomType type) {
        int middle = Room.SIZE / 2;
        if (type == RoomType.COMBAT || type == RoomType.BOSS) {
            for (int[] marker : DEFAULT_MARKERS) {
                placeMark(origin, RoomSpot.MOBS, marker[0], marker[1]);
            }
        }
        switch (type) {
            case START -> placeMark(origin, RoomSpot.PLAYER, middle, middle);
            case BOSS -> {
                placeMark(origin, RoomSpot.BOSS, middle, middle);
                placeMark(origin, RoomSpot.EXIT, middle, middle);
                placeMark(origin, RoomSpot.ALTAR, middle, middle - (int) BossModule.ALTAR_OFFSET);
            }
            case TREASURE -> {
                for (TreasureKind kind : TreasureKind.values()) {
                    for (int x : TreasureRooms.slots(kind.pedestals)) {
                        placeMark(origin, RoomSpot.of(kind), x, TreasureRooms.ROW_Z);
                    }
                }
                placeMark(origin, RoomSpot.TREASURE_SILVER, middle, TreasureRooms.SILVER_Z);
            }
            case SECRET -> {
                for (SecretKind kind : SecretKind.values()) {
                    placeMark(origin, RoomSpot.of(kind), middle, middle);
                }
            }
            // Where the merchant stands depends on the doors.
            case SHOP, COMBAT -> {
            }
        }
    }

    private static void placeMark(Location origin, @Nullable RoomSpot spot, int x, int z) {
        if (spot == null) {
            return;
        }
        for (int y = 1; y < Room.HEIGHT - 1; y++) {
            Block block = origin.getWorld().getBlockAt(origin.getBlockX() + x, origin.getBlockY() + y, origin.getBlockZ() + z);
            if (block.isEmpty()) {
                block.setType(spot.marker, false);
                return;
            }
        }
    }

    /** The middle of the 3×3 doorway on one side of the room (the centre of its middle block). */
    static Location doorCenter(Room room, Dir dir) {
        return doorBlock(room, dir, Room.SIZE / 2, 2).getLocation().add(0.5, 0.5, 0.5);
    }

    /** A spot on the floor {@code steps} blocks into the room from the doorway on that side, facing the room. */
    static Location insideDoor(Room room, Dir dir, int steps) {
        Location at = doorBlock(room, dir, Room.SIZE / 2, 1).getLocation().add(0.5, 0, 0.5);
        at.add(-dir.dx * steps, 0, -dir.dz * steps);
        at.setDirection(new org.bukkit.util.Vector(-dir.dx, 0, -dir.dz));
        return at;
    }

    /** An empty lit room: floor, four walls, ceiling with a light every fourth block. */
    static void shell(Location origin, Material[] theme) {
        World world = origin.getWorld();
        int ox = origin.getBlockX();
        int oy = origin.getBlockY();
        int oz = origin.getBlockZ();
        for (int x = 0; x < Room.SIZE; x++) {
            for (int z = 0; z < Room.SIZE; z++) {
                boolean wall = x == 0 || z == 0 || x == Room.SIZE - 1 || z == Room.SIZE - 1;
                for (int y = 0; y < Room.HEIGHT; y++) {
                    Material type;
                    if (y == 0) {
                        type = wall ? theme[0] : theme[1];
                    } else if (y == Room.HEIGHT - 1) {
                        type = !wall && x % 4 == 2 && z % 4 == 2 ? theme[3] : theme[0];
                    } else {
                        type = wall ? theme[0] : Material.AIR;
                    }
                    world.getBlockAt(ox + x, oy + y, oz + z).setType(type, false);
                }
            }
        }
    }

    /** The blank shell admins build templates in (first floor look, all four doors open). */
    static void shell(Location origin) {
        shell(origin, THEMES[0]);
        Room room = new Room(0, 0);
        room.origin = origin;
        for (Dir dir : Dir.values()) {
            fillDoor(room, dir, Material.AIR);
        }
    }

    /**
     * Builds a room for an admin to look at and edit: the saved {@code template} (built in {@code templateLook})
     * in the look of {@code floor}, or the built-in room of that type and floor look. Unlike {@link #build}, the
     * marks ({@link RoomSpot}) stay in place as wool (the built-in places are put down too) and all four doors are
     * open, so the box can be saved again as a template (in the look of {@code floor}).
     */
    static void preview(Location origin, RoomType type, int floor, @Nullable Structure template, int templateLook,
                        Random random) {
        Room room = new Room(0, 0);
        room.origin = origin;
        if (template != null) {
            template.place(origin, false, StructureRotation.NONE, Mirror.NONE, 0, 1f, random);
            retheme(origin, templateLook, floor);
        } else {
            Material[] theme = theme(floor);
            shell(origin, theme);
            if (type == RoomType.COMBAT) {
                obstacles(origin, theme[0], random.nextInt(4));
            }
            placeMarks(origin, type);
        }
        for (Dir dir : Dir.values()) {
            fillDoor(room, dir, Material.AIR);
        }
    }

    /** Cover inside a built-in combat room. Layout 0 is the empty room. */
    private static void obstacles(Location origin, Material wall, int layout) {
        World world = origin.getWorld();
        int ox = origin.getBlockX();
        int oy = origin.getBlockY();
        int oz = origin.getBlockZ();
        switch (layout) {
            case 1 -> {
                // Four pillars up to the ceiling.
                for (int[] p : new int[][]{{6, 6}, {14, 6}, {6, 14}, {14, 14}}) {
                    for (int y = 1; y < Room.HEIGHT - 1; y++) {
                        world.getBlockAt(ox + p[0], oy + y, oz + p[1]).setType(wall, false);
                    }
                }
            }
            case 2 -> {
                // A low block in the middle to circle around.
                for (int x = 9; x <= 11; x++) {
                    for (int z = 9; z <= 11; z++) {
                        for (int y = 1; y <= 2; y++) {
                            world.getBlockAt(ox + x, oy + y, oz + z).setType(wall, false);
                        }
                    }
                }
            }
            case 3 -> {
                // Four short walls, two blocks high, as cover from archers.
                for (int i = 5; i <= 8; i++) {
                    for (int y = 1; y <= 2; y++) {
                        world.getBlockAt(ox + i, oy + y, oz + 7).setType(wall, false);
                        world.getBlockAt(ox + 20 - i, oy + y, oz + 13).setType(wall, false);
                        world.getBlockAt(ox + 13, oy + y, oz + i).setType(wall, false);
                        world.getBlockAt(ox + 7, oy + y, oz + 20 - i).setType(wall, false);
                    }
                }
            }
            default -> {
            }
        }
    }

    /** Sets the 3×3 doorway on one side of the room to {@code type}. */
    static void fillDoor(Room room, Dir dir, Material type) {
        for (int i = 9; i <= 11; i++) {
            for (int y = 1; y <= 3; y++) {
                doorBlock(room, dir, i, y).setType(type, false);
            }
        }
    }

    private static Block doorBlock(Room room, Dir dir, int along, int y) {
        int x = switch (dir) {
            case WEST -> 0;
            case EAST -> Room.SIZE - 1;
            default -> along;
        };
        int z = switch (dir) {
            case NORTH -> 0;
            case SOUTH -> Room.SIZE - 1;
            default -> along;
        };
        return room.origin.getWorld().getBlockAt(room.origin.getBlockX() + x, room.origin.getBlockY() + y,
                room.origin.getBlockZ() + z);
    }

    /** The side whose doorway holds {@code block}, or null when the block is in no doorway of this room. */
    /** The nine blocks of the doorway on that side: three wide, three high. */
    static java.util.List<Block> doorBlocks(Room room, Dir dir) {
        java.util.List<Block> blocks = new java.util.ArrayList<>();
        for (int i = 9; i <= 11; i++) {
            for (int y = 1; y <= 3; y++) {
                blocks.add(doorBlock(room, dir, i, y));
            }
        }
        return blocks;
    }

    static @Nullable Dir doorAt(Room room, Block block) {
        for (Dir dir : Dir.values()) {
            for (int i = 9; i <= 11; i++) {
                for (int y = 1; y <= 3; y++) {
                    if (doorBlock(room, dir, i, y).equals(block)) {
                        return dir;
                    }
                }
            }
        }
        return null;
    }

    /** Closes (black glass) or opens the room's doors. Doors still disguised as wall are left alone. */
    static void setLocked(Room room, boolean locked) {
        for (Dir dir : room.doors) {
            if (!room.hidden.contains(dir)) {
                fillDoor(room, dir, locked ? DOOR_LOCK : Material.AIR);
            }
        }
    }

    /** Empties the room's box and removes everything in it but players. */
    static void clear(Room room) {
        World world = room.origin.getWorld();
        int ox = room.origin.getBlockX();
        int oy = room.origin.getBlockY();
        int oz = room.origin.getBlockZ();
        for (int x = 0; x < Room.SIZE; x++) {
            for (int y = 0; y < Room.HEIGHT; y++) {
                for (int z = 0; z < Room.SIZE; z++) {
                    world.getBlockAt(ox + x, oy + y, oz + z).setType(Material.AIR, false);
                }
            }
        }
        removeEntities(room);
    }

    static void removeEntities(Room room) {
        Location o = room.origin;
        BoundingBox box = new BoundingBox(o.getX() - 1, o.getY() - 1, o.getZ() - 1,
                o.getX() + Room.SIZE + 1, o.getY() + Room.HEIGHT + 1, o.getZ() + Room.SIZE + 1);
        for (Entity entity : o.getWorld().getNearbyEntities(box)) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
    }
}
