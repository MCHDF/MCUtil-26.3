package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The relic one player with the MCUtil mod wears: their client says what they do with it ({@link #act}), the skill
 * decides what comes of it and lets the clients near know through a {@link RelicCast}. The messages of every relic
 * are described in {@code docs/relics.md} of the mod's repository; change that file together with the code.
 *
 * <p>A client can send anything. Whatever it says is checked against the cooldown, the room, the line of sight and
 * the relic's own reach, and what it cannot be trusted with (a hit, a distance, a place) is worked out here.
 *
 * <p>A skill lives as long as the relic is worn on one floor; its fields are what the relic remembers.
 */
abstract class RelicSkill {

    final RelicSkills skills;
    final DungeonApi api;
    final Player player;
    final DungeonRun run;
    final RelicType type;

    /** The key is held down and the relic is being aimed. */
    private @Nullable RelicCast aiming;
    private int aimedAt;

    /** Messages in the tick {@link #messageTick}, so a client cannot flood the server through a relic. */
    private int messageTick;
    private int messages;

    RelicSkill(RelicSkills skills, Player player, DungeonRun run, RelicType type) {
        this.skills = skills;
        this.api = skills.api;
        this.player = player;
        this.run = run;
        this.type = type;
    }

    // ---- what a relic implements --------------------------------------------------------

    /** The client says the player did something: every number is finite, nothing else has been checked. */
    abstract void act(String act, double[] n, int target);

    /** Every tick while the relic is worn. */
    void tick(int now) {
    }

    /** The player's weapon is about to hit a mob; {@code hit.damage} can still change. */
    void onHit(DungeonModule.Hit hit) {
    }

    /** The player's weapon has hit a mob. */
    void afterHit(DungeonModule.Hit hit) {
    }

    /** The player is about to be hurt; {@code hurt.damage} can still change. */
    void onHurt(DungeonModule.Hurt hurt) {
    }

    /** The doors of the room the player is in have shut for a fight. */
    void onFight() {
    }

    /** The relic is no longer worn: swapped, its player went down or left, the floor is over. */
    void stop() {
        cancel();
    }

    /** How full the relic is, of {@link #chargeOf}, for one that has to be filled. */
    int charge() {
        return 0;
    }

    int chargeOf() {
        return 0;
    }

    // ---- using it -----------------------------------------------------------------------

    /** Whether the relic can be used now; tells the player when it cannot. */
    final boolean ready() {
        int left = skills.module.profile(player).relicReady.getOrDefault(type, 0) - RelicCast.now();
        if (left <= 0) {
            return true;
        }
        refuse(type.label + ": " + (left + 19) / 20 + "초 남았어요.");
        return false;
    }

    /** Tells the player why not, and their client to put away what it has already begun to draw. */
    final void refuse(String why) {
        player.sendActionBar(Component.text(why, NamedTextColor.GRAY));
        ModLink.send(player, new Wire.RelicFx(type.id, "no", 0, player.getEntityId(), List.of(), List.of(), null));
    }

    final RelicCast cast() {
        return skills.cast(this);
    }

    final void cool() {
        cool(type.cooldown * 20);
    }

    final void cool(int ticks) {
        skills.module.profile(player).relicReady.put(type, RelicCast.now() + ticks);
        player.setCooldown(type.group, ticks);
    }

    /** The key goes down on a relic that is aimed before it is used. Null when that cannot begin now. */
    final @Nullable RelicCast aim() {
        if (aiming != null || !ready()) {
            return null;
        }
        aiming = cast();
        aimedAt = RelicCast.now();
        aiming.fx("aim");
        return aiming;
    }

    final @Nullable RelicCast aiming() {
        return aiming;
    }

    /** Ticks the key has been down. */
    final int aimedFor() {
        return RelicCast.now() - aimedAt;
    }

    /** The key is let go: the cast that was aimed, or null if there was none. */
    final @Nullable RelicCast letGo() {
        RelicCast cast = aiming;
        aiming = null;
        return cast != null && cast.valid() ? cast : null;
    }

    /** The key is let go without using the relic. */
    final void cancel() {
        if (aiming != null) {
            aiming.end();
            aiming = null;
        }
    }

    /** False when the client has sent more in this tick than a relic ever needs. */
    final boolean admits(int now, int limit) {
        if (messageTick != now) {
            messageTick = now;
            messages = 0;
        }
        return ++messages <= limit;
    }

    // ---- reading what the client says -----------------------------------------------------

    /** Three of the numbers as a direction, or null when they are none. */
    static @Nullable Vector direction(double[] n, int from) {
        if (n.length < from + 3) {
            return null;
        }
        Vector direction = new Vector(n[from], n[from + 1], n[from + 2]);
        double length = direction.length();
        return length < 0.5 || length > 2 ? null : direction.multiply(1 / length);
    }

    /**
     * The mob the player is pointing at: the one their client names if it stands in the line of sight (give or take
     * what it moved meanwhile), else whatever the line meets first. Null when that is a wall or nothing.
     */
    final @Nullable LivingEntity pointedAt(RelicCast cast, Vector direction, double range, int named) {
        Location eye = player.getEyeLocation();
        for (LivingEntity mob : cast.mobs(eye, range + 1)) {
            if (mob.getEntityId() == named && RelicCast.sees(eye, mob) && (mob.getBoundingBox().expand(NAMED_SLACK).contains(eye.toVector())
                    || mob.getBoundingBox().expand(NAMED_SLACK).rayTrace(eye.toVector(), direction, range + 1) != null)) {
                return mob;
            }
        }
        RayTraceResult hit = player.getWorld().rayTrace(eye, direction, range, FluidCollisionMode.NEVER, true, AIM_SIZE,
                entity -> entity instanceof LivingEntity mob && cast.reaches(mob));
        Entity met = hit == null ? null : hit.getHitEntity();
        return met instanceof LivingEntity mob ? mob : null;
    }

    /** How far beside the line of sight, in blocks, a mob the client names may be. */
    private static final double NAMED_SLACK = 0.75;
    /** Thickness of the line of sight when the client names no mob. */
    static final double AIM_SIZE = 0.3;
}
