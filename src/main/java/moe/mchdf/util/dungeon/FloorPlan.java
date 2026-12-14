package moe.mchdf.util.dungeon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Lays out one floor on a 7×7 grid: the start room in the middle, 8 to 12 rooms attached by a random walk,
 * the farthest dead end as the boss room, other dead ends as treasure, shop and (if one is left) secret room,
 * everything else combat rooms whose wave count grows with the distance from the start.
 */
final class FloorPlan {

    static final int GRID = 7;
    private static final int ATTEMPTS = 200;

    private FloorPlan() {
    }

    static List<Room> generate(Random random) {
        List<Room> best = null;
        int bestDeadEnds = -1;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            List<Room> rooms = walk(random, 8 + random.nextInt(5));
            int deadEnds = (int) rooms.stream().skip(1).filter(r -> r.doors.size() == 1).count();
            if (deadEnds > bestDeadEnds) {
                best = rooms;
                bestDeadEnds = deadEnds;
            }
            if (deadEnds >= 3) {
                break;
            }
        }
        assign(best, random);
        return best;
    }

    /** The first room of the list is the start room. */
    private static List<Room> walk(Random random, int target) {
        Room[][] grid = new Room[GRID][GRID];
        List<Room> rooms = new ArrayList<>();
        Room current = new Room(GRID / 2, GRID / 2);
        grid[current.gx][current.gz] = current;
        rooms.add(current);
        int guard = 0;
        while (rooms.size() < target && guard++ < 2000) {
            // Jumping back to an earlier room now and then makes branches, and so dead ends.
            if (random.nextInt(100) < 30) {
                current = rooms.get(random.nextInt(rooms.size()));
            }
            Dir dir = Dir.values()[random.nextInt(4)];
            int nx = current.gx + dir.dx;
            int nz = current.gz + dir.dz;
            if (nx < 0 || nz < 0 || nx >= GRID || nz >= GRID) {
                continue;
            }
            Room next = grid[nx][nz];
            if (next == null) {
                next = new Room(nx, nz);
                grid[nx][nz] = next;
                rooms.add(next);
                current.doors.add(dir);
                next.doors.add(dir.opposite());
            }
            // Walking onto an existing room opens no new door, so the layout stays a tree with clear dead ends.
            current = next;
        }
        return rooms;
    }

    private static void assign(List<Room> rooms, Random random) {
        Room start = rooms.getFirst();
        start.type = RoomType.START;
        // BFS over the doors.
        rooms.forEach(r -> r.distance = -1);
        start.distance = 0;
        ArrayDeque<Room> queue = new ArrayDeque<>(List.of(start));
        while (!queue.isEmpty()) {
            Room room = queue.poll();
            for (Dir dir : room.doors) {
                Room next = at(rooms, room.gx + dir.dx, room.gz + dir.dz);
                if (next != null && next.distance < 0) {
                    next.distance = room.distance + 1;
                    queue.add(next);
                }
            }
        }
        int farthest = rooms.stream().mapToInt(r -> r.distance).max().orElse(1);
        List<Room> deadEnds = new ArrayList<>(rooms.stream().skip(1).filter(r -> r.doors.size() == 1).toList());
        Room boss = deadEnds.stream().max(Comparator.comparingInt(r -> r.distance))
                .orElse(rooms.stream().max(Comparator.comparingInt(r -> r.distance)).orElseThrow());
        boss.type = RoomType.BOSS;
        deadEnds.remove(boss);
        Collections.shuffle(deadEnds, random);
        RoomType[] specials = {RoomType.TREASURE, RoomType.SHOP, RoomType.SECRET};
        for (int i = 0; i < specials.length && i < deadEnds.size(); i++) {
            Room room = deadEnds.get(i);
            room.type = specials[i];
            if (room.type == RoomType.SECRET) {
                Dir toSecret = room.doors.iterator().next().opposite();
                Room neighbour = at(rooms, room.gx - toSecret.dx, room.gz - toSecret.dz);
                if (neighbour != null) {
                    neighbour.hidden.add(toSecret);
                }
            }
        }
        for (Room room : rooms) {
            if (room.type == RoomType.COMBAT) {
                // Near third of the floor: 1 wave, middle: 2, far: 3.
                room.waves = Math.clamp(1 + (room.distance * 3 - 1) / Math.max(1, farthest), 1, 3);
            }
        }
    }

    static Room at(List<Room> rooms, int gx, int gz) {
        for (Room room : rooms) {
            if (room.gx == gx && room.gz == gz) {
                return room;
            }
        }
        return null;
    }
}
