package moe.mchdf.util.dungeon;

import moe.mchdf.util.dungeon.QueenBlows.Blow;
import moe.mchdf.util.dungeon.QueenBlows.Flying;
import moe.mchdf.util.dungeon.QueenCrown.Standing;
import moe.mchdf.util.dungeon.QueenStage.Kind;
import moe.mchdf.util.dungeon.QueenStage.Spot;
import moe.mchdf.util.dungeon.QueenStage.Thing;
import moe.mchdf.util.mod.QueenActs;
import moe.mchdf.util.mod.QueenActs.Act;
import moe.mchdf.util.mod.QueenActs.Beside;
import moe.mchdf.util.mod.QueenActs.Star;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/**
 * 공허의 여왕 waits on the last floor of a run, from the third run on. The MCUtil mod draws all of her fight, and the
 * rules are here; what both sides have to agree on is in {@link QueenActs}, what they say to each other in docs/queen.md
 * of the mod's repository. She has no patterns: one act follows the other by the clock.
 *
 * <p>This class is the script: which act comes next, what happens in it, and what hurts her. {@link QueenBlows} finds who
 * is hit, {@link QueenCrown} knows where her crystals are and {@link QueenSwing} what a weapon meets, all three by sums
 * alone. {@link QueenStage} has the bodies and blocks in the world, and {@link QueenNews} tells the mods.
 *
 * <p>Nothing in this fight shows or sounds by itself: no titles, particles, sounds or displays.
 */
final class BossVoidQueen extends BossFight {

    private static final List<Act> ROUND = List.of(Act.BELLS, Act.RING, Act.FOLD, Act.GAZE);
    private static final List<Act> AWAKE_ROUND = List.of(Act.STAR, Act.PETALS, Act.RAIN, Act.HORIZON, Act.HANDS);

    /** One step of the fight takes in at most so many seconds, however long the server stood still. */
    private static final double LONGEST_STEP = .25;
    /** Nobody is taken to see the fight later than this. */
    private static final double SLOWEST = .3;
    /**
     * When the server has stood still, the mods have gone on showing what then comes once more. Nobody is hurt by it until
     * so many seconds after, for they have got out of its way already, and first have to see that it comes again.
     */
    private static final double QUIET = .5;
    /** The awakened phase begins so long after {@link Act#AWAKEN} has. */
    private static final double WHITE = 1.37;
    /** So many crystals have to fly back to her until her dress breaks. */
    private static final int CRYSTALS = 3;
    /** The shares of her health that a crystal and a petal take. */
    private static final double CRYSTAL_TAKES = .02;
    private static final double CRYSTAL_TAKES_AWAKE = .012;
    private static final double PETAL_TAKES = .011;
    /**
     * What a weapon does to her open heart, twice. By the dungeon's own rolls, a fighter of the third run has a weapon of
     * tier 4 to 6 and some 40 power-ups on its last floor, and deals 85 damage a second on D9 and 160 on D15. Doubled,
     * that is a quarter to a fifth of the health she has for one in the 6.4 seconds of {@link Act#HEART}.
     */
    private static final double HEART_TAKES = 2;
    /** How far from the middle of her heart a blow is shown. */
    private static final double HEART_SIDE = .5;
    /** So long after {@link Act#STAR} has begun her crystals leave the crown for the rim of the floor. */
    private static final double STAR_FROM = .1;
    /** A wall of the box stands once it has folded up so far; a crack can be struck from here on. */
    private static final double WALL_STANDS = .4;
    private static final double CRACK_OPEN = .2;
    /** From the middle of the box to the place where its crack is struck from outside. */
    private static final double CRACK_AHEAD = 1.75;
    /** Whoever is outside when she bursts flies away from the middle, so fast along the floor and upwards. */
    private static final double THROWN = .5;
    private static final double THROWN_UP = .3;

    /** Something that happens at a certain second of the fight. */
    private record Cue(double at, Runnable what) {
    }

    /** The middle of the box that has folded up round somebody. */
    private record Box(double x, double z) {
        boolean holds(double atX, double atZ) {
            return Math.abs(atX - x) < QueenActs.BOX_INSIDE && Math.abs(atZ - z) < QueenActs.BOX_INSIDE;
        }
    }

