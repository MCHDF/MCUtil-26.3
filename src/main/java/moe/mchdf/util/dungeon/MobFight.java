package moe.mchdf.util.dungeon;

import org.bukkit.Location;

import java.util.ArrayList;
import java.util.List;

/**
 * The fight of one combat room: every wave as it was planned when the doors locked, how far the waves have
 * come and the silver that is still to drop. Kept in {@link Room#data}.
 */
final class MobFight {

    /** Key of the fight in {@link Room#data}. */
    static final String KEY = "mob:fight";

    enum Phase {
        /** Particles and a sound at the spawn points for a second. */
        WARNING,
        /** The wave is out. */
        ACTIVE,
        /** The wave is dead; the next one is announced shortly. */
        GAP
    }

    /** One mob (or pack) of a planned wave. */
    static final class Planned {
        final MobKind kind;
        final boolean elite;
        /** Its part of the room's mob silver. */
        int silver;

        Planned(MobKind kind, boolean elite) {
            this.kind = kind;
            this.elite = elite;
        }

        /** Threat as it weighs in the silver split: an elite counts double. */
        int silverWeight() {
            return kind.threat * (elite ? 2 : 1);
        }
    }

    final List<List<Planned>> waves = new ArrayList<>();
    /** Index of the wave that is announced or out. */
    int index;
    Phase phase = Phase.WARNING;
    int phaseTick;
    /** Where the announced wave will appear. */
    final List<Location> spots = new ArrayList<>();
    /** Mob silver nobody has dropped yet: rounding leftovers and the shares of mobs that vanished. */
    int pool;
    /** The room's clear bonus. */
    int clearSilver;
    /** When a mob of the room last took damage (or the wave appeared). */
    int lastDamageTick;
    /** The party size the waves were planned for; they shrink when it goes down ({@link MobPlanner#rescale}). */
    int plannedParty;
    /** Mobs the wave that is out brought in, for the wave bar's share of it that is dead. */
    int spawned;
    /** The waves' progress bar of a room with more than one wave, and who sees it. */
    net.kyori.adventure.bossbar.@org.jetbrains.annotations.Nullable BossBar bar;
    final java.util.Set<org.bukkit.entity.Player> viewers = new java.util.HashSet<>();

    boolean lastWave() {
        return index >= waves.size() - 1;
    }
}
