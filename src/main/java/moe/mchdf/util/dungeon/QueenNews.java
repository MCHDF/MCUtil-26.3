package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.QueenActs;
import moe.mchdf.util.mod.QueenActs.Act;
import moe.mchdf.util.mod.Wire;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the mods are told of the fight of the Queen of the Void ({@link BossVoidQueen}) besides her bar and her entrance:
 * which act she is in, and everything in it that they cannot know by themselves (docs/queen.md in the mod's repository).
 * Times are seconds of the fight.
 *
 * <p>Something that goes on for a while is kept until it is over, so whoever comes in later hears of it too: everybody is
 * told what they have not heard yet, whether it is news to the others or not.
 */
final class QueenNews {

    /** So many seconds one still sees something of a box that has opened, a star that has landed and a blow on her heart. */
    static final double SPLINTERS_FLY = 1.7;
    static final double STAR_BURNS = 1.25;
    static final double HEART_FLINCHES = .3;
    /** The clock may be wrong by so many seconds before the mods are told what it really says. */
    private static final double MOST_WRONG = .05;
    /** They are told it every so many seconds anyway, because the message that an act begins may have come late. */
    private static final double CLOCK_EVERY = .5;
    private static final Heard NOTHING = new Heard(0, 0);
    /** What there is to tell of a crystal of her crown; the first number of both is its hour. */
    private static final Set<String> OF_CRYSTALS = Set.of("drop", "back");

    /** An act, how many there have been with it, when it began, and what there is to say of it. */
    private record Going(Act act, int count, double since, List<Double> n) {
        Wire.BossAct message(double now) {
            return new Wire.BossAct(QueenActs.ID, act.name(), count, now - since, n);
        }
    }

    /** How many acts and other things a player has heard of. */
    private record Heard(int acts, int things) {
    }

    private record Fx(int number, String act, double at, double until, List<Double> n, int who) {
        Fx until(double t) {
            return new Fx(number, act, at, t, n, who);
        }
    }

    private @Nullable Going act;
    /** The act before it, if its clock was found to be wrong only as it ended: what is left of it in the air goes by that. */
    private @Nullable Going before;
    /** How much time has been lost since the mods last heard what the clock says, whether that is too much, and how often it was. */
    private double lost;
    private boolean wrong;
    private int corrections;

    private final List<Fx> going = new ArrayList<>();
    private int number;
    private final Map<UUID, Heard> heard = new HashMap<>();

    /** An act has begun. */
    void begins(Act next, double at, double... n) {
        before = wrong ? act : null;
        act = new Going(next, act == null ? 1 : act.count + 1, at, list(n));
        lost = 0;
    }

    /** The fight has stood still for so long, or not at all, while the clocks of the mods ran on. */
    void lost(double seconds) {
        lost += seconds;
        wrong = lost > MOST_WRONG;
        if (wrong) {
            lost = 0;
            corrections++;
        }
    }

    /** Something has happened at that second, and goes on until then. {@code who} it is about, or null. */
    void happens(String what, double at, double until, @Nullable Player who, double... n) {
        going.add(new Fx(++number, what, at, until, list(n), who == null ? -1 : who.getEntityId()));
    }

    /** What goes on under this name is over then, and not when it seemed at first. */
    void lasts(String what, double until) {
        going.replaceAll(fx -> fx.act.equals(what) ? fx.until(until) : fx);
    }

    /** The same for what has been told of this crystal. */
    void lasts(int hour, double until) {
        going.replaceAll(fx -> OF_CRYSTALS.contains(fx.act) && fx.n.getFirst() == hour ? fx.until(until) : fx);
    }

    /** Forgets what is over by now. Everybody has to have been told of it. */
    void forget(double now) {
        going.removeIf(fx -> fx.until <= now);
    }

    /** Tells the player what they do not know yet; {@code fresh} if their mod knows nothing of the fight. */
    void tell(Player player, boolean fresh, double now) {
        if (act == null) {
            return;
        }
        Heard last = fresh ? NOTHING : heard.getOrDefault(player.getUniqueId(), NOTHING);
        if (before != null && last.acts == before.count) {
            ModLink.send(player, before.message(now));
        }
        ModLink.state(player, act.message(now), List.of(act.count, corrections));
        int clock = (int) ((now - act.since) / CLOCK_EVERY);
        if (clock > 0) {
            ModLink.state(player, new Wire.BossFx(QueenActs.ID, "clock", now - act.since, List.of(), -1), List.of(act.count, clock));
        }
        for (Fx fx : going) {
            if (fx.number > last.things) {
                ModLink.send(player, new Wire.BossFx(QueenActs.ID, fx.act, now - fx.at, fx.n, fx.who));
            }
        }
        heard.put(player.getUniqueId(), new Heard(act.count, number));
    }

    private static List<Double> list(double... n) {
        return Arrays.stream(n).boxed().toList();
    }
}