    private QueenStage stage;
    private final QueenNews news = new QueenNews();
    private final QueenBlows blows = new QueenBlows(this::herZ);
    private final QueenCrown crown = new QueenCrown();

    /** The second of the fight, and the clock when that was looked at. */
    private double now;
    private long looked;
    /** Whoever sees no more of the fight than this second is not hurt by it; see {@link #QUIET}. */
    private double quiet = -1;
    /** The act that is going on, and when it began. All of the entrance passes like its last act. */
    private Act act = Act.GREET;
    private double since = QueenActs.ENTRANCE - Act.GREET.seconds;
    /** The last act that was one of a round, for the one that comes after it. */
    private Act last = Act.GREET;
    private final PriorityQueue<Cue> cues = new PriorityQueue<>(Comparator.comparingDouble(Cue::at));
    /** How many crystals have flown back since her dress last broke. */
    private int back;
    private @Nullable Box box;
    /** When each fighter last struck her heart: several blows of one moment are shown as one. */
    private final Map<UUID, Double> struck = new HashMap<>();

    /** Where she was in the last hundredths of a second: at {@code walked} and in the 127 before it. */
    private static final double GRID = .01;
    private final double[] path = new double[128];
    private int walked;

    BossVoidQueen(Spec spec) {
        super(spec);
        path[0] = QueenActs.HOME_Z;
    }

    @Override
    Mob spawnBody(Location at) {
        stage = new QueenStage(this, QueenActs.Room.of(room.origin.getBlockX(), room.origin.getBlockY(), room.origin.getBlockZ(),
                Room.SIZE, toward.dx, toward.dz));
        looked = System.nanoTime();
        return stage.body();
    }

    /** She has none. The first thing in the script are the pillars, while she still comes in. */
    @Override
    void patterns() {
        at(QueenActs.PILLARS_FROM, stage::raisePillars);
    }

    // ---- the clock ----------------------------------------------------------------------

    @Override
    void tick() {
        if (state == State.DONE) {
            return;
        }
        if (!body.isValid()) {
            // Gone through a command: the fight still has to end.
            finish(center());
            return;
        }
        long clock = System.nanoTime();
        double passed = (clock - looked) / 1e9;
        looked = clock;
        double step = Math.min(passed, LONGEST_STEP);
        if (passed > step) {
            quiet = Math.max(quiet, now + passed + QUIET);
        }
        news.forget(now);
        news.lost(passed - step);
        play(now + step);
        age = (int) Math.round(now * 20);
        if (state != State.DONE) {
            judge();
        }
        if (state != State.DONE) {
            show();
            updateBar();
        }
    }

    /** Lets everything happen that is due by then, each thing at its own second. */
    private void play(double until) {
        while (state != State.DONE) {
            double end = since + act.seconds;
            Cue cue = cues.peek();
            boolean due = cue != null && cue.at <= Math.min(until, end);
            goOn(due ? cue.at : Math.min(until, end));
            if (due) {
                cues.remove().what.run();
            } else if (end > until) {
                return;
            } else if (act == Act.SLEEP) {
                finish(center());
            } else {
                begin(next());
            }
        }
    }

    private void goOn(double to) {
        now = Math.max(now, to);
        while ((walked + 1) * GRID <= now) {
            double z = path[walked % path.length];
            walked++;
            path[walked % path.length] = QueenActs.walk(act, (walked - .5) * GRID - since, z, GRID);
        }
    }

    /** How far from the back of her room she was at that second, which must not be long ago. */
    private double herZ(double t) {
        int step = Math.clamp(Math.round(t / GRID), Math.max(0, walked - path.length + 1), walked);
        return path[step % path.length];
    }

    private void at(double second, Runnable what) {
        cues.add(new Cue(second, what));
    }

    /** Up to which second the player has seen the fight by now, and by when what they do counts. */
    private double seen(Player player) {
        return now - Math.min(SLOWEST, player.getPing() / 1000.0);
    }

    // ---- the acts -----------------------------------------------------------------------

