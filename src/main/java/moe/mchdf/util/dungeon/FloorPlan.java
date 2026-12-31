package moe.mchdf.util.dungeon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Lays out one floor on a 7×7 grid: the start room in the middle, 8 to 12 rooms attached by a random walk,
 * the farthest dead end as the boss room, a shop two or more rooms from the start, one or two treasure rooms,
 * everything else combat rooms graded by their distance from the start. Secret rooms are extra rooms put into
 * empty cells afterwards, behind a wall of one neighbour.
 */
final class FloorPlan {

    static final int GRID = 7;
    private static final int ATTEMPTS = 200;
    private static final int MIN_ROOMS = 8;
    private static final int MAX_ROOMS = 12;
    /** From this many rooms on a floor has two treasure rooms and may have two secret rooms. */
    private static final int LARGE_FLOOR = 10;
    private static final int SHOP_MIN_DISTANCE = 2;
    /** Percent chances of 0 and of 1 secret room per depth zone; the rest is 2. */
    private static final int[][] SECRET_CHANCES = {{35, 60}, {25, 65}, {15, 65}, {10, 60}};

    private FloorPlan() {
    }

    /** The rooms of a floor at this depth; the first one is the start room, secret rooms come last. */
    static List<Room> generate(Random random, int depth) {
        List<Room> best = null;
        int bestDeadEnds = -1;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            List<Room> rooms = walk(random, MIN_ROOMS + random.nextInt(MAX_ROOMS - MIN_ROOMS + 1));
            int deadEnds = (int) rooms.stream().skip(1).filter(r -> r.doors.size() == 1).count();
            if (deadEnds > bestDeadEnds) {
                best = rooms;
                bestDeadEnds = deadEnds;
            }
            if (deadEnds >= 4) {
                break;
            }
        }
        assign(best, random);
        addSecrets(best, random, depth);
        return best;
    }

    /** The practice floor: one room without doors in the middle of the grid. */
    static List<Room> practice() {
        Room room = new Room(GRID / 2, GRID / 2);
        room.type = RoomType.START;
        room.distance = 0;
        return new ArrayList<>(List.of(room));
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
        List<Room> deadEnds = new ArrayList<>(rooms.stream().skip(1).filter(r -> r.doors.size() == 1).toList());
        Room boss = deadEnds.stream().max(Comparator.comparingInt(r -> r.distance))
                .orElse(rooms.stream().max(Comparator.comparingInt(r -> r.distance)).orElseThrow());
        boss.type = RoomType.BOSS;
        for (Dir dir : boss.doors) {
            Room before = at(rooms, boss.gx + dir.dx, boss.gz + dir.dz);
            if (before != null) {
                before.bossDoor = dir.opposite();
            }
        }
        deadEnds.remove(boss);
        Collections.shuffle(deadEnds, random);

        // The shop first, because it is the one with a distance rule; a dead end if one is far enough.
        Room shop = deadEnds.stream().filter(r -> r.distance >= SHOP_MIN_DISTANCE).findFirst().orElse(null);
        if (shop == null) {
            List<Room> far = new ArrayList<>(rooms.stream()
                    .filter(r -> r.type == RoomType.COMBAT && r.distance >= SHOP_MIN_DISTANCE).toList());
            // A tree of eight or more rooms always has one: the start room has four sides at most.
            shop = far.isEmpty() ? null : far.get(random.nextInt(far.size()));
        }
        if (shop != null) {
            shop.type = RoomType.SHOP;
            deadEnds.remove(shop);
        }

        int treasures = rooms.size() >= LARGE_FLOOR ? 2 : 1;
        for (int i = 0; i < treasures; i++) {
            Room room;
            if (!deadEnds.isEmpty()) {
                room = deadEnds.removeFirst();
            } else {
                List<Room> left = rooms.stream().filter(r -> r.type == RoomType.COMBAT).toList();
                if (left.size() <= 1) {
                    break;
                }
                room = left.get(random.nextInt(left.size()));
            }
            room.type = RoomType.TREASURE;
        }

        // Combat rooms in order of distance: the nearest third easy, the farthest third hard.
        List<Room> combat = new ArrayList<>(rooms.stream().filter(r -> r.type == RoomType.COMBAT).toList());
        combat.sort(Comparator.comparingInt(r -> r.distance));
        Room.Grade[] grades = Room.Grade.values();
        for (int i = 0; i < combat.size(); i++) {
            Room room = combat.get(i);
            room.grade = grades[i * grades.length / combat.size()];
            room.waves = room.grade.ordinal() + 1;
        }
    }

    /**
     * Adds 0 to 2 secret rooms by the depth zone's table (one at most on a small floor). Each goes into an
     * empty cell that touches neither the start nor the boss room, one with two or more neighbouring rooms if
     * there is any, and opens to one of those neighbours only, through a doorway that neighbour shows as wall.
     */
    private static void addSecrets(List<Room> rooms, Random random, int depth) {
        int[] chances = SECRET_CHANCES[Depth.zone(depth).ordinal()];
        int roll = random.nextInt(100);
        int count = roll < chances[0] ? 0 : roll < chances[0] + chances[1] ? 1 : 2;
        if (rooms.size() < LARGE_FLOOR) {
            count = Math.min(count, 1);
        }
        List<Room> floor = List.copyOf(rooms);
        for (int i = 0; i < count; i++) {
            List<int[]> good = new ArrayList<>();
            List<int[]> fallback = new ArrayList<>();
            for (int gx = 0; gx < GRID; gx++) {
                for (int gz = 0; gz < GRID; gz++) {
                    if (at(rooms, gx, gz) != null) {
                        continue;
                    }
                    List<Room> neighbours = besides(floor, gx, gz);
                    if (neighbours.isEmpty()
                            || neighbours.stream().anyMatch(r -> r.type == RoomType.START || r.type == RoomType.BOSS)) {
                        continue;
                    }
                    (neighbours.size() >= 2 ? good : fallback).add(new int[]{gx, gz});
                }
            }
            List<int[]> cells = good.isEmpty() ? fallback : good;
            if (cells.isEmpty()) {
                return;
            }
            int[] cell = cells.get(random.nextInt(cells.size()));
            List<Room> neighbours = besides(floor, cell[0], cell[1]);
            Room neighbour = neighbours.get(random.nextInt(neighbours.size()));
            Room secret = new Room(cell[0], cell[1]);
            secret.type = RoomType.SECRET;
            secret.distance = neighbour.distance + 1;
            for (Dir dir : Dir.values()) {
                if (neighbour.gx + dir.dx == secret.gx && neighbour.gz + dir.dz == secret.gz) {
                    neighbour.doors.add(dir);
                    neighbour.hidden.add(dir);
                    secret.doors.add(dir.opposite());
                }
            }
            rooms.add(secret);
        }
    }

    /**
     * The rooms a secret room in that cell could open to: those on its four sides, less a shop that has a doorway
     * on every other side already (the merchant's stall needs a wall).
     */
    private static List<Room> besides(List<Room> rooms, int gx, int gz) {
        List<Room> found = neighbours(rooms, gx, gz);
        found.removeIf(room -> room.type == RoomType.SHOP && room.doors.size() >= 3);
        return found;
    }

    /** The rooms of {@code rooms} on the four sides of a cell. */
    private static List<Room> neighbours(List<Room> rooms, int gx, int gz) {
        List<Room> found = new ArrayList<>();
        for (Dir dir : Dir.values()) {
            Room room = at(rooms, gx + dir.dx, gz + dir.dz);
            if (room != null) {
                found.add(room);
            }
        }
        return found;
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
