package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Creaking;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 창백한 고목 (abyss), the puzzle boss: a creaking that stands still while anyone looks at it and comes
 * fast when nobody does (alone, it waits 0.7 s after the look breaks). Its hearts sit on pale oak pillars
 * around the room; while one is left the body takes only a tenth of every hit. A heart breaks after damage
 * worth 8% of the boss's health, and takes the rest of the phase with it: one heart, one phase. The hearts
 * that are left move to other pillars and a small creaking walks in. Whoever looks away gets a root trap
 * under their feet. With no heart left the body takes full damage, but it no longer cares who looks: it
 * walks on, and when nobody watches it steps behind a player for one heavy blow, a creak 0.8 s ahead.
 * Awakened: one heart more, and roots stay where a heart broke.
 */
final class BossPaleTree extends BossFight {

    private static final double SCALE = 1.6;
    private static final double MELEE_DAMAGE = 0.8;
    private static final double BODY_TAKEN = 0.1;
    /** A heart's own health, as a share of the boss's. */
    private static final double HEART_SHARE = 0.08;
    /** Pillars stand this far from the walls: one in each corner and one at the middle of each wall. */
    private static final double PILLAR_MARGIN = 2.5;
    /** A look counts within this distance and this close to the middle of the view (about 50 degrees). */
    private static final double GAZE_RANGE = 40;
    private static final double GAZE_DOT = 0.64;
    /** Alone, the creaking stays put this long after the look breaks: 0.7 s. */
    private static final int GAZE_DELAY = 14;
    private static final int ROOT_COOLDOWN = 100;
    private static final double ROOT_RADIUS = 2;
    private static final double ROOT_DAMAGE = 0.5;
    private static final int ROOT_SLOW_TICKS = 40;
    private static final double ROOT_FIELD_RADIUS = 3;
    private static final double ROOT_FIELD_DAMAGE = 0.4;
    /** As good as the rest of the fight. */
    private static final int ROOT_FIELD_TICKS = 1_000_000;
    private static final double SMALL_SCALE = 0.7;
    private static final double SMALL_DAMAGE = 0.5;
    /** The last phase: the body is walked by the class. */
    private static final double WALK_SPEED = 0.2;
    private static final double SWIPE_RADIUS = 3.5;
    private static final double SWIPE_HALF_ANGLE = Math.toRadians(55);
    private static final double SWIPE_DAMAGE = 1.0;
    private static final int AMBUSH_WARNING = 16;
    private static final double AMBUSH_RADIUS = 3.5;
    private static final double AMBUSH_HALF_ANGLE = Math.toRadians(60);
    private static final double AMBUSH_DAMAGE = 1.8;
    private static final double AMBUSH_BEHIND = 2;
    private static final Color HEART_GLOW = Color.fromRGB(0xFF, 0x90, 0x20);
    private static final Color ROOT_COLOR = Color.fromRGB(0xC8, 0xC8, 0xB8);

    /** A heart on its pillar: the box that takes the hits, the block players see, and what it has left. */
    private static final class Heart {
        LivingEntity box;
        BlockDisplay block;
        int pillar;
        double health;
    }

    private final List<Location> pillars = new ArrayList<>();
    private final List<Heart> hearts = new ArrayList<>();
    private boolean watched;
    /** Standing still because of a look (or the short wait after one). */
    private boolean held;
    private int lastWatchedAt;
    private @Nullable Player lastWatcher;
    private int rootReadyAt;

    BossPaleTree(Spec spec) {
        super(spec);
        debris = Material.PALE_OAK_WOOD;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(Creaking.class, at, creaking -> {
            base(creaking, Attribute.SCALE, SCALE);
            vanillaDamage(creaking, MELEE_DAMAGE);
        });
    }

    @Override
    void patterns() {
        buildPillars();
        for (int i = 0; i < phases - 1; i++) {
            growHeart();
        }
        // The two attacks of the heartless body, which the class walks itself.
        pattern("swipe", "후려치기").fromPhase(phases).weight(4).cooldown(50).glow(BossPattern.MELEE)
                .sound(Sound.ENTITY_CREAKING_ATTACK, 0.7f)
                .when(() -> near(SWIPE_RADIUS))
                .onStart(() -> {
                    Player target = nearest();
                    Vector direction = target == null ? facing() : flatDirection(body.getLocation(), target.getLocation());
                    face(direction);
                    slash(body.getLocation(), direction, SWIPE_RADIUS, SWIPE_HALF_ANGLE, telegraphLength(), SWIPE_DAMAGE,
                            player -> knock(player, body.getLocation(), 0.6, 0.3), null);
                });
        pattern("ambush", "등 뒤의 일격").fromPhase(phases).weight(5).cooldown(120).telegraph(AMBUSH_WARNING).big()
                .glow(BossPattern.BIG).sound(Sound.ENTITY_CREAKING_ACTIVATE, 0.5f)
                .when(() -> !watched)
                .onStart(this::ambush);
    }