    private Act next() {
        if (!act.awake()) {
            if (spent()) {
                return Act.AWAKEN;
            }
            if (back >= CRYSTALS && act != Act.HEART) {
                return Act.HEART;
            }
        }
        // The box comes with the second phase, her gaze with the third.
        List<Act> round = act.awake() ? AWAKE_ROUND : ROUND.subList(0, Math.min(phase + 1, ROUND.size()));
        return round.get((round.indexOf(last) + 1) % round.size());
    }

    /** Whether she has lost all that she can lose before she awakens. */
    private boolean spent() {
        return health <= maxHealth * (BossZone.AWAKENED_BOUND + 1e-9);
    }

    private void begin(Act next) {
        act = next;
        since = now;
        if (ROUND.contains(next) || AWAKE_ROUND.contains(next)) {
            last = next;
        }
        state = switch (next) {
            case AWAKEN -> State.PHASE_CHANGE;
            case SLEEP -> State.DYING;
            default -> State.IDLE;
        };
        if (state != State.IDLE) {
            // Whatever is still on its way hurts nobody any more, neither the fighters nor her.
            cues.clear();
            blows.clear();
            crown.recall(now);
            news.lasts("drop", now);
        }
        boolean rings = next == Act.BELLS && phase >= 4;
        if (next == Act.BELLS) {
            news.begins(next, now, rings ? 1 : 0);
        } else {
            news.begins(next, now);
        }
        blows.begin(next, rings, since);
        switch (next) {
            case BELLS -> bells();
            case FOLD -> at(since + QueenActs.BOX_AT, this::fold);
            case HEART -> back = 0;
            case AWAKEN -> at(since + WHITE, () -> phase = phases);
            case STAR -> at(since + STAR_FROM, this::plant);
            case RAIN -> rain();
            case HANDS -> beside();
            default -> {
            }
        }
    }

    private void bells() {
        for (int i = 0; i < QueenActs.HOURS; i++) {
            int hour = i;
            boolean aimed = hour == QueenActs.HOURS - 1;
            at(since + QueenActs.bellAt(hour), () -> {
                if (aimed) {
                    dropAt(hour, 0, 0, QueenActs.BELL_LEAST_Z, QueenActs.bellFalls(hour), QueenActs.bellStays(hour));
                } else {
                    drop(hour, QueenActs.hourX(hour), QueenActs.hourZ(hour), QueenActs.bellFalls(hour), QueenActs.bellStays(hour));
                }
            });
        }
    }

    private void beside() {
        for (Beside one : QueenActs.BESIDE) {
            at(since + one.at(), () -> dropAt(one.crystal(), one.x(), one.z(), QueenActs.BESIDE_LEAST_Z,
                    QueenActs.BESIDE_FALLS, QueenActs.BESIDE_STAYS));
        }
    }

    private void rain() {
        for (Star star : QueenActs.STARS) {
            if (star.crystal() >= 0) {
                at(since + star.from(), () -> drop(star.crystal(), star.x(), star.z(), QueenActs.STAR_FALLS, QueenActs.STAYS));
            } else if (star.aimed()) {
                at(since + star.from(), () -> aim(star));
            }
        }
    }

    /** The crystals of her crown go and stand round the star, and are left there when it is over. */
    private void plant() {
        double turn = QueenActs.starTurn(QueenActs.STAR_ENDS);
        for (int hour = 0; hour < QueenActs.HOURS; hour++) {
            if (crown.holds(hour, now)) {
                crown.falls(hour, QueenActs.rimX(hour, turn), QueenActs.rimZ(hour, turn), since + QueenActs.STAR_ENDS,
                        QueenActs.plantStays(hour));
            } else {
                // Whoever comes in later has to hear why it is not on the rim.
                news.lasts(hour, offRim(hour));
            }
        }
    }

    /** By then a crystal that has stood round the star is gone from the rim. */
    private double offRim(int hour) {
        return since + QueenActs.STAR_ENDS + QueenActs.plantStays(hour) + QueenActs.CRUMBLES;
    }

    /** A crystal that is meant for somebody comes down so far beside them. */
    private void dropAt(int hour, double besideX, double besideZ, double leastZ, double falls, double stays) {
        Player target = randomTarget();
        if (target != null) {
            Location at = target.getLocation();
            drop(hour, QueenActs.aimX(stage.x(at) + besideX), QueenActs.aimZ(stage.z(at) + besideZ, leastZ), falls, stays);
        }
    }

