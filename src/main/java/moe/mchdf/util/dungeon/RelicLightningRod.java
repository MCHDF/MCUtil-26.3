package moe.mchdf.util.dungeon;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.List;

/** 벼락 피뢰침: held to choose the place, let go and lightning strikes it three times. */
final class RelicLightningRod extends RelicSkill {

    static final int FIRST_TICKS = 6;

    RelicLightningRod(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.LIGHTNING_ROD);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "aim" -> aim();
            case "cancel" -> cancel();
            case "release" -> {
                RelicCast cast = letGo();
                if (cast != null) {
                    Vector direction = direction(n, 0);
                    call(cast, direction == null ? player.getEyeLocation().getDirection() : direction, target);
                }
            }
            default -> {
            }
        }
    }

    private void call(RelicCast cast, Vector direction, int target) {
        Location at;
        LivingEntity mob = pointedAt(cast, direction, RelicUse.ROD_RANGE, target);
        if (mob != null) {
            at = mob.getLocation();
        } else {
            Location eye = player.getEyeLocation();
            RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, direction, RelicUse.ROD_RANGE, FluidCollisionMode.NEVER, true);
            if (hit == null) {
                cast.end();
                refuse("바라보는 곳이 너무 멀어요.");
                return;
            }
            at = hit.getHitPosition().toLocation(eye.getWorld());
        }
        cool();
        cast.fx("fall", at.getX(), at.getY(), at.getZ(), FIRST_TICKS / 20.0, RelicUse.ROD_STRIKE_GAP / 20.0,
                RelicUse.ROD_STRIKES, RelicUse.ROD_RADIUS);
        for (int i = 0; i < RelicUse.ROD_STRIKES; i++) {
            int strike = i;
            cast.after(FIRST_TICKS + i * RelicUse.ROD_STRIKE_GAP, () -> strike(cast, at, strike));
        }
    }

    private void strike(RelicCast cast, Location at, int count) {
        // The vanilla bolt brings its own thunder; players with the mod get the thunder alone.
        cast.hideFromMods(at.getWorld().strikeLightningEffect(at));
        cast.thunder(at);
        List<LivingEntity> mobs = cast.mobs(at, RelicUse.ROD_RADIUS);
        cast.fx("strike", mobs, count, at.getX(), at.getY(), at.getZ());
        for (LivingEntity mob : mobs) {
            cast.damage(mob, RelicUse.ROD_POWER);
        }
    }
}
