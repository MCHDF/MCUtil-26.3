package moe.mchdf.util.dungeon;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** 탐욕의 우상: an idol rises in front of the player, eats their silver and heals them for it. Once a room. */
final class RelicGreedIdol extends RelicSkill {

    /** From the payment to the healing: the idol has to rise and eat first. */
    static final int HEAL_TICKS = 54;
    private static final double AHEAD = 5.4;
    private static final double WALL_GAP = 1.2;

    RelicGreedIdol(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.GREED_IDOL);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use")) {
            return;
        }
        TreasurePlayer profile = skills.module.profile(player);
        Room room = api.room(player);
        int cost = Depth.silver(RelicUse.IDOL_COST, run.depth);
        if (room == null) {
            refuse("탐욕의 우상은 방 안에서만 쓸 수 있어요.");
        } else if (profile.idolRooms.contains(room)) {
            refuse("탐욕의 우상은 방마다 한 번만 쓸 수 있어요.");
        } else if (player.getHealth() >= api.maxHealth(player)) {
            refuse("체력이 이미 가득해요.");
        } else if (!api.spendSilver(player, cost)) {
            refuse("은화가 모자라요. " + cost + "은화가 필요해요.");
        } else {
            profile.idolRooms.add(room);
            offer(profile, room, cost);
        }
    }

    private void offer(TreasurePlayer profile, Room room, int cost) {
        RelicCast cast = cast();
        Location idol = place(cast);
        cast.fx("use", idol.getX(), idol.getY(), idol.getZ(), cost, HEAL_TICKS / 20.0);
        cast.sound(idol, Sound.BLOCK_RESPAWN_ANCHOR_AMBIENT, 1, 0.6);
        cast.plain(Particle.WAX_ON, idol.clone().add(0, 1.5, 0), 30, 0.7, 0.5);
        cast.after(HEAL_TICKS, () -> {
            double healed = api.heal(player, api.maxHealth(player));
            cast.fx("heal", healed);
            Location at = player.getLocation();
            cast.plain(Particle.HEART, at.clone().add(0, 1.2, 0), 8, 0.4, 0);
            cast.sound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 0.8);
            api.info(player, "탐욕의 우상에 " + cost + "은화를 바치고 체력을 모두 회복했어요.");
        });
        // Whoever goes down before the idol has answered gets their silver back.
        cast.onEnd(() -> {
            api.addSilver(player, cost);
            profile.idolRooms.remove(room);
        });
    }

    /** The spot on the floor the idol rises from: in front of the player, clear of the walls. */
    private Location place(RelicCast cast) {
        Vector ahead = player.getLocation().getDirection().setY(0);
        ahead = ahead.lengthSquared() < 1.0E-4 ? new Vector(0, 0, 1) : ahead.normalize();
        Location eye = player.getEyeLocation();
        RayTraceResult wall = eye.getWorld().rayTraceBlocks(eye, ahead, AHEAD + WALL_GAP, FluidCollisionMode.NEVER, true);
        double far = wall == null ? AHEAD : Math.max(0, wall.getHitPosition().distance(eye.toVector()) - WALL_GAP);
        Location at = player.getLocation().add(ahead.multiply(far));
        at.setY(cast.floor());
        return cast.inside(at, WALL_GAP);
    }
}