    /** A crystal sets out, if it is in her crown. */
    private void drop(int hour, double x, double z, double falls, double stays) {
        if (!crown.holds(hour, now)) {
            return;
        }
        crown.falls(hour, x, z, now + falls, stays);
        blows.falls(act, now + falls, x, z, QueenActs.CRYSTAL_REACH);
        Location at = stage.world(x, 0, z);
        news.happens("drop", now, crown.home(hour), null, hour, at.getX(), at.getZ(), falls, stays);
    }

    private void aim(Star star) {
        Player target = randomTarget();
        if (target == null) {
            return;
        }
        double x = QueenActs.starAim(stage.x(target.getLocation()));
        double z = QueenActs.starAim(stage.z(target.getLocation()));
        double lands = now + QueenActs.STAR_FALLS;
        blows.falls(act, lands, x, z, QueenActs.STAR_REACH);
        Location at = stage.world(x, 0, z);
        news.happens("star", now, lands + QueenNews.STAR_BURNS, null, star.slot(), at.getX(), at.getZ());
    }

    // ---- the box ------------------------------------------------------------------------

    private void fold() {
        Player target = randomTarget();
        if (target == null) {
            return;
        }
        Box around = new Box(QueenActs.boxX(stage.x(target.getLocation())), QueenActs.boxZ(stage.z(target.getLocation())));
        box = around;
        Location middle = stage.world(around.x, 0, around.z);
        news.happens("box", now, since + act.seconds, target, middle.getX(), middle.getZ());
        for (int side = 0; side < 4; side++) {
            int wall = side;
            double up = QueenActs.BOX_AT;
            while (QueenActs.boxWall(wall, up) < WALL_STANDS) {
                up += GRID;
            }
            at(since + up, () -> stage.raiseBox(around.x, around.z, wall));
        }
        double end = since + QueenActs.BOX_CRUSHES;
        // Whoever is still in it has struck the crack in time if they did before they saw it crush them. But nothing of an
        // act happens after its end, and then the box would stand for ever.
        at(end, () -> at(Math.min(since + act.seconds,
                end + inside().stream().mapToDouble(player -> now - seen(player)).max().orElse(0)), this::crush));
    }

    private List<Player> inside() {
        return box == null ? List.of()
                : targets().stream().filter(player -> box.holds(stage.x(player.getLocation()), stage.z(player.getLocation()))).toList();
    }

    private void crush() {
        if (box == null) {
            return;
        }
        List<Player> inside = inside();
        inside.forEach(player -> hurt(player, QueenBlows.factor(Act.FOLD)));
        if (state != State.DONE) {
            unfold(null, !inside.isEmpty());
        }
    }

    /** The box is gone: somebody has struck its crack, or it has crushed whoever was in it. */
    private void unfold(@Nullable Player by, boolean crushed) {
        Location middle = stage.world(box.x, 0, box.z);
        box = null;
        stage.openBox();
        news.lasts("box", now + QueenNews.SPLINTERS_FLY);
        news.happens("open", now, now + QueenNews.SPLINTERS_FLY, by, middle.getX(), middle.getZ(), crushed ? 1 : 0);
    }

    private boolean cracked(double t) {
        return box != null && QueenActs.boxCrack(t - since) > CRACK_OPEN;
    }

    // ---- who is hit ---------------------------------------------------------------------

    private void judge() {
        Set<UUID> here = new HashSet<>();
        for (Player player : targets()) {
            if (seen(player) <= quiet) {
                continue;
            }
            here.add(player.getUniqueId());
            Location at = player.getLocation();
            blows.look(player.getUniqueId(), seen(player), stage.x(at), at.getY() - floorY(), stage.z(at), new QueenBlows.Fighter() {
                @Override
                public boolean open() {
                    // Not in the grace after a hit, nor while something of the dungeon keeps them from harm.
                    return player.getNoDamageTicks() <= player.getMaximumNoDamageTicks() / 2
                            && Bukkit.getCurrentTick() >= api.state(player).invulnerableUntil;
                }

                @Override
                public void hit(Blow blow) {
                    strike(player, blow);
                }
            });
        }
        blows.only(here);
        blows.forget(now - SLOWEST - LONGEST_STEP);
    }

