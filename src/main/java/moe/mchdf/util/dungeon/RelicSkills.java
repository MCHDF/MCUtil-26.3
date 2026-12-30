package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The relics of players who have the MCUtil mod. Their client sends {@link Wire.RelicUse} instead of the swap-hands
 * key, and each relic's {@link RelicSkill} answers. Players without the mod use {@link RelicUse}.
 */
final class RelicSkills {

    /** Messages one player may send about a relic in one tick. */
    private static final int MESSAGES = 6;
    /** Numbers in one message; the longest is a stroke of the brush. */
    private static final int NUMBERS = 128;

    final DungeonApi api;
    final TreasureModule module;
    final RelicHold hold;
    private final Map<UUID, RelicSkill> worn = new HashMap<>();
    private final List<RelicCast> casts = new ArrayList<>();
    private final BukkitTask task;
    private int lastCast;

    RelicSkills(DungeonApi api, TreasureModule module, RelicHold hold) {
        this.api = api;
        this.module = module;
        this.hold = hold;
        ModLink.on(Wire.RelicUse.class, this::receive);
        task = Bukkit.getScheduler().runTaskTimer(api.plugin(), this::tick, 1, 1);
    }

    private RelicSkill create(RelicType type, Player player, DungeonRun run) {
        return switch (type) {
            case CHARGE_HORN -> new RelicChargeHorn(this, player, run);
            case GUST_ROD -> new RelicGustRod(this, player, run);
            case ECHO_SHARD -> new RelicEchoShard(this, player, run);
            case THORN_SHELL -> new RelicThornShell(this, player, run);
            case BLOOD_TEAR -> new RelicBloodTear(this, player, run);
            case GREED_IDOL -> new RelicGreedIdol(this, player, run);
            case STOPPED_CLOCK -> new RelicStoppedClock(this, player, run);
            case LIGHTNING_ROD -> new RelicLightningRod(this, player, run);
            case CHAIN_HOOK -> new RelicChainHook(this, player, run);
            case TUMBLING_WEIGHT -> new RelicTumblingWeight(this, player, run);
            case BLOOD_BRUSH -> new RelicBloodBrush(this, player, run);
            case REWIND_GLASS -> new RelicRewindGlass(this, player, run);
            case PUPPET_STRING -> new RelicPuppetString(this, player, run);
            case BEATING_HEART -> new RelicBeatingHeart(this, player, run);
            case TORN_MAP -> new RelicTornMap(this, player, run);
            case BLACK_STAR -> new RelicBlackStar(this, player, run);
        };
    }

    /** The skill of the relic the player wears now, or null: no relic, no mod, down, between floors. */
    @Nullable RelicSkill skill(Player player) {
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        boolean playing = run != null && state != null && state.admitted && !state.down && !run.busy && ModLink.has(player);
        RelicType type = playing ? RelicUse.held(player) : null;
        RelicSkill skill = worn.get(player.getUniqueId());
        if (skill != null && (skill.type != type || skill.run != run)) {
            worn.remove(player.getUniqueId());
            skill.stop();
            skill = null;
        }
        if (skill == null && type != null) {
            skill = create(type, player, run);
            worn.put(player.getUniqueId(), skill);
        }
        return skill;
    }

    RelicCast cast(RelicSkill skill) {
        return new RelicCast(this, ++lastCast, skill.player, skill.run, skill.type);
    }

    /** From now on the cast is called every tick, until nothing of it is left. */
    void goOn(RelicCast cast) {
        if (!casts.contains(cast)) {
            casts.add(cast);
        }
    }

    private void receive(Player player, Wire.RelicUse use) {
        RelicSkill skill = skill(player);
        double[] n = numbers(use.n());
        if (skill == null || n == null || use.act() == null || !skill.type.id.equals(use.relic())
                || !skill.admits(RelicCast.now(), MESSAGES)) {
            return;
        }
        skill.act(use.act(), n, use.target());
    }

    /** The numbers of a message, none for null; null when one of them is not a sensible number. */
    private static double @Nullable [] numbers(@Nullable List<Double> n) {
        if (n == null) {
            return new double[0];
        }
        if (n.size() > NUMBERS) {
            return null;
        }
        double[] numbers = new double[n.size()];
        for (int i = 0; i < numbers.length; i++) {
            Double number = n.get(i);
            if (number == null || !Double.isFinite(number)) {
                return null;
            }
            numbers[i] = number;
        }
        return numbers;
    }

    private void tick() {
        int now = RelicCast.now();
        for (Player player : Bukkit.getOnlinePlayers()) {
            RelicSkill skill = ModLink.has(player) ? skill(player) : null;
            if (skill != null) {
                skill.tick(now);
            }
        }
        for (RelicCast cast : List.copyOf(casts)) {
            boolean goesOn = false;
            try {
                goesOn = cast.tick();
            } catch (RuntimeException e) {
                api.plugin().getLogger().log(Level.WARNING, "A relic's effect failed", e);
                cast.end();
            }
            if (!goesOn) {
                casts.remove(cast);
            }
        }
        hold.tick(now);
    }

    // ---- what the module passes on ------------------------------------------------------

    void onHit(DungeonModule.Hit hit) {
        RelicSkill skill = worn.get(hit.attacker.getUniqueId());
        if (skill != null) {
            skill.onHit(hit);
        }
    }

    void afterHit(DungeonModule.Hit hit) {
        RelicSkill skill = worn.get(hit.attacker.getUniqueId());
        if (skill != null) {
            skill.afterHit(hit);
        }
    }

    void onHurt(DungeonModule.Hurt hurt) {
        RelicSkill skill = worn.get(hurt.victim.getUniqueId());
        if (skill != null) {
            skill.onHurt(hurt);
        }
    }

    void onFight(List<Player> players) {
        for (Player player : players) {
            RelicSkill skill = worn.get(player.getUniqueId());
            if (skill != null) {
                skill.onFight();
            }
        }
    }

    /**
     * A weapon hit on a mob that a 멈춘 시계 has stopped: kept until time goes on, when it is dealt with all the
     * others. Only for hits of players with the mod, who see the cut it leaves; false when the hit lands now.
     */
    boolean keepHit(Player attacker, LivingEntity mob, double damage) {
        if (!ModLink.has(attacker) || !hold.isStopped(mob)) {
            return false;
        }
        for (RelicSkill skill : worn.values()) {
            if (skill instanceof RelicStoppedClock clock && skill.run == api.run(attacker) && clock.keep(attacker, mob, damage)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the entity is a mob some player steers with 꼭두각시 실: nothing hurts it meanwhile. */
    boolean isPuppet(Entity entity) {
        for (RelicSkill skill : worn.values()) {
            if (skill instanceof RelicPuppetString string && string.steers(entity)) {
                return true;
            }
        }
        return false;
    }

    /** The player has left the entry. */
    void leave(Player player) {
        RelicSkill skill = worn.remove(player.getUniqueId());
        if (skill != null) {
            skill.stop();
        }
    }

    void shutdown() {
        task.cancel();
        for (RelicSkill skill : List.copyOf(worn.values())) {
            skill.stop();
        }
        worn.clear();
        casts.clear();
    }
}
