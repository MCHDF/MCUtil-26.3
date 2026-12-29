package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * One use of a relic by a player with the mod: what still happens in the ticks after it, and who sees it. Players
 * of the entry who are near get the relic's own effect if they have the mod ({@link #fx}) and a few vanilla
 * particles if they don't ({@link #plain}); sounds are for everyone. A cast ends with its player: when they go
 * down, leave or change floors the rest of it does not happen.
 */
final class RelicCast {

    /** Something that goes on for a while. Called every tick, from the next one on, with 1, 2, 3...; false ends it. */
    interface Step {
        boolean go(int age);
    }

    private static final class Running {
        final Step step;
        int age;

        Running(Step step) {
            this.step = step;
        }
    }

    /** After a flight the player is drawn on for so long, by this share of what is left, until so near. */
    private static final int SETTLE_TICKS = 7;
    private static final double SETTLE_SHARE = 0.4;
    private static final double SETTLED = 0.3;
    /** Players farther away than this are not told. */
    private static final double SIGHT = 64;

    /** Tells the messages of one cast from another's. */
    final int id;
    final Player player;
    final DungeonRun run;
    /** The room the player was in; what they do stays in it. Null between two floors. */
    final @Nullable Room room;
    private final RelicSkills skills;
    private final DungeonApi api;
    private final RelicType type;
    private final int depth;
    private final List<Running> running = new ArrayList<>();
    private @Nullable Runnable onEnd;
    private boolean ended;

    RelicCast(RelicSkills skills, int id, Player player, DungeonRun run, RelicType type) {
        this.skills = skills;
        this.api = skills.api;
        this.id = id;
        this.player = player;
        this.run = run;
        this.type = type;
        this.depth = run.depth;
        this.room = run.roomAt(player.getLocation());
    }

    // ---- time ---------------------------------------------------------------------------

    void every(Step step) {
        running.add(new Running(step));
        skills.goOn(this);
    }

    void after(int ticks, Runnable action) {
        every(age -> {
            if (age < ticks) {
                return true;
            }
            action.run();
            return false;
        });
    }

    /** What to clean up when the cast is cut short. */
    void onEnd(Runnable action) {
        onEnd = action;
    }

    /** Whether the player can still go on with it. */
    boolean valid() {
        return !ended && player.isOnline() && api.run(player) == run && !api.isDown(player) && !run.busy && run.depth == depth;
    }

    /** Goes on for one tick; false when nothing is left to do. */
    boolean tick() {
        if (!valid()) {
            end();
            return false;
        }
        for (Running each : new ArrayList<>(running)) {
            if (!each.step.go(++each.age)) {
                running.remove(each);
            }
            if (ended) {
                return false;
            }
        }
        ended = running.isEmpty();
        return !ended;
    }

    /** Cuts the cast short: nothing more happens and the clients let its effect fade. Nothing if it is over anyway. */
    void end() {
        if (ended) {
            return;
        }
        ended = true;
        running.clear();
        if (onEnd != null) {
            onEnd.run();
        }
        fx("end");
    }

    // ---- who sees it --------------------------------------------------------------------

    private void viewers(boolean mod, Consumer<Player> each) {
        Location at = player.getLocation();
        for (Player viewer : api.players(run)) {
            if (ModLink.has(viewer) == mod && viewer.getWorld().equals(at.getWorld())
                    && viewer.getLocation().distanceSquared(at) <= SIGHT * SIGHT) {
                each.accept(viewer);
            }
        }
    }

    void fx(String act, double... n) {
        fx(act, List.of(), n);
    }

    void fx(String act, Collection<? extends Entity> mobs, double... n) {
        fx(act, mobs, null, n);
    }

    /** Tells everyone near who has the mod. What the numbers mean is in the mod's docs/relics.md. */
    void fx(String act, Collection<? extends Entity> mobs, @Nullable String text, double... n) {
        Wire.RelicFx message = message(act, mobs, text, n);
        viewers(true, viewer -> ModLink.send(viewer, message));
    }

    /** Tells only the player: what nobody else may know or needs. */
    void tell(String act, Collection<? extends Entity> mobs, @Nullable String text, double... n) {
        ModLink.send(player, message(act, mobs, text, n));
    }

    private Wire.RelicFx message(String act, Collection<? extends Entity> mobs, @Nullable String text, double[] n) {
        List<Double> numbers = new ArrayList<>(n.length);
        for (double number : n) {
            numbers.add(Math.round(number * 1000) / 1000.0);
        }
        return new Wire.RelicFx(type.id, act, id, player.getEntityId(), numbers,
                mobs.stream().map(Entity::getEntityId).toList(), text);
    }

    /** Particles for players near who do not have the mod. */
    void plain(Particle particle, Location at, int count, double spread, double speed) {
        plain(particle, at, count, spread, speed, null);
    }

    <T> void plain(Particle particle, Location at, int count, double spread, double speed, @Nullable T data) {
        viewers(false, viewer -> viewer.spawnParticle(particle, at, count, spread, spread, spread, speed, data));
    }