    private void strike(Player player, Blow blow) {
        hurt(player, blow.factor());
        if (blow.petal != null) {
            end(blow, player, false);
        }
        if (blow.act == Act.HORIZON && valid(player)) {
            knock(player, stage.world(QueenActs.MIDDLE, 0, QueenActs.MIDDLE), THROWN, THROWN_UP);
        }
    }

    /** A petal does not fly on, because somebody struck it back or because it hit them. */
    private void end(Blow petal, Player who, boolean struckBack) {
        blows.end(petal);
        news.happens("petal", now, Math.max(petal.to, now + QueenActs.PETAL_BACK), who, petal.petal.id(), struckBack ? 1 : 0);
    }

    // ---- what hurts her -----------------------------------------------------------------

    /** What of a swing meets nothing that a client knows: the crack from inside, or the nearest petal, or the nearest crystal. */
    @Override
    void onSwing(Player player) {
        if (state != State.IDLE) {
            return;
        }
        QueenSwing swing = stage.swing(player);
        double seen = seen(player);
        if (cracked(seen)) {
            boolean inside = box.holds(swing.x(), swing.z());
            if (inside ? swing.towardsHer() : swing.meetsCrystal(box.x, box.z - CRACK_AHEAD)) {
                unfold(player, false);
                updateBar();
            }
            if (inside || box == null) {
                return;
            }
        }
        Flying petal = blows.calm(seen).stream().filter(one -> swing.meetsPetal(one.x(), one.z()))
                .min(Comparator.comparingDouble(one -> swing.gap(one.x(), one.z()))).orElse(null);
        if (petal != null) {
            strikeBack(player, petal.blow());
            updateBar();
            return;
        }
        Standing crystal = crown.standing(seen).stream().filter(one -> swing.meetsCrystal(one.x(), one.z()))
                .min(Comparator.comparingDouble(one -> swing.gap(one.x(), one.z()))).orElse(null);
        if (crystal != null) {
            strikeBack(player, crystal.hour());
            updateBar();
        }
    }

    /** An arrow, a trident or the cannon has found one of the bodies of {@link QueenStage}. */
    @Override
    void onSummonDamaged(LivingEntity summon, @Nullable Player attacker, EntityDamageEvent event) {
        Thing thing = stage.thing(summon);
        if (thing == null || attacker == null || state != State.IDLE || api.pluginDamage()
                || !(event instanceof EntityDamageByEntityEvent by) || !(by.getDamager() instanceof Projectile shot)) {
            return;
        }
        switch (thing.kind()) {
            case CRYSTAL -> crown.standing(now).stream().filter(one -> one.hour() == thing.id()).findFirst()
                    .ifPresent(one -> strikeBack(attacker, one.hour()));
            case PETAL -> blows.calm(now).stream().map(Flying::blow).filter(one -> one.petal.id() == thing.id()).findFirst()
                    .ifPresent(one -> strikeBack(attacker, one));
            case CRACK -> {
                if (cracked(now)) {
                    unfold(attacker, false);
                }
            }
        }
        if (!shot.getPersistentDataContainer().has(DungeonKeys.RESONANCE)) {
            Projectiles.spend(shot);
        }
        updateBar();
    }

    /** A crystal in the floor flies back to her. */
    private void strikeBack(Player by, int hour) {
        crown.back(hour, now);
        news.lasts(hour, now);
        double home = crown.home(hour);
        news.happens("back", now, act == Act.STAR ? Math.max(home, offRim(hour)) : home, by, hour);
        at(now + QueenActs.BACK, () -> {
            if (!act.awake()) {
                back++;
            }
            wound(by, act.awake() ? CRYSTAL_TAKES_AWAKE : CRYSTAL_TAKES);
        });
    }

    private void strikeBack(Player by, Blow petal) {
        end(petal, by, true);
        at(now + QueenActs.PETAL_BACK, () -> wound(by, PETAL_TAKES));
    }

