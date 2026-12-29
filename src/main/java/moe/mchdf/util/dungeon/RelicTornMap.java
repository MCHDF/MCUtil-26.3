package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 찢어진 지도: the player picks a room somebody of the party has been in, and space tears to let them through. */
final class RelicTornMap extends RelicSkill {

    static final int TEAR_TICKS = 25;
    /** Steps into the room from its doorway. */
    private static final int INSIDE = 2;

    private boolean tearing;

    RelicTornMap(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.TORN_MAP);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "use" -> {
                if (!tearing && ready() && calm()) {
                    cast().tell("open", List.of(), null);
                    player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.8f);
                }
            }
            case "go" -> {
                if (!tearing && n.length >= 2 && ready() && calm()) {
                    go(FloorPlan.at(run.rooms, (int) Math.round(n[0]), (int) Math.round(n[1])));
                }
            }
            default -> {
            }
        }
    }

    /** Whether nobody of the party is fighting: no way out of a locked room, and none into one. */
    private boolean calm() {
        if (fighting()) {
            refuse("싸우는 동안에는 지도를 쓸 수 없어요.");
            return false;
        }
        return true;
    }

    private boolean fighting() {
        return run.rooms.stream().anyMatch(room -> room.state == Room.State.FIGHTING);
    }

    private boolean open(@Nullable Room room) {
        return room != null && room.visited && room.origin != null && !room.retired && !room.workshop;
    }

    private void go(@Nullable Room room) {
        if (!open(room)) {
            refuse("가 본 방으로만 건너갈 수 있어요.");
            return;
        }
        if (room == run.roomAt(player.getLocation())) {
            refuse("이미 그 방에 있어요.");
            return;
        }
        cool();
        tearing = true;
        RelicCast cast = cast();
        Location from = player.getLocation();
        Location to = arrival(room);
        cast.fx("tear", TEAR_TICKS / 20.0, from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ(), to.getYaw());
        cast.sound(from, Sound.ITEM_BOOK_PAGE_TURN, 1.2, 0.5);
        cast.sound(from, Sound.BLOCK_PORTAL_TRIGGER, 0.4, 1.8);
        cast.plain(Particle.REVERSE_PORTAL, from.clone().add(0, 1, 0), 40, 0.4, 0.05);
        cast.after(TEAR_TICKS, () -> {
            tearing = false;
            if (fighting() || !open(room)) {
                // The party walked into a fight meanwhile: the player belongs there, not elsewhere.
                cast.fx("end");
                cool(0);
                return;
            }
            player.teleport(to);
            player.setVelocity(new Vector());
            player.setFallDistance(0);
            cast.fx("arrive", to.getX(), to.getY(), to.getZ(), to.getYaw());
            cast.sound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7, 0.7);
            cast.plain(Particle.REVERSE_PORTAL, to.clone().add(0, 1, 0), 40, 0.4, 0.05);
        });
        cast.onEnd(() -> tearing = false);
    }

    /** Just inside a doorway of the room, as if the player had walked in. */
    private static Location arrival(Room room) {
        for (Dir dir : room.doors) {
            if (!room.hidden.contains(dir)) {
                return RoomBuilder.insideDoor(room, dir, INSIDE);
            }
        }
        return room.arrival();
    }
}