    // ---- 기둥과 심장 ----------------------------------------------------------------------

    private void buildPillars() {
        double low = PILLAR_MARGIN + 1;
        double high = Room.SIZE - 1 - PILLAR_MARGIN;
        double middle = Room.SIZE / 2.0;
        double[][] spots = {{low, low}, {high, low}, {low, high}, {high, high}, {middle, low}, {middle, high}, {low, middle},
                {high, middle}};
        for (double[] spot : spots) {
            Location at = new Location(world, room.origin.getX() + spot[0], floorY(), room.origin.getZ() + spot[1]);
            pillars.add(at);
            prop(world.spawn(at.clone().add(-0.5, 0, -0.5), BlockDisplay.class, log -> log.setBlock(Material.PALE_OAK_LOG.createBlockData())));
        }
    }

    /** Where a heart sits: on top of the pillar's log. */
    private Location heartSpot(int pillar) {
        return pillars.get(pillar).clone().add(0, 1, 0);
    }

    private List<Integer> freePillars() {
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < pillars.size(); i++) {
            free.add(i);
        }
        for (Heart heart : hearts) {
            free.remove((Integer) heart.pillar);
        }
        Collections.shuffle(free, random);
        return free;
    }

    private void growHeart() {
        List<Integer> free = freePillars();
        if (free.isEmpty()) {
            return;
        }
        Heart heart = new Heart();
        heart.pillar = free.getFirst();
        heart.health = maxHealth * HEART_SHARE;
        Location at = heartSpot(heart.pillar);
        heart.box = fixture(at, 2, "삐걱이 심장");
        heart.block = prop(world.spawn(at.clone().add(-0.5, 0, -0.5), BlockDisplay.class, block -> {
            block.setBlock(Material.CREAKING_HEART.createBlockData());
            block.setGlowing(true);
            block.setGlowColorOverride(HEART_GLOW);
            block.setTeleportDuration(10);
        }));
        hearts.add(heart);
    }

    @Override
    void onSummonDamaged(LivingEntity summon, @Nullable Player attacker, EntityDamageEvent event) {
        Heart heart = null;
        for (Heart candidate : hearts) {
            if (candidate.box == summon) {
                heart = candidate;
            }
        }
        if (heart == null) {
            return;
        }
        event.setCancelled(true);
        // While the boss can't be hurt (a phase is changing) its hearts can't either.
        if (attacker == null || invulnerable()) {
            return;
        }
        heart.health -= event.getFinalDamage();
        Location at = heartSpot(heart.pillar).add(0, 0.5, 0);
        world.playSound(at, Sound.BLOCK_CREAKING_HEART_HURT, 1.4f, 1f);
        DisplayFx.debris(at, 1, Material.CREAKING_HEART, 4);
        if (heart.health <= 0) {
            removeHeart(heart);
            actionBar("심장이 부서졌어요!", NamedTextColor.GOLD);
            // The rest of the phase goes with the heart; onPhase then moves the hearts that are left.
            breakPhase();
        }
    }

    private void removeHeart(Heart heart) {
        hearts.remove(heart);
        Location at = heartSpot(heart.pillar);
        world.playSound(at, Sound.BLOCK_CREAKING_HEART_BREAK, 1.6f, 0.8f);
        DisplayFx.debris(at.clone().add(0, 0.5, 0), 2.5, Material.CREAKING_HEART, 12);
        DisplayFx.burst(at.clone().add(0, 0.5, 0), Material.RESIN_CLUMP, 8, 2, 0.7f);
        dismiss(heart.box);
        discard(heart.block);
        if (awakened) {
            Location roots = pillars.get(heart.pillar);
            puddle(roots, ROOT_FIELD_RADIUS, ROOT_FIELD_TICKS, Material.PALE_MOSS_BLOCK);
            hazard(roots, ROOT_FIELD_RADIUS, ROOT_FIELD_TICKS, 20, player -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 1));
                hurt(player, ROOT_FIELD_DAMAGE);
            }, spot -> {
                BossFx.ring(spot, ROOT_FIELD_RADIUS, ROOT_COLOR);
                world.spawnParticle(Particle.BLOCK, spot.clone().add(0, 0.2, 0), 6, ROOT_FIELD_RADIUS * 0.4, 0.1, ROOT_FIELD_RADIUS * 0.4, 0,
                        Material.PALE_MOSS_CARPET.createBlockData());
            });
        }
    }

    /**
     * A phase has one heart fewer than the one before. A heart the players did not break themselves (the
     * body was worn down to the boundary instead) withers; the rest move to other pillars.
     */
    @Override
    void onPhase(int phase) {
        int left = Math.max(0, phases - phase);
        while (hearts.size() > left) {
            removeHeart(hearts.getLast());
        }
        List<Integer> free = freePillars();
        for (Heart heart : hearts) {
            if (free.isEmpty()) {
                break;
            }
            Location from = heartSpot(heart.pillar).add(0, 0.5, 0);
            heart.pillar = free.removeFirst();
            Location to = heartSpot(heart.pillar);
            heart.box.teleport(to);
            heart.block.teleport(to.clone().add(-0.5, 0, -0.5));
            DisplayFx.beam(from, to.clone().add(0, 0.5, 0), Material.ORANGE_STAINED_GLASS, HEART_GLOW, 0.15f, 6);
        }
        if (hearts.isEmpty()) {
            // Heartless: it ignores every look from now on, so the class walks it.
            puppet = true;
            actionBar("고목이 시선을 무시하고 움직여요!", NamedTextColor.RED);
        }
        Creaking small = summon(Creaking.class, spotAwayFromPlayers(5, 2), "작은 삐걱이", 1, SMALL_DAMAGE,
                creaking -> base(creaking, Attribute.SCALE, SMALL_SCALE));
        if (small != null) {
            world.playSound(small.getLocation(), Sound.ENTITY_CREAKING_SPAWN, 1.4f, 1.2f);
        }
    }

    @Override
    double takenFactor(Player attacker, LivingEntity hit) {
        return hearts.isEmpty() ? 1 : BODY_TAKEN;
    }

    // ---- 시선 ----------------------------------------------------------------------------

    private boolean looksAt(Player player) {
        Location eye = player.getEyeLocation();
        Vector toBody = body.getLocation().add(0, body.getHeight() * 0.6, 0).toVector().subtract(eye.toVector());
        double distance = toBody.length();
        if (distance > GAZE_RANGE) {
            return false;
        }
        return distance < 1 || (eye.getDirection().dot(toBody.multiply(1 / distance)) >= GAZE_DOT && player.hasLineOfSight(body));
    }

    @Override
    void onStep() {
        boolean before = watched;
        watched = false;
        for (Player player : targets()) {
            if (looksAt(player)) {
                watched = true;
                lastWatchedAt = age;
                lastWatcher = player;
                break;
            }
        }
        if (puppet) {
            held = false;
            return;
        }
        if (state == State.PHASE_CHANGE) {
            return;
        }
        boolean alone = targets().size() <= 1;
        held = watched || (alone && age - lastWatchedAt < GAZE_DELAY);
        if (state == State.IDLE || state == State.RECOVER) {
            // Vanilla holds a creaking that is looked at too; this adds the wait after the look breaks.
            body.setAware(!held);
            if (held) {
                body.getPathfinder().stopPathfinding();
            }
        }
        if (before && !watched && age >= rootReadyAt && valid(lastWatcher)) {
            rootReadyAt = age + ROOT_COOLDOWN;
            rootTrap(lastWatcher);
        }
    }

    @Override
    boolean holdsStill() {
        return held;
    }

    @Override
    void onIdle() {
        if (!puppet) {
            return;
        }
        Player target = nearest();
        if (target != null && flatDistance(body.getLocation(), target.getLocation()) > SWIPE_RADIUS - 1.5) {
            walk(target.getLocation(), WALK_SPEED);
        }
    }

    /** Roots under the feet of whoever looked away: a short warning, then they are held. */
    private void rootTrap(Player player) {
        Location at = onFloor(player.getLocation());
        world.playSound(at, Sound.BLOCK_MOSS_CARPET_PLACE, 1.4f, 0.6f);
        strike(at, ROOT_RADIUS, telegraph, ROOT_DAMAGE,
                caught -> caught.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ROOT_SLOW_TICKS, 4)),
                () -> DisplayFx.spikes(at, ROOT_RADIUS, Material.PALE_OAK_WOOD, 7, 1.8f, 0.3f, 16));
    }

    // ---- 심장이 없는 마지막 페이즈 ---------------------------------------------------------

    /** Steps behind the player and swings at them from there. */
    private void ambush() {
        Player target = valid(focus) ? focus : nearest();
        if (target == null) {
            return;
        }
        Location them = target.getLocation();
        Vector looking = them.getDirection().setY(0);
        if (looking.lengthSquared() < 1.0e-4) {
            looking = flatDirection(body.getLocation(), them);
        }
        looking.normalize();
        world.spawnParticle(Particle.PALE_OAK_LEAVES, body.getLocation().add(0, 1.5, 0), 30, 0.5, 1, 0.5, 0);
        teleportBody(them.clone().subtract(looking.clone().multiply(AMBUSH_BEHIND)));
        Location at = body.getLocation();
        Vector direction = flatDirection(at, them);
        face(direction);
        world.playSound(at, Sound.ENTITY_CREAKING_FREEZE, 1.6f, 0.6f);
        slash(at, direction, AMBUSH_RADIUS, AMBUSH_HALF_ANGLE, telegraphLength(), AMBUSH_DAMAGE,
                player -> knock(player, at, 1.0, 0.4), () -> world.playSound(at, Sound.ENTITY_CREAKING_ATTACK, 1.6f, 0.5f));
    }
}
