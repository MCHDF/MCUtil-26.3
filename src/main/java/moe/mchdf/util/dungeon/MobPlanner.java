package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * The numbers of the mob design: the health and attack factors, the threat budget of a wave, which mobs
 * fill it and how a room's silver is split. Pure arithmetic, no entities.
 */
final class MobPlanner {

    static final double DEPTH_HEALTH = 0.12;
    static final double DEPTH_ATTACK = 0.08;
    static final double RUN_HEALTH = 0.5;
    static final double RUN_ATTACK = 0.25;
    static final double PARTY_COUNT = 0.5;
    static final double PARTY_HEALTH = 0.25;
    static final double ELITE_HEALTH = 2;
    static final double ELITE_SCALE = 1.15;
    static final double ELITE_KNOCKBACK_RESISTANCE = 0.3;
    /** An elite spends this many times its threat from the wave's budget. */
    static final double ELITE_COST = 1.5;
    static final double ELITE_CHANCE_CAP = 0.30;

    /** Wave budgets at D1 for one player, by {@link Room.Grade}. An extra wave repeats the last one. */
    private static final int[][] BUDGETS = {{6}, {7, 8}, {8, 9, 11}};
    static final double DEPTH_BUDGET = 0.10;
    /** Mobs a wave may bring, before the party factor. */
    static final int WAVE_HEADS = 8;
    /** Mobs alive in a room at once, summons and pieces included, for a party of up to three. */
    static final int ALIVE_CAP = 18;
    /** Added to {@link #ALIVE_CAP} for each member past the third, so a party of four still gets its full waves. */
    static final int ALIVE_CAP_PER_EXTRA_MEMBER = 2;
    /** Pick weights: the current zone, the one before it, anything earlier. */
    private static final int[] ZONE_WEIGHTS = {60, 30, 10};

    /** The floor's combat silver for one player at D1; grows by 15% a floor. */
    static final double FLOOR_COMBAT_SILVER = 66;
    /** A room's part of it, by {@link Room.Grade}. */
    private static final int[] GRADE_WEIGHTS = {4, 11, 18};
    /** The part of a room's silver its mobs drop; the rest lies in the middle when the room is cleared. */
    static final double MOB_SILVER_SHARE = 0.75;
    /**
     * What the mobs drop grows by this much of its D1 amount a floor, on top of the 15% prices grow by too:
     * as fast as the waves ({@link #DEPTH_BUDGET}), so deeper floors leave more to spend.
     */
    static final double MOB_SILVER_GROWTH = 0.10;
    /** Silver per threat point (before the depth factor) of a rewarded mob spawned outside a planned wave. */
    static final double LOOSE_SILVER_PER_THREAT = 0.5;

    private MobPlanner() {
    }

    // ---- factors ------------------------------------------------------------------------

    /** Mobs alive in a room of this entry at once. */
    static int aliveCap(DungeonRun run) {
        return ALIVE_CAP + ALIVE_CAP_PER_EXTRA_MEMBER * Math.max(0, run.partySize - 3);
    }

    static double partyCount(DungeonRun run) {
        return 1 + PARTY_COUNT * (run.partySize - 1);
    }

    /** Health of a mob over its base: depth × run × party. */
    static double healthFactor(DungeonRun run) {
        return (1 + DEPTH_HEALTH * (Math.max(run.depth, 1) - 1)) * (1 + RUN_HEALTH * (Math.max(run.run, 1) - 1))
                * (1 + PARTY_HEALTH * (run.partySize - 1));
    }

    /** Damage of a mob over its base: depth × run. */
    static double attackFactor(DungeonRun run) {
        return (1 + DEPTH_ATTACK * (Math.max(run.depth, 1) - 1)) * (1 + RUN_ATTACK * (Math.max(run.run, 1) - 1));
    }

    /** The chance that one picked mob is an elite. */
    static double eliteChance(int depth, int run) {
        int step = Math.clamp(run - 1, 0, 2);
        double chance = switch (Depth.zone(depth)) {
            case SHALLOW -> (depth <= 1 ? 0 : 0.03) + 0.05 * step;
            case MIDDLE -> 0.06 + 0.05 * step;
            case DEEP -> 0.10 + 0.05 * step;
            case ABYSS -> 0.15 + 0.05 * step;
        };
        return Math.min(chance, ELITE_CHANCE_CAP);
    }

    static int maxElites(int depth) {
        return Depth.zone(depth).ordinal() >= Depth.Zone.DEEP.ordinal() ? 2 : 1;
    }

    private static int supportLimit(int depth) {
        return Depth.zone(depth) == Depth.Zone.ABYSS ? 2 : 1;
    }

    // ---- waves --------------------------------------------------------------------------

