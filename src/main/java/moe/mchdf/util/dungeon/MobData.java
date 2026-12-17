package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the mob module knows about one mob it spawned: what it is, what it is worth and where its
 * behaviours stand. Kept in memory by entity id for as long as the mob lives.
 */
final class MobData {

    /** Bodies that pay out together (a silverfish swarm, a ram and its rider): the last one to die drops the share. */
    static final class Pack {
        int alive;
        int silver;
    }

    final LivingEntity entity;
    /** The kind, or null for a vex and for an elite of a type the caller chose. */
    final @Nullable MobKind kind;
    /** The kind id written to {@link DungeonKeys#MOB}. */
    final String id;
    /** The Korean name without an elite prefix. */
    final String label;
    final DungeonRun run;
    final Room room;
    final Set<MobAffix> affixes = EnumSet.noneOf(MobAffix.class);
    boolean elite;
    /** Whether dying pays silver and rolls for an item. */
    boolean reward;
    /** Whether the room's fight waits for this mob; its pieces, vexes and copies inherit it. */
    boolean counted;
    /** Damage one of its hits deals to a player. */
    double attack;
    /** Max health over the mob's base health: what a split piece multiplies its own base by. */
    double healthScale = 1;
    /** Silver this mob drops when it dies (a pack keeps it in {@link Pack#silver}). */
    int silver;
    @Nullable Pack pack;

    // ---- behaviour state (ticks are server ticks) ---------------------------------------

    /** Standing frozen by a charge's wind-up or stun: its speed modifier is on. */
    boolean frozen;
    /** Until this tick the mob is stunned and its hits do nothing. */
    int stunnedUntil;
    /** 0 idle, 1 winding up, 2 running. */
    int chargePhase;
    int chargeTick;
    int nextCharge;
    @Nullable Vector chargeDir;
    final Set<UUID> chargeHit = new HashSet<>();
    /** When the kind's timed ability (heal, stalk, roar, rise) is due. */
    int nextAbility;
    /** The player a charge is wound up at, or a stalk has been announced to (it lands at {@link #nextAbility}). */
    @Nullable UUID aim;
    /** When the next particle pulse is due. */
    int nextPulse;
    /** When the shield affix next refills. */
    int nextShield;
    /** When the teleport affix may fire again. */
    int nextBlink;
    /** Until this tick the shield bearer's shield is down; 0 while it is up. */
    int shieldDownUntil;
    /** Arrows shot since the last reposition. */
    int shots;
    /** Server tick until which the mob catches its breath after an attack: its vanilla attack goals wait. */
    int recoverUntil;
    /** Server tick from which that pause holds the mob; for an archer it starts some time after the shot. */
    int recoverFrom;
    /** Vexes of a summoner. */
    final List<LivingEntity> vexes = new ArrayList<>();
    int vexTotal;
    /** Where the mob last stood when it was seen to move, and when. */
    @Nullable Location lastSpot;
    int lastMoved;
    /** A dead slime or magma cube splits about a second later; the fight waits until this tick for it. */
    int splitUntil;

    MobData(LivingEntity entity, @Nullable MobKind kind, String id, String label, DungeonRun run, Room room) {
        this.entity = entity;
        this.kind = kind;
        this.id = id;
        this.label = label;
        this.run = run;
        this.room = room;
    }

    boolean has(MobKind.Trait trait) {
        return kind != null && kind.has(trait);
    }

    boolean alive() {
        return entity.isValid() && !entity.isDead();
    }
}
