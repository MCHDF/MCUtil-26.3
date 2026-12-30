package moe.mchdf.util.dungeon;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.util.Vector;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Mobs a relic keeps from acting. A stopped mob stands still in the middle of what it did, in the air too; a dazed
 * one has no will of its own but still falls and can be thrown; a carried one is moved by the relic. Every hold
 * ends by itself when its time is up, so nothing has to remember to let a mob go.
 */
final class RelicHold {

    /** A carried mob is let go when it has not been carried on for this long. */
    private static final int CARRY_TICKS = 2;
    /** Long enough to come down from any ceiling. */
    private static final int SOFT_TICKS = 40;

    /** Mobs and the tick each hold on them ends. */
    private final Map<LivingEntity, Integer> stopped = new IdentityHashMap<>();
    private final Map<LivingEntity, Integer> dazed = new IdentityHashMap<>();
    private final Map<LivingEntity, Integer> afloat = new IdentityHashMap<>();
    /** Mobs dropped from a height, which that fall does not hurt. */
    private final Map<LivingEntity, Integer> soft = new IdentityHashMap<>();

    /** Stops the mob dead: no movement, no gravity, no attacks. */
    void stop(LivingEntity mob, int ticks) {
        if (stopped.containsKey(mob) || mob.hasAI()) {
            mob.setAI(false);
            extend(stopped, mob, ticks);
        }
    }

    /** Takes the mob's will away; it can still be thrown about. Bosses keep theirs: their fight rules over it. */
    void daze(LivingEntity mob, int ticks) {
        if (mob instanceof Mob creature && (dazed.containsKey(mob) || creature.isAware())
                && !mob.getPersistentDataContainer().has(DungeonKeys.BOSS)) {
            creature.setAware(false);
            extend(dazed, mob, ticks);
        }
    }

    /** Moves the mob by this much in the next tick, whatever pulls at it. Called every tick while it is carried. */
    void carry(LivingEntity mob, Vector step) {
        LivingEntity body = body(mob);
        daze(mob, CARRY_TICKS);
        daze(body, CARRY_TICKS);
        if (afloat.containsKey(body) || body.hasGravity()) {
            body.setGravity(false);
            extend(afloat, body, CARRY_TICKS);
        }
        body.setFallDistance(0);
        body.setVelocity(step);
    }

    /** Whether a relic is moving the mob right now. */
    boolean isCarried(LivingEntity mob) {
        return afloat.containsKey(body(mob));
    }

    /** The mob is let go in the air: the fall to the floor does not hurt it. */
    void landSoftly(LivingEntity mob) {
        extend(soft, mob, SOFT_TICKS);
    }

    /** Whether something keeps the mob from acting on its own will, be it a relic or the fight it belongs to. */
    static boolean isHeld(Mob mob) {
        return !mob.hasAI() || !mob.isAware();
    }

    /** What has to be moved to move the mob: the animal under a rider. */
    static LivingEntity body(LivingEntity mob) {
        Entity vehicle = mob.getVehicle();
        return vehicle instanceof LivingEntity carrier ? body(carrier) : mob;
    }

    boolean isStopped(LivingEntity mob) {
        return stopped.containsKey(mob);
    }

    /** Lets a stopped mob go before its time. */
    void release(LivingEntity mob) {
        if (stopped.remove(mob) != null && mob.isValid()) {
            mob.setAI(true);
        }
    }

    private static void extend(Map<LivingEntity, Integer> holds, LivingEntity mob, int ticks) {
        holds.merge(mob, Bukkit.getCurrentTick() + ticks, Math::max);
    }

    void tick(int now) {
        end(stopped, now, RelicHold::wake);
        end(dazed, now, RelicHold::rouse);
        end(afloat, now, mob -> mob.setGravity(true));
        soft.keySet().forEach(mob -> mob.setFallDistance(0));
        end(soft, now, mob -> {
        });
    }

    void shutdown() {
        tick(Integer.MAX_VALUE);
    }

    private static void wake(LivingEntity mob) {
        mob.setAI(true);
    }

    private static void rouse(LivingEntity mob) {
        ((Mob) mob).setAware(true);
    }

    private static void end(Map<LivingEntity, Integer> holds, int now, Consumer<LivingEntity> free) {
        for (Iterator<Map.Entry<LivingEntity, Integer>> it = holds.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<LivingEntity, Integer> hold = it.next();
            LivingEntity mob = hold.getKey();
            boolean over = now >= hold.getValue();
            if (over || !mob.isValid()) {
                it.remove();
            }
            if (over && mob.isValid()) {
                free.accept(mob);
            }
        }
    }
}
