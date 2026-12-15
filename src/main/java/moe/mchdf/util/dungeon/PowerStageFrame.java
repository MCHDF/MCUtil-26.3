package moe.mchdf.util.dungeon;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/**
 * The coordinates of one {@link PowerStage}: the origin is the middle of the floor under the altar, +z points
 * from there to where the player stood when the stage opened, +x is the player's right, +y is up. The axes
 * are fixed for the whole stage. The origin's yaw carries the turn, so a display entity spawned at the origin
 * takes stage coordinates as its translation.
 */
record PowerStageFrame(Location origin) {

    /** How far in front of a player a stage without an altar stands. */
    private static final double AHEAD = 4;

    /** A frame at {@code base} (the middle of the floor under whatever was clicked), facing the player. */
    static PowerStageFrame of(Location base, Player player) {
        Location origin = base.clone();
        Vector toPlayer = player.getLocation().toVector().subtract(origin.toVector()).setY(0);
        origin.setDirection(toPlayer.lengthSquared() < 1.0e-4 ? new Vector(0, 0, 1) : toPlayer);
        origin.setPitch(0);
        return new PowerStageFrame(origin);
    }

    /** A frame for a pick that has no altar: in front of the player, nearer when a wall is in the way. */
    static PowerStageFrame ahead(Player player) {
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().setY(0);
        dir = dir.lengthSquared() < 1.0e-4 ? new Vector(0, 0, 1) : dir.normalize();
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, dir, AHEAD + 1, FluidCollisionMode.NEVER, true);
        double distance = hit == null ? AHEAD
                : Math.clamp(hit.getHitPosition().distance(eye.toVector()) - 1, 1.5, AHEAD);
        Location feet = player.getLocation();
        return of(feet.clone().add(dir.multiply(distance)), player);
    }

    private Vector3f rotate(Vector3f local) {
        return new Vector3f(local).rotateY((float) Math.toRadians(-origin.getYaw()));
    }

    Location world(Vector3f local) {
        Vector3f v = rotate(local);
        Location at = origin.clone().add(v.x, v.y, v.z);
        at.setYaw(0);
        return at;
    }

    Vector3f local(Location world) {
        return world.toVector().subtract(origin.toVector()).toVector3f()
                .rotateY((float) Math.toRadians(origin.getYaw()));
    }
}
