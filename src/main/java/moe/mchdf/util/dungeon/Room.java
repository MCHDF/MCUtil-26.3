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

    /** Minimum corner of the room's box. */
    Location origin;
    /** Mob spawn points: block centers one above the floor. */
    final List<Location> markers = new ArrayList<>();
    /** Places the template marked ({@link RoomSpot}), west to east: block centres at the marker's height. */
    final java.util.Map<RoomSpot, List<Location>> spots = new java.util.EnumMap<>(RoomSpot.class);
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
    /** The practice room's template workshop ({@link CoreWorkshop}): building in creative mode, nothing else. */
    boolean workshop;
    /** The glowing copies of a revealed cracked wall, by side; they go when the wall opens. */
    final java.util.Map<Dir, List<org.bukkit.entity.Entity>> revealMarkers = new java.util.EnumMap<>(Dir.class);

    Room(int gx, int gz) {
        this.gx = gx;
        this.gz = gz;
    }

    Location center() {
        return origin.clone().add(SIZE / 2 + 0.5, 1, SIZE / 2 + 0.5);
    }

    /** The place the template marked for this, or null when it marked none. */
    @Nullable Location marked(RoomSpot spot) {
        List<Location> marked = spots.get(spot);
        return marked == null ? null : marked.getFirst().clone();
    }

    /** The place the template marked for this, or {@code fallback} (the built-in place) when it marked none. */
    Location spot(RoomSpot spot, Location fallback) {
        Location marked = marked(spot);
        return marked == null ? fallback : marked;
    }

    /** Where the party arrives in this room: the marked player spot facing the middle, or the middle. */
    Location arrival() {
        Location marked = marked(RoomSpot.PLAYER);
        return marked == null ? center() : facingMiddle(marked);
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

    /** Turns the location to look at the middle of the room (level). */
    Location facingMiddle(Location at) {
        double dx = origin.getX() + SIZE / 2.0 - at.getX();
        double dz = origin.getZ() + SIZE / 2.0 - at.getZ();
        if (dx * dx + dz * dz > 1.0e-4) {
            at.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        }
        at.setPitch(0);
        return at;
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