    /** Plans every wave of the room and splits the room's silver over the planned mobs. */
    static MobFight plan(Random random, DungeonRun run, Room room, int extraWaves) {
        MobFight fight = new MobFight();
        int depth = Math.max(run.depth, 1);
        int[] budgets = BUDGETS[room.grade.ordinal()];
        int waves = budgets.length + Math.max(extraWaves, 0);
        double factor = (1 + DEPTH_BUDGET * (depth - 1)) * partyCount(run);
        int headCap = (int) Math.floor(WAVE_HEADS * partyCount(run));
        double carry = 0;
        for (int i = 0; i < waves; i++) {
            double exact = budgets[Math.min(i, budgets.length - 1)] * factor + carry;
            int budget = (int) Math.floor(exact);
            carry = exact - budget;
            fight.waves.add(planWave(random, run, room.grade, budget, headCap, i, i == waves - 1));
        }
        splitSilver(fight, run, room);
        fight.plannedParty = run.partySize;
        return fight;
    }

    /**
     * The party got smaller while the room was being fought: the waves not out yet lose mobs in proportion to
     * the party's head count factor, never below one each; their silver goes to the room's leftovers, so the
     * room still pays what it would have. Mobs already out stay.
     */
    static void rescale(MobFight fight, DungeonRun run) {
        if (run.partySize >= fight.plannedParty) {
            return;
        }
        double ratio = partyCount(run) / (1 + PARTY_COUNT * (fight.plannedParty - 1));
        fight.plannedParty = run.partySize;
        int first = fight.phase == MobFight.Phase.WARNING ? fight.index : fight.index + 1;
        for (int i = first; i < fight.waves.size(); i++) {
            List<MobFight.Planned> wave = fight.waves.get(i);
            int keep = Math.max(1, (int) Math.round(wave.size() * ratio));
            while (wave.size() > keep) {
                fight.pool += wave.removeLast().silver;
            }
        }
    }

    private static List<MobFight.Planned> planWave(Random random, DungeonRun run, Room.Grade grade, int budget,
                                                   int headCap, int index, boolean last) {
        int depth = Math.max(run.depth, 1);
        Depth.Zone zone = Depth.zone(depth);
        Wave wave = new Wave(random, depth, run.run, budget);

        if (grade == Room.Grade.HARD && last) {
            // The key mob goes in first, whether the budget covers it or not.
            List<MobKind> top = new ArrayList<>();
            for (MobKind kind : MobKind.values()) {
                if (kind.firstDepth <= depth && kind.zone() == zone) {
                    top.add(kind);
                }
            }
            top.sort(Comparator.comparingInt((MobKind kind) -> kind.threat).reversed());
            if (!top.isEmpty()) {
                wave.add(top.get(random.nextInt(Math.min(2, top.size()))));
            }
        }
        if (grade == Room.Grade.NORMAL && index == 1) {
            // The second wave of a normal room shows at least one mob of the current zone.
            List<MobKind> current = candidates(wave, grade, headCap);
            current.removeIf(kind -> kind.zone() != zone);
            if (!current.isEmpty()) {
                wave.add(current.get(random.nextInt(current.size())));
            }
        }
        while (true) {
            List<MobKind> open = candidates(wave, grade, headCap);
            MobKind kind = pick(random, open, zone);
            if (kind == null) {
                break;
            }
            wave.add(kind);
        }
        // A wave of nothing but ranged mobs gets a melee mob in place of its last pick (a lone mob, which
        // may be the key mob, stays and the melee mob joins it).
        if (!wave.mobs.isEmpty() && wave.mobs.stream().allMatch(mob -> mob.kind.role == MobKind.Role.RANGED)) {
            if (wave.mobs.size() > 1) {
                wave.mobs.removeLast();
            }
            wave.mobs.add(new MobFight.Planned(MobKind.HUNGRY_CORPSE, false));
        }
        return wave.mobs;
    }

    /** A wave while it is being filled. */
    private static final class Wave {
        final Random random;
        final int depth;
        final int run;
        final List<MobFight.Planned> mobs = new ArrayList<>();
        double remaining;
        int heads;
        int support;
        int rams;
        int elites;

        Wave(Random random, int depth, int run, int budget) {
            this.random = random;
            this.depth = depth;
            this.run = run;
            this.remaining = budget;
        }

        /** Adds the kind, as an elite if the roll says so and the budget still covers the dearer price. */
        void add(MobKind kind) {
            boolean elite = kind.canBeElite() && elites < maxElites(depth)
                    && random.nextDouble() < eliteChance(depth, run) && kind.threat * ELITE_COST <= remaining;
            remaining -= elite ? kind.threat * ELITE_COST : kind.threat;
            heads += kind.heads();
            if (kind.role == MobKind.Role.SUPPORT) {
                support++;
            }
            if (kind.type == org.bukkit.entity.Ravager.class) {
                rams++;
            }
            if (elite) {
                elites++;
            }
            mobs.add(new MobFight.Planned(kind, elite));
        }
    }

