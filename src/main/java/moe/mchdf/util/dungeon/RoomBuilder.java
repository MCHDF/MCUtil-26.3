package moe.mchdf.util.dungeon;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.DecoratedPot;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Puts rooms into the world and takes them out again. {@link ThemeKit} draws a room in the theme of the floor's
 * boss; here it is turned the way it was drawn for, its states become blocks and its other pieces display
 * entities, and it is lit well enough to fight in. A room without a theme (the practice room) is a plain shell.
 */
final class RoomBuilder {

    /**
     * Fills a doorway while its room is being fought. A full block: doors are placed without block updates, so
     * iron bars never joined up and left gaps a player could walk through.
     */
    static final Material DOOR_LOCK = Material.BLACK_STAINED_GLASS;
    static final Material EXIT_BLOCK = Material.LODESTONE;

    // The practice room.
    private static final Material PLAIN_WALL = Material.STONE_BRICKS;
    private static final Material PLAIN_FLOOR = Material.POLISHED_ANDESITE;
    private static final Material PLAIN_LIGHT = Material.SEA_LANTERN;

    /**
     * Every room is at least this bright just above its floor under each of the places in {@link #light}, and two
     * less between them. The themes hang their own lamps; where those leave a corner dark, a light nobody sees
     * helps out.
     */
    private static final int FLOOR_LIGHT = 9;
    private static final String POT_SHERD = "decorated_pot[sherd=";
    private static final String BREWING_STAND = "brewing_stand[";

    /** The blocks of the states the themes write, by state and quarters turned. */
    private static final Map<String, BlockData> BLOCKS = new HashMap<>();

    private RoomBuilder() {
    }

    // ---- building -----------------------------------------------------------------------

    /**
     * Builds the room at {@code room.origin} in {@link Room#theme}, overwriting the whole box, and finds its spawn
     * markers. What the room is for is put into it afterwards by its type's {@link RoomHandler}.
     */
    static void build(Room room, Random random) {
        removeEntities(room);
        room.markers.clear();
        if (room.theme == null) {
            plain(room);
            return;
        }
        ThemeRoom drawn = ThemeKit.build(room.theme, kind(room), closeness(room), room.gx, room.gz, open(room), room.hidden,
                room.bossDoor, random.nextInt(4));
        place(room, drawn);
        for (int[] at : ThemeKit.spawns(drawn)) {
            room.markers.add(room.at(at[0], 1, at[1]));
        }
    }

    private static List<Dir> open(Room room) {
        return room.doors.stream().filter(dir -> !room.hidden.contains(dir)).toList();
    }

    private static ThemeRoom.Kind kind(Room room) {
        return switch (room.type) {
            case START -> ThemeRoom.Kind.START;
            case COMBAT -> room.grade == Room.Grade.HARD ? ThemeRoom.Kind.HARD : ThemeRoom.Kind.COMBAT;
            case TREASURE -> ThemeRoom.Kind.TREASURE;
            case SHOP -> ThemeRoom.Kind.SHOP;
            case SECRET -> ThemeRoom.Kind.SECRET;
            case BOSS -> ThemeRoom.Kind.BOSS;
        };
    }

    /** How strongly the boss is felt in the room ({@link ThemeRoom#k}). */
    private static double closeness(Room room) {
        return switch (room.type) {
            case START -> 0.1;
            case COMBAT -> switch (room.grade) {
                case EASY -> 0.3;
                case NORMAL -> 0.5;
                case HARD -> 0.7;
            };
            case TREASURE -> 0.4;
            case SHOP -> 0.5;
            case SECRET -> 0.6;
            case BOSS -> 1;
        };
    }

