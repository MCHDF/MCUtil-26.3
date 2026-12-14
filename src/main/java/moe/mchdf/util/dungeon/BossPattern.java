package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Sound;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;

/**
 * One attack of a boss, as {@link BossFight} runs it: wait for the cooldown, announce it for the telegraph
 * time (boss glow, the pattern's own sound, whatever {@link #onStart} draws), fire, optionally stay active
 * for a while (a dash, a volley), then recover. Built fluently:
 *
 * <pre>
 * pattern("slam", "내려찍기").weight(3).cooldown(100).glow(BossPattern.MELEE).sound(Sound.X, 0.6f)
 *         .when(() -> near(5))
 *         .onStart(() -> strike(body.getLocation(), 3, telegraphLength(), 1.0, null, null));
 * </pre>
 *
 * All times are in ticks; the fight advances in steps of {@link BossFight#STEP}.
 */
final class BossPattern {

    /** Glow colours by kind of attack, the same for every boss. */
    static final NamedTextColor MELEE = NamedTextColor.YELLOW;
    static final NamedTextColor RANGED = NamedTextColor.LIGHT_PURPLE;
    static final NamedTextColor BIG = NamedTextColor.RED;

    final String id;
    /** Shown in the action bar when the pattern is {@link #big}. */
    final String name;
    int weight = 1;
    int cooldown = 100;
    /** Telegraph ticks, or -1 for the zone's telegraph time. */
    int telegraph = -1;
    /** Telegraph ticks of the second and later rounds of a repeated pattern, or -1 for the same as the first. */
    int repeatTelegraph = -1;
    int active;
    int recover = 20;
    int minPhase = 1;
    int maxPhase = Integer.MAX_VALUE;
    boolean big;
    /** Chosen before any other pattern whenever it is ready (a reaction, like leaping away). */
    boolean urgent;
    /** Whether the boss stands still while it announces the attack. */
    boolean freeze = true;
    NamedTextColor glow;
    Sound sound;
    float pitch = 1;
    BooleanSupplier when = () -> true;
    IntSupplier repeats = () -> 1;
    Runnable onStart = () -> {
    };
    IntConsumer onTelegraph = elapsed -> {
    };
    Runnable onFire = () -> {
    };
    IntPredicate onActive = elapsed -> true;
    Runnable onEnd = () -> {
    };
    Runnable onCancel = () -> {
    };

    /** The fight tick from which the pattern may be chosen again. */
    int readyAt;

    BossPattern(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /** Relative chance among the patterns that are ready. */
    BossPattern weight(int weight) {
        this.weight = weight;
        return this;
    }

    /** Ticks before the pattern can be used again, counted from its end. */
    BossPattern cooldown(int ticks) {
        this.cooldown = ticks;
        return this;
    }

    /** A fixed telegraph time instead of the zone's. */
    BossPattern telegraph(int ticks) {
        this.telegraph = ticks;
        return this;
    }

    /** Ticks the pattern stays active after firing; {@link #onActive} runs every step meanwhile. */
    BossPattern active(int ticks) {
        this.active = ticks;
        return this;
    }

    /** Ticks the boss needs after the pattern before it moves on. */
    BossPattern recover(int ticks) {
        this.recover = ticks;
        return this;
    }

    /** The phases (1-based, inclusive) the pattern is used in. */
    BossPattern phases(int min, int max) {
        this.minPhase = min;
        this.maxPhase = max;
        return this;
    }

    BossPattern fromPhase(int min) {
        this.minPhase = min;
        return this;
    }

    /** A big move: its name goes to the players' action bar. */
    BossPattern big() {
        this.big = true;
        return this;
    }

    BossPattern urgent() {
        this.urgent = true;
        return this;
    }

    /** The boss keeps moving while it announces the attack. */
    BossPattern mobile() {
        this.freeze = false;
        return this;
    }

    BossPattern glow(NamedTextColor color) {
        this.glow = color;
        return this;
    }

    /** The pattern's own sound, played when the telegraph starts. */
    BossPattern sound(Sound sound, float pitch) {
        this.sound = sound;
        this.pitch = pitch;
        return this;
    }

    /** An extra condition for choosing the pattern. */
    BossPattern when(BooleanSupplier when) {
        this.when = when;
        return this;
    }

    /** How many rounds (telegraph, fire, active) one use of the pattern has; asked when it is chosen. */
    BossPattern repeats(IntSupplier repeats) {
        this.repeats = repeats;
        return this;
    }

    BossPattern repeatTelegraph(int ticks) {
        this.repeatTelegraph = ticks;
        return this;
    }

    /** Runs when a telegraph starts (every round): draw the warning. */
    BossPattern onStart(Runnable onStart) {
        this.onStart = onStart;
        return this;
    }

    /** Runs every step of the telegraph with the ticks elapsed. */
    BossPattern onTelegraph(IntConsumer onTelegraph) {
        this.onTelegraph = onTelegraph;
        return this;
    }

    /** Runs when the telegraph is over: the attack itself. */
    BossPattern onFire(Runnable onFire) {
        this.onFire = onFire;
        return this;
    }

    /** Runs every step while active with the ticks elapsed since firing; return false to end early. */
    BossPattern onActive(IntPredicate onActive) {
        this.onActive = onActive;
        return this;
    }

    /** Runs when a round ends normally. */
    BossPattern onEnd(Runnable onEnd) {
        this.onEnd = onEnd;
        return this;
    }

    /** Runs when the pattern is cut short (a phase change, a stun, the boss's death): remove its warning. */
    BossPattern onCancel(Runnable onCancel) {
        this.onCancel = onCancel;
        return this;
    }
}