    /** The kinds the wave can still take: open at this depth, affordable, within the role and head limits. */
    private static List<MobKind> candidates(Wave wave, Room.Grade grade, int headCap) {
        List<MobKind> open = new ArrayList<>();
        for (MobKind kind : MobKind.values()) {
            if (kind.firstDepth > wave.depth || kind.role == MobKind.Role.KEY || kind.threat > wave.remaining
                    || wave.heads + kind.heads() > headCap) {
                continue;
            }
            if (kind.role == MobKind.Role.SUPPORT
                    && (grade == Room.Grade.EASY || wave.support >= supportLimit(wave.depth))) {
                continue;
            }
            // The ravager is too big for anything but a hard room, and one is enough.
            if (kind.type == org.bukkit.entity.Ravager.class && (grade != Room.Grade.HARD || wave.rams >= 1)) {
                continue;
            }
            open.add(kind);
        }
        return open;
    }

    /** One kind by zone weight (60 / 30 / 10 over the zones that have a candidate), equal within a zone. */
    private static @Nullable MobKind pick(Random random, List<MobKind> open, Depth.Zone zone) {
        if (open.isEmpty()) {
            return null;
        }
        List<List<MobKind>> buckets = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (MobKind kind : open) {
            buckets.get(Math.clamp(zone.ordinal() - kind.zone().ordinal(), 0, 2)).add(kind);
        }
        int total = 0;
        for (int i = 0; i < buckets.size(); i++) {
            total += buckets.get(i).isEmpty() ? 0 : ZONE_WEIGHTS[i];
        }
        int roll = random.nextInt(total);
        for (int i = 0; i < buckets.size(); i++) {
            List<MobKind> bucket = buckets.get(i);
            if (bucket.isEmpty()) {
                continue;
            }
            if (roll < ZONE_WEIGHTS[i]) {
                return bucket.get(random.nextInt(bucket.size()));
            }
            roll -= ZONE_WEIGHTS[i];
        }
        return open.getFirst();
    }

    /** A single-bodied melee or ranged kind of this depth, by the same zone weights: a guard, a summon. */
    static MobKind ordinary(Random random, int depth) {
        List<MobKind> open = new ArrayList<>();
        for (MobKind kind : MobKind.values()) {
            if (kind.firstDepth <= depth && kind.heads() == 1 && kind.type != org.bukkit.entity.Ravager.class
                    && (kind.role == MobKind.Role.MELEE || kind.role == MobKind.Role.RANGED)) {
                open.add(kind);
            }
        }
        MobKind kind = pick(random, open, Depth.zone(depth));
        return kind == null ? MobKind.HUNGRY_CORPSE : kind;
    }

    // ---- silver -------------------------------------------------------------------------

    /** The room's silver for one player, before the mobs' own growth: its grade's part of the floor's combat share. */
    static int roomSilver(DungeonRun run, Room room) {
        int weights = 0;
        for (Room other : run.rooms) {
            if (other.type == RoomType.COMBAT) {
                weights += GRADE_WEIGHTS[other.grade.ordinal()];
            }
        }
        int weight = GRADE_WEIGHTS[room.grade.ordinal()];
        if (weights <= 0) {
            weights = weight;
        }
        return (int) Math.round(FLOOR_COMBAT_SILVER * Depth.scale(run.depth) * weight / weights);
    }

    /** The factor on the mobs' part of a room's silver at a depth, over the price factor: 1 at D1. */
    static double mobSilverGrowth(int depth) {
        return 1 + MOB_SILVER_GROWTH * (Math.max(depth, 1) - 1);
    }

    /** Gives every planned mob its part of the room's mob silver by threat; what rounding leaves goes to the pool. */
    private static void splitSilver(MobFight fight, DungeonRun run, Room room) {
        int total = roomSilver(run, room);
        fight.clearSilver = total - (int) Math.round(total * MOB_SILVER_SHARE);
        int mobPart = (int) Math.round(total * MOB_SILVER_SHARE * mobSilverGrowth(run.depth));
        int weights = 0;
        for (List<MobFight.Planned> wave : fight.waves) {
            for (MobFight.Planned mob : wave) {
                weights += mob.silverWeight();
            }
        }
        int given = 0;
        if (weights > 0) {
            for (List<MobFight.Planned> wave : fight.waves) {
                for (MobFight.Planned mob : wave) {
                    mob.silver = mobPart * mob.silverWeight() / weights;
                    given += mob.silver;
                }
            }
        }
        fight.pool = mobPart - given;
    }

    /** Silver of a rewarded mob that is not part of a planned wave. */
    static int looseSilver(MobKind kind, int depth) {
        return Math.max(1, (int) Math.round(kind.threat * LOOSE_SILVER_PER_THREAT * Depth.scale(depth)));
    }
}