    /** Puts a drawn room into the world. */
    private static void place(Room room, ThemeRoom drawn) {
        room.turn = drawn.turn;
        BlockData air = Material.AIR.createBlockData();
        BlockData[] blocks = new BlockData[Room.SIZE * Room.SIZE * Room.HEIGHT];
        List<Runnable> after = new ArrayList<>();
        for (int y = 0; y < Room.HEIGHT; y++) {
            for (int z = 0; z < Room.SIZE; z++) {
                for (int x = 0; x < Room.SIZE; x++) {
                    String state = drawn.get(x, y, z);
                    BlockData data;
                    if (ThemeProps.isProp(state)) {
                        Location at = room.at(x, y, z);
                        after.add(() -> ThemeProps.spawn(room, at, state));
                        data = air;
                    } else {
                        data = block(state, room.turn);
                        if (state.startsWith(POT_SHERD) || state.startsWith(BREWING_STAND)) {
                            Block block = room.at(x, y, z).getBlock();
                            after.add(() -> fill(block, state));
                        }
                    }
                    blocks[index(x, y, z)] = data;
                }
            }
        }
        light(blocks, drawn.kind == ThemeRoom.Kind.BOSS);
        for (int y = 0; y < Room.HEIGHT; y++) {
            for (int z = 0; z < Room.SIZE; z++) {
                for (int x = 0; x < Room.SIZE; x++) {
                    room.at(x, y, z).getBlock().setBlockData(blocks[index(x, y, z)], false);
                }
            }
        }
        after.forEach(Runnable::run);
    }

    private static int index(int x, int y, int z) {
        return (y * Room.SIZE + z) * Room.SIZE + x;
    }

    /** The block of a state a theme wrote, turned by quarters clockwise. */
    private static BlockData block(String state, int turn) {
        return BLOCKS.computeIfAbsent(turn + state, key -> {
            // A pot's picture is not part of its state.
            BlockData data = Bukkit.createBlockData("minecraft:" + (state.startsWith(POT_SHERD) ? "decorated_pot" : state));
            data.rotate(switch (turn) {
                case 1 -> StructureRotation.CLOCKWISE_90;
                case 2 -> StructureRotation.CLOCKWISE_180;
                case 3 -> StructureRotation.COUNTERCLOCKWISE_90;
                default -> StructureRotation.NONE;
            });
            return data;
        });
    }

    /** What a block shows from inside itself: the picture of a pot, the bottles of a brewing stand. */
    private static void fill(Block block, String state) {
        if (block.getState() instanceof DecoratedPot pot) {
            String picture = state.substring(POT_SHERD.length(), state.length() - 1);
            Material sherd = Material.matchMaterial(picture + "_pottery_sherd");
            if (sherd != null) {
                for (DecoratedPot.Side side : DecoratedPot.Side.values()) {
                    pot.setSherd(side, sherd);
                }
                pot.update(true, false);
            }
        } else if (block.getState() instanceof BrewingStand stand) {
            // An empty stand would take its bottles off again.
            for (int slot = 0; slot < 3; slot++) {
                if (state.contains("has_bottle_" + slot + "=true")) {
                    stand.getInventory().setItem(slot, new ItemStack(Material.GLASS_BOTTLE));
                }
            }
        }
    }

    // ---- light --------------------------------------------------------------------------

    /**
     * Hangs lights nobody sees where the room's own lamps leave the floor darker than {@link #FLOOR_LIGHT}: every
     * third block, above head height (in the boss room right under the ceiling, out of the fight's way).
     */
    private static void light(BlockData[] blocks, boolean high) {
        int[] levels = new int[blocks.length];
        ArrayDeque<int[]> spread = new ArrayDeque<>();
        for (int y = 0; y < Room.HEIGHT; y++) {
            for (int z = 0; z < Room.SIZE; z++) {
                for (int x = 0; x < Room.SIZE; x++) {
                    int emitted = blocks[index(x, y, z)].getLightEmission();
                    if (emitted > 0) {
                        levels[index(x, y, z)] = emitted;
                        spread.add(new int[]{x, y, z});
                    }
                }
            }
        }
        spread(blocks, levels, spread);
        int from = high ? Room.HEIGHT - 2 : 5;
        for (int x = 1; x < Room.SIZE - 1; x += 3) {
            for (int z = 1; z < Room.SIZE - 1; z += 3) {
                int floor = 1;
                while (floor < from && blocks[index(x, floor, z)].isOccluding()) {
                    floor++;
                }
                if (floor == from || levels[index(x, floor, z)] >= FLOOR_LIGHT) {
                    continue;
                }
                int y = from;
                while (y > floor && blocks[index(x, y, z)].getMaterial() != Material.AIR) {
                    y--;
                }
                int level = Math.min(15, FLOOR_LIGHT + y - floor);
                if (y == floor || levels[index(x, y, z)] >= level) {
                    continue;
                }
                Light lamp = (Light) Material.LIGHT.createBlockData();
                lamp.setLevel(level);
                blocks[index(x, y, z)] = lamp;
                levels[index(x, y, z)] = level;
                spread.add(new int[]{x, y, z});
                spread(blocks, levels, spread);
            }
        }
    }

