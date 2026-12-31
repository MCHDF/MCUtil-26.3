package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One room of a floor: its place on the 7×7 grid, its doors and, once built, where it stands and how far its
 * fight has come. A room is a 21×9×21 box (19×19 inside); neighbours' walls touch, so a doorway is two blocks deep.
 */
final class Room {

    static final int SIZE = 21;
    static final int HEIGHT = 9;

    enum State { IDLE, FIGHTING, CLEARED }

    /** How hard a combat room is, by its distance from the start room: decides waves, budget and silver share. */
    enum Grade { EASY, NORMAL, HARD }

    final int gx;
    final int gz;
    RoomType type = RoomType.COMBAT;
    Grade grade = Grade.NORMAL;
    /** Which variant of its type the room is (a treasure or secret room's kind id), chosen by its {@link RoomHandler}. */
    String kind;
    /** The handler's own records for this room. Keys start with the module's name. */
    final java.util.Map<String, Object> data = new java.util.HashMap<>();
    /** Entities that belong to the room and go when it does ({@link DungeonApi#track}). */
    final Set<org.bukkit.entity.Entity> entities = new HashSet<>();
    /** Rooms between this one and the start room (BFS). */
    int distance;
    final EnumSet<Dir> doors = EnumSet.noneOf(Dir.class);
    /** Doors on this room's side that look like wall until someone hits them (they lead to the secret room). */
    final EnumSet<Dir> hidden = EnumSet.noneOf(Dir.class);

    /** The side whose doorway leads to the boss room, or null. */
    @Nullable Dir bossDoor;

    /** Minimum corner of the room's box. */
    Location origin;
    /** The look of the floor, by its boss; null in the practice room. */
    @Nullable FloorTheme theme;
    /** Quarters clockwise the room was turned by when it was put into the world, so its decoration suits its doors. */
    int turn;
    /** Mob spawn points: block centers one above the floor. */
    final List<Location> markers = new ArrayList<>();
    State state = State.IDLE;
    int wave;
    int waves = 1;
    int waveStartTick;
    final Set<LivingEntity> mobs = new HashSet<>();
    LivingEntity boss;
    /** Players who already used what this room offers. */
    final Set<UUID> usedBy = new HashSet<>();

    /** Melee hits so far on each wall that hides a secret room, and the server tick of the last one counted. */
    final java.util.Map<Dir, Integer> secretHits = new java.util.EnumMap<>(Dir.class);
    int lastSecretHitTick;
    /** Boss room: server tick at which the first player walked in, or -1 while nobody is inside. */
    int enteredTick = -1;
    /** The side the party came in through last, or null as long as nobody has. */
    @Nullable Dir enteredBy;
    /** Server tick at which the room's fight was won. */
    int clearedTick;
    /** The room's handler has been told it is going away and its entities are gone. */
    boolean retired;
    /** A standing member of the party has been inside; the minimap shows what the room is from then on. */
    boolean visited;
    /**
     * Doorways of an unfought combat room that lead on to rooms nobody has been in, kept shut until the room
     * is won: one member waiting outside must not let the others walk through it unfought.
     */
    final EnumSet<Dir> sealed = EnumSet.noneOf(Dir.class);
    /** A secret room someone found with 탐지의 종: the minimap shows it before its wall is broken. */
    boolean revealed;
    /** The glowing copies of a revealed cracked wall, by side; they go when the wall opens. */
    final java.util.Map<Dir, List<org.bukkit.entity.Entity>> revealMarkers = new java.util.EnumMap<>(Dir.class);

    Room(int gx, int gz) {
        this.gx = gx;
        this.gz = gz;
    }

    Location center() {
        return origin.clone().add(SIZE / 2 + 0.5, 1, SIZE / 2 + 0.5);
    }

    /** The middle of a block's foot, in the coordinates the room was drawn in ({@link ThemeRoom}). */
    Location at(int x, int y, int z) {
        int last = SIZE - 1;
        int wx = switch (turn) {
            case 1 -> last - z;
            case 2 -> last - x;
            case 3 -> z;
            default -> x;
        };
        int wz = switch (turn) {
            case 1 -> x;
            case 2 -> last - z;
            case 3 -> last - x;
            default -> z;
        };
        return origin.clone().add(wx + 0.5, y, wz + 0.5);
    }

    /** The side of the world the room's own north is on. */
    Dir north() {
        return Dir.values()[turn % 4];
    }

    /** The side whose open doorway is nearest to the location, or null if the room has none. */
    @Nullable Dir nearestDoor(Location at) {
        Dir nearest = null;
        double least = Double.MAX_VALUE;
        for (Dir dir : doors) {
            if (!hidden.contains(dir)) {
                double far = RoomBuilder.doorCenter(this, dir).distanceSquared(at);
                if (far < least) {
                    least = far;
                    nearest = dir;
                }
            }
        }
        return nearest;
    }

    /** Whether the location is inside the walls (doorways don't count). */
    boolean contains(Location loc) {
        if (origin == null || !origin.getWorld().equals(loc.getWorld())) {
            return false;
        }
        double x = loc.getX() - origin.getX();
        double y = loc.getY() - origin.getY();
        double z = loc.getZ() - origin.getZ();
        return x >= 1 && x < SIZE - 1 && z >= 1 && z < SIZE - 1 && y >= 0 && y < HEIGHT;
    }

    /** Whether the block position is anywhere in the room's box, walls included. */
    boolean boxContains(Location loc) {
        if (origin == null || !origin.getWorld().equals(loc.getWorld())) {
            return false;
        }
        double x = loc.getX() - origin.getX();
        double y = loc.getY() - origin.getY();
        double z = loc.getZ() - origin.getZ();
        return x >= 0 && x < SIZE && z >= 0 && z < SIZE && y >= 0 && y < HEIGHT;
    }
}
