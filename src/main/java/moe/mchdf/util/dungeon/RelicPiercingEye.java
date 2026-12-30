package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 꿰뚫는 눈: held down, the wall the player looks at opens like an eye. They see what waits in the next room, and
 * a secret room behind a cracked wall is found for the whole party. Only the player learns the rest.
 */
final class RelicPiercingEye extends RelicSkill {

    static final int LONGEST_TICKS = 130;
    /** Let go sooner than this, the eye was never open: no cooldown. */
    private static final int BLINK_TICKS = 4;

    private @Nullable Dir side;

    RelicPiercingEye(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.PIERCING_EYE);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "aim" -> {
                RelicCast cast = aim();
                if (cast != null) {
                    side = null;
                    cast.sound(player.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.8, 0.7);
                }
            }
            case "release", "cancel" -> close();
            default -> {
            }
        }
    }

    @Override
    void tick(int now) {
        RelicCast cast = aiming();
        if (cast == null) {
            return;
        }
        if (aimedFor() >= LONGEST_TICKS || cast.room != api.room(player) && api.room(player) != null) {
            close();
            return;
        }
        if (aimedFor() % 6 == 0) {
            cast.plain(Particle.WITCH, player.getEyeLocation().add(player.getLocation().getDirection()), 4, 0.25, 0);
        }
        Dir looked = cast.room == null ? null : lookedAt(cast.room);
        if (looked != null && looked != side && aimedFor() >= BLINK_TICKS) {
            side = looked;
            look(cast, cast.room, looked);
        }
    }

    private void close() {
        if (aiming() != null && aimedFor() >= BLINK_TICKS) {
            cool();
        }
        cancel();
    }

    @Override
    void stop() {
        close();
    }

    /** The wall the player's look ends on; null for the floor and the ceiling. */
    private @Nullable Dir lookedAt(Room room) {
        Vector eye = player.getEyeLocation().toVector().subtract(room.origin.toVector());
        Vector look = player.getEyeLocation().getDirection();
        double floor = look.getY() < 0 ? (1 - eye.getY()) / look.getY() : (Room.HEIGHT - 1 - eye.getY()) / look.getY();
        double nearest = look.getY() == 0 ? Double.MAX_VALUE : floor;
        Dir wall = null;
        for (Dir dir : Dir.values()) {
            double along = look.getX() * dir.dx + look.getZ() * dir.dz;
            double from = eye.getX() * dir.dx + eye.getZ() * dir.dz;
            double far = dir.dx + dir.dz > 0 ? Room.SIZE - 1 : -1;
            if (along > 1.0E-6 && (far - from) / along < nearest) {
                nearest = (far - from) / along;
                wall = dir;
            }
        }
        return wall;
    }

    /** Shows the player the room behind that wall. */
    private void look(RelicCast cast, Room room, Dir dir) {
        Room beyond = FloorPlan.at(run.rooms, room.gx + dir.dx, room.gz + dir.dz);
        boolean hidden = room.hidden.contains(dir);
        // A secret room is found from the one side whose wall is cracked.
        if (beyond == null || beyond.origin == null || beyond.workshop || beyond.type == RoomType.SECRET && !room.doors.contains(dir)) {
            cast.tell("see", List.of(), "벽뿐이에요", dir.ordinal(), 0, 0, 0, 0);
            return;
        }
        List<Double> numbers = new ArrayList<>(List.of((double) dir.ordinal(), hidden ? 2.0 : 1.0, beyond.origin.getX(),
                beyond.origin.getY(), beyond.origin.getZ()));
        StringBuilder text = new StringBuilder();
        List<LivingEntity> living = new ArrayList<>();
        int mobs = 0;
        if (beyond.type == RoomType.COMBAT && beyond.state == Room.State.IDLE && Services.mobs != null) {
            for (Services.WaitingMob mob : Services.mobs.waiting(run, beyond)) {
                mobs++;
                place(numbers, mob.at());
                text.append('\n').append(mob.type().getKey().getKey()).append(mob.elite() ? "*" : "");
            }
        } else {
            for (LivingEntity mob : skills.module.mobsNear(beyond.center(), Room.SIZE)) {
                if (beyond.contains(mob.getLocation())) {
                    mobs++;
                    living.add(mob);
                    place(numbers, mob.getLocation());
                    text.append('\n').append(mob.getType().getKey().getKey()).append(api.isElite(mob) ? "*" : "");
                }
            }
        }
        text.insert(0, name(beyond, hidden) + (mobs > 0 ? " · 몹 " + mobs : ""));
        cast.tell("see", living, text.toString(), numbers.stream().mapToDouble(Double::doubleValue).toArray());
        if (hidden && !beyond.revealed) {
            api.revealSecret(run, room, dir);
            cast.tell("found", List.of(), null, dir.ordinal());
            player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.8f);
            for (Player member : api.players(run)) {
                api.info(member, member.equals(player) ? "금 간 벽 너머의 비밀 방을 찾았어요. 지도에 나타나요."
                        : player.getName() + "님이 비밀 방을 찾았어요. 지도에 나타나요.");
            }
        }
    }

    private static void place(List<Double> numbers, Location at) {
        numbers.addAll(List.of(at.getX(), at.getY(), at.getZ()));
    }

    private static String name(Room room, boolean hidden) {
        return switch (room.type) {
            case START -> "시작 방";
            case COMBAT -> room.state == Room.State.CLEARED ? "비워 낸 전투 방" : "전투 방";
            case TREASURE -> "보물 방";
            case SHOP -> "상점";
            case SECRET -> hidden ? "숨은 비밀 방" : "비밀 방";
            case BOSS -> "보스 방";
        };
    }
}