    /** Light as the game spreads it: one level less per block, through everything that is no full block. */
    private static void spread(BlockData[] blocks, int[] levels, ArrayDeque<int[]> from) {
        while (!from.isEmpty()) {
            int[] at = from.poll();
            int next = levels[index(at[0], at[1], at[2])] - 1;
            if (next <= 0) {
                continue;
            }
            for (int i = 0; i < 6; i++) {
                int step = i % 2 == 0 ? 1 : -1;
                int x = at[0] + (i / 2 == 0 ? step : 0);
                int y = at[1] + (i / 2 == 1 ? step : 0);
                int z = at[2] + (i / 2 == 2 ? step : 0);
                if (x < 0 || y < 0 || z < 0 || x >= Room.SIZE || y >= Room.HEIGHT || z >= Room.SIZE) {
                    continue;
                }
                int index = index(x, y, z);
                if (levels[index] < next && !blocks[index].isOccluding()) {
                    levels[index] = next;
                    from.add(new int[]{x, y, z});
                }
            }
        }
    }

    // ---- the plain room -----------------------------------------------------------------

    /** An empty lit room: floor, four walls, a ceiling with a light every fourth block, its doorways cut. */
    private static void plain(Room room) {
        World world = room.origin.getWorld();
        room.turn = 0;
        for (int x = 0; x < Room.SIZE; x++) {
            for (int z = 0; z < Room.SIZE; z++) {
                boolean wall = x == 0 || z == 0 || x == Room.SIZE - 1 || z == Room.SIZE - 1;
                for (int y = 0; y < Room.HEIGHT; y++) {
                    Material type;
                    if (y == 0) {
                        type = wall ? PLAIN_WALL : PLAIN_FLOOR;
                    } else if (y == Room.HEIGHT - 1) {
                        type = !wall && x % 4 == 2 && z % 4 == 2 ? PLAIN_LIGHT : PLAIN_WALL;
                    } else {
                        type = wall ? PLAIN_WALL : Material.AIR;
                    }
                    world.getBlockAt(room.origin.getBlockX() + x, room.origin.getBlockY() + y, room.origin.getBlockZ() + z)
                            .setType(type, false);
                }
            }
        }
        for (Dir dir : open(room)) {
            fillDoor(room, dir, Material.AIR);
        }
        for (int[] at : ThemeKit.emptySpawns()) {
            room.markers.add(room.at(at[0], 1, at[1]));
        }
    }

    // ---- doors --------------------------------------------------------------------------

    /** The block that closes the way to a secret room. */
    static Material hiddenDoor(Room room) {
        return room.theme == null ? PLAIN_WALL : block(room.theme.hiddenDoor(), 0).getMaterial();
    }

    /** The block a treasure stands on. */
    static BlockData pedestal(Room room) {
        return room.theme == null ? Material.CHISELED_STONE_BRICKS.createBlockData() : block(room.theme.pedestal(), 0);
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

    /** The nine blocks of the doorway on that side: three wide, three high. */
    static List<Block> doorBlocks(Room room, Dir dir) {
        List<Block> blocks = new ArrayList<>();
        for (int i = 9; i <= 11; i++) {
            for (int y = 1; y <= 3; y++) {
                blocks.add(doorBlock(room, dir, i, y));
            }
        }
        return blocks;
    }

    /** The side whose doorway holds {@code block}, or null when the block is in no doorway of this room. */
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