    /** Takes a share of her health; a fifth of it stays hers until she is awake. */
    private void wound(Player by, double share) {
        if (state != State.IDLE) {
            return;
        }
        health = Math.max(act.awake() ? 0 : maxHealth * BossZone.AWAKENED_BOUND, health - maxHealth * share);
        double[] bounds = BossZone.bounds(type.zone);
        while (phase <= bounds.length && health <= maxHealth * bounds[phase - 1]) {
            phase++;
        }
        if (health <= 0) {
            killer = by;
            begin(Act.SLEEP);
        } else if (act == Act.HEART && spent()) {
            begin(Act.AWAKEN);
        }
    }

    // ---- her heart ----------------------------------------------------------------------

    private boolean bare(double t) {
        return act == Act.HEART && QueenActs.heartBare(t - since) > QueenActs.HEART_OPEN
                || act == Act.HORIZON && QueenActs.horizonHeart(t - since) > QueenActs.HORIZON_HEART_OPEN;
    }

    private Location heart() {
        return act == Act.HORIZON ? stage.world(QueenActs.MIDDLE, QueenActs.HORIZON_HEART_Y, QueenActs.MIDDLE)
                : stage.world(QueenActs.MIDDLE, QueenActs.HEART_Y, herZ(now) + QueenActs.HEART_AHEAD);
    }

    /** Only while her heart is bare can her body be struck, or for as long as somebody still sees it so. */
    @Override
    boolean invulnerable() {
        return !bare(now) && targets().stream().noneMatch(player -> bare(seen(player)));
    }

    /** She takes the blow herself. A party has less health to take for each of them, so each takes less of it. */
    @Override
    boolean damage(Player attacker, LivingEntity hit, double amount, boolean melee) {
        if (amount <= 0 || !bare(now) && !bare(seen(attacker))) {
            return false;
        }
        if (!Double.valueOf(now).equals(struck.put(attacker.getUniqueId(), now))) {
            Location at = heart();
            Vector side = attacker.getEyeLocation().subtract(at).toVector();
            at.add(side.multiply(HEART_SIDE / Math.max(HEART_SIDE, side.length())));
            news.happens("heart", now, now + QueenNews.HEART_FLINCHES, attacker, at.getX(), at.getY(), at.getZ());
        }
        double share = amount * HEART_TAKES * BossZone.partyHealth(run.partySize) / run.partySize / maxHealth;
        wound(attacker, Math.min(share, HIT_CAP));
        updateBar();
        return false;
    }

    // ---- what is seen of it -------------------------------------------------------------

    /** Puts the bodies in the world where all of it is now. */
    private void show() {
        Map<Thing, Spot> things = new HashMap<>();
        for (Standing crystal : crown.standing(now)) {
            things.put(new Thing(Kind.CRYSTAL, crystal.hour()), new Spot(crystal.x(), .3, crystal.z()));
        }
        for (Flying petal : blows.calm(now)) {
            things.put(new Thing(Kind.PETAL, petal.blow().petal.id()), new Spot(petal.x(), .5, petal.z()));
        }
        if (cracked(now)) {
            for (int i = 0; i < 4; i++) {
                things.put(new Thing(Kind.CRACK, i), new Spot(box.x + (i % 2 == 0 ? -.75 : .75), i < 2 ? .1 : 1.6, box.z - 2));
            }
        }
        stage.things(things);
        stage.body(invulnerable() ? null : heart(), herZ(now));
    }

    @Override
    void tell(Player player, boolean fresh) {
        if (fresh) {
            BossFx.letThrough(player, body);
        }
        news.tell(player, fresh, now);
    }

    /** How many of the crystals have flown back that it takes to break her dress. */
    @Override
    double gauge() {
        return Math.min(1, back / (double) CRYSTALS);
    }

    /** For how much longer her heart is bare. */
    @Override
    double helpless() {
        double left = 0;
        while (bare(now + left)) {
            left += GRID;
        }
        return left;
    }

    /** The mod shows her pain. */
    @Override
    void hurtFeedback(LivingEntity hit) {
    }

    /** She goes by the clock: nothing makes her angrier, and her body is where it is on purpose. */
    @Override
    void watch() {
    }

    @Override
    void onEnd() {
        cues.clear();
        blows.clear();
        stage.clear();
    }
}