    /** A line of particles for players near who do not have the mod. */
    void plainLine(Particle particle, Location from, Location to) {
        Vector way = to.toVector().subtract(from.toVector());
        int points = (int) Math.min(60, way.length() * 3);
        for (int i = 0; i <= points; i++) {
            plain(particle, from.clone().add(way.clone().multiply((double) i / Math.max(1, points))), 1, 0, 0);
        }
    }

    /** Hides a vanilla effect from everyone who sees the mod's own. */
    void hideFromMods(Entity entity) {
        for (Player viewer : api.players(run)) {
            if (ModLink.has(viewer)) {
                viewer.hideEntity(api.plugin(), entity);
            }
        }
    }

    /** The sound of a lightning strike for players with the mod, from whom the vanilla bolt is hidden. */
    void thunder(Location at) {
        viewers(true, viewer -> {
            viewer.playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.5f, 0.8f);
            viewer.playSound(at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.1f);
        });
    }

    /** Whether someone of the entry sees the game without the mod. */
    boolean watchedPlainly() {
        return api.players(run).stream().anyMatch(viewer -> !ModLink.has(viewer));
    }

    void sound(Location at, Sound sound, double volume, double pitch) {
        at.getWorld().playSound(at, sound, (float) volume, (float) pitch);
    }

    // ---- what it does -------------------------------------------------------------------

    /** Living mobs of the room within {@code radius} of the location; never allies, never those of the next room. */
    List<LivingEntity> mobs(Location at, double radius) {
        List<LivingEntity> mobs = skills.module.mobsNear(at, radius);
        mobs.removeIf(mob -> !inRoom(mob));
        return mobs;
    }

    /** Every living mob of the room. */
    List<LivingEntity> mobs() {
        return room == null ? List.of() : mobs(room.center(), Room.SIZE);
    }

    boolean inRoom(LivingEntity mob) {
        return room == null || run.roomAt(mob.getLocation()) == room;
    }

    /** Whether the relic can still do something to the mob. */
    boolean reaches(LivingEntity mob) {
        return mob.isValid() && !mob.isDead() && api.isDungeonMob(mob) && inRoom(mob);
    }

    /** Hurts the mob for this many times the player's weapon power. */
    void damage(LivingEntity mob, double power) {
        api.damage(player, mob, api.weaponPower(player) * power);
    }

    /** Throws a mob; a boss stands where it is. */
    void fling(LivingEntity mob, Vector velocity, int dazeTicks) {
        if (mob.isValid() && !mob.isDead() && !api.isBoss(mob)) {
            skills.hold.daze(mob, dazeTicks);
            RelicHold.body(mob).setVelocity(velocity);
        }
    }

    /**
     * Carries the player along a way, one velocity a tick: {@code way} says where they are after 0 to {@code ticks}
     * ticks. Their own game moves them, a little behind and now and then missing a step, so at the end they are
     * drawn on to where the way leads. Then {@code landed}.
     */
    void carry(int ticks, IntFunction<Vector> way, Runnable landed) {
        Vector end = way.apply(ticks);
        every(age -> {
            player.setFallDistance(0);
            if (age <= ticks) {
                player.setVelocity(way.apply(age).subtract(way.apply(age - 1)));
                return true;
            }
            if (age == ticks + 1) {
                landed.run();
            }
            Vector left = end.clone().subtract(player.getLocation().toVector());
            if (age > ticks + SETTLE_TICKS || left.length() < SETTLED) {
                player.setVelocity(new Vector());
                return false;
            }
            player.setVelocity(left.multiply(SETTLE_SHARE));
            return true;
        });
    }

    // ---- the room -----------------------------------------------------------------------

    /** The middle of the mob, where chains and blades meet it. */
    static Location chest(Entity mob) {
        return mob.getLocation().add(0, mob.getHeight() * 0.55, 0);
    }

    /** Whether nothing but air lies between the two places. */
    static boolean clear(Location from, Location to) {
        Vector way = to.toVector().subtract(from.toVector());
        double length = way.length();
        return length < 1.0E-3 || from.getWorld().rayTraceBlocks(from, way, length, FluidCollisionMode.NEVER, true) == null;
    }

    /** Whether the mob's middle or head can be seen from there. */
    static boolean sees(Location eye, LivingEntity mob) {
        return clear(eye, chest(mob)) || clear(eye, mob.getEyeLocation());
    }

    /** Height of the floor the player's room stands on. */
    double floor() {
        return room == null ? player.getLocation().getY() : room.origin.getY() + 1;
    }

    /** Keeps the spot inside the walls of the player's room. */
    Location inside(Location at, double margin) {
        if (room != null) {
            at.setX(Math.clamp(at.getX(), room.origin.getX() + 1 + margin, room.origin.getX() + Room.SIZE - 1 - margin));
            at.setZ(Math.clamp(at.getZ(), room.origin.getZ() + 1 + margin, room.origin.getZ() + Room.SIZE - 1 - margin));
        }
        return at;
    }

    World world() {
        return player.getWorld();
    }

    static int now() {
        return Bukkit.getCurrentTick();
    }
}
