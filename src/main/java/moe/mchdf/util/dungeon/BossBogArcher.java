package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Bogged;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * 늪의 사수 (shallow zone): a bogged that keeps its distance. It fans arrows along green lines, raises
 * mushrooms under the players that burst into poison clouds, and leaps away when someone gets close.
 * From 50%: seven arrows, three mushrooms, shorter leaps, two bogged helpers. Awakened: every arrow leaves a
 * small spore patch where it lands.
 */
final class BossBogArcher extends BossFight {

    private static final double SCALE = 1.3;
    private static final double FAN_STEP = Math.toRadians(11);
    private static final double FAN_LENGTH = 18;
    private static final double ARROW_SPEED = 1.5;
    private static final double ARROW_DAMAGE = 0.8;
    private static final int POISON_TICKS = 40;
    private static final double SPORE_RADIUS = 2;
    private static final int SPORE_TICKS = 80;
    private static final double SPORE_DAMAGE = 0.5;
    private static final double PATCH_RADIUS = 1.3;
    private static final int PATCH_TICKS = 60;
    private static final double LEAP_TRIGGER = 3.5;
    private static final double LEAP_DISTANCE = 8;

    private static final int LEAP_COOLDOWN = 100;
    /** From phase 2 it gets away more often. */
    private static final int LEAP_COOLDOWN_LATE = 50;

    private final List<Line> lines = new ArrayList<>();
    private BossPattern leap;

    BossBogArcher(Spec spec) {
        super(spec);
        debris = Material.MOSS_BLOCK;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(Bogged.class, at, bogged -> {
            bogged.setShouldBurnInDay(false);
            bogged.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
            base(bogged, Attribute.SCALE, SCALE);
            // It shoots only as its patterns say, so the vanilla bow goal goes with the rest.
            stripGoals(bogged);
        });
    }

    @Override
    void patterns() {
        pattern("fan", "부채꼴 사격").weight(4).cooldown(70).glow(BossPattern.RANGED)
                .sound(Sound.ITEM_CROSSBOW_LOADING_MIDDLE, 0.6f)
                .onStart(this::drawFan)
                .onTelegraph(elapsed -> aimFan(elapsed >= telegraphLength() - AIM_LOCK))
                .onFire(this::fireFan)
                .onCancel(this::clearFan);
        pattern("spores", "포자 장판").weight(3).cooldown(130).glow(BossPattern.RANGED)
                .sound(Sound.BLOCK_MOSS_BREAK, 0.6f)
                .onStart(this::raiseMushrooms);
        leap = pattern("leap", "뒤로 뛰기").urgent().cooldown(LEAP_COOLDOWN).telegraph(4).active(16).recover(6)
                .when(() -> near(LEAP_TRIGGER))
                .onFire(this::leapAway)
                .onActive(elapsed -> moving());
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            leap.cooldown(LEAP_COOLDOWN_LATE);
            for (int i = 0; i < 2; i++) {
                summon(Bogged.class, spotAwayFromPlayers(5, 2), "늪 궁수", 1, 0.5, bogged -> {
                    bogged.setShouldBurnInDay(false);
                    bogged.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
                });
            }
        }
    }

    @Override
    void onIdle() {
        if (age % 10 == 0) {
            Player target = nearest();
            if (target != null) {
                keepRange(target, 6, 11);
            }
        }
    }

    // ---- 부채꼴 사격 ----------------------------------------------------------------------

    private void drawFan() {
        clearFan();
        int arrows = phase >= 2 ? 7 : 5;
        for (int i = 0; i < arrows; i++) {
            lines.add(new Line(body.getLocation(), Material.LIME_STAINED_GLASS, BossFx.GREEN, 0.5));
        }
        aimFan(false);
    }

    private void aimFan(boolean lock) {
        if (lines.isEmpty()) {
            return;
        }
        if (lock) {
            lines.forEach(Line::lock);
            return;
        }
        Location from = body.getLocation();
        Vector middle = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(middle);
        for (int i = 0; i < lines.size(); i++) {
            double turn = (i - (lines.size() - 1) / 2.0) * FAN_STEP;
            lines.get(i).aim(from, rotate(middle, turn), FAN_LENGTH);
        }
    }

    private void fireFan() {
        Location from = onFloor(body.getLocation()).add(0, 1.1, 0);
        for (Line line : lines) {
            Vector velocity = line.direction.clone().multiply(ARROW_SPEED);
            Arrow arrow = shootFrom(from.clone().add(line.direction.clone().multiply(0.8)), Arrow.class, velocity, "fan",
                    ARROW_DAMAGE, shot -> shot.setGravity(false));
            later(50, () -> discard(arrow));
        }
        world.playSound(from, Sound.ENTITY_ARROW_SHOOT, 1.2f, 0.8f);
        clearFan();
    }

    private void clearFan() {
        lines.forEach(Line::remove);
        lines.clear();
    }

    @Override
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
        if (!kind.equals("fan")) {
            return;
        }
        if (event.getHitEntity() instanceof Player player && valid(player)) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, POISON_TICKS, 0));
        }
        if (awakened) {
            Location at = onFloor(projectile.getLocation());
            hazard(at, PATCH_RADIUS, PATCH_TICKS, 20, this::poison,
                    spot -> BossFx.disc(spot, PATCH_RADIUS, Particle.SPORE_BLOSSOM_AIR, 4));
            puddle(at, PATCH_RADIUS, PATCH_TICKS, Material.MOSS_BLOCK);
        }
        if (event.getHitBlock() != null) {
            later(STEP, () -> discard(projectile));
        }
    }

    // ---- 포자 장판 ------------------------------------------------------------------------

    private void raiseMushrooms() {
        int count = phase >= 2 ? 3 : 2;
        List<Player> targets = targets();
        int ticks = telegraphLength();
        for (int i = 0; i < count; i++) {
            Location at;
            if (i < targets.size()) {
                at = onFloor(targets.get(i).getLocation());
            } else if (!targets.isEmpty()) {
                Location near = targets.get(random.nextInt(targets.size())).getLocation();
                at = clamp(near.add(random.nextDouble() * 6 - 3, 0, random.nextDouble() * 6 - 3), 1);
            } else {
                at = randomSpot(2);
            }
            Location spot = at;
            BlockDisplay mushroom = prop(world.spawn(spot.clone().add(-0.5, 0, -0.5), BlockDisplay.class,
                    display -> display.setBlock(Material.BROWN_MUSHROOM.createBlockData())));
            later(ticks + SPORE_TICKS, () -> discard(mushroom));
            strike(spot, SPORE_RADIUS, ticks, SPORE_DAMAGE, this::poison, () -> {
                world.playSound(spot, Sound.BLOCK_MOSS_BREAK, 1f, 0.5f);
                // Mushrooms stand in the moss for as long as the spores hang there.
                puddle(spot, SPORE_RADIUS, SPORE_TICKS, Material.MOSS_BLOCK);
                DisplayFx.spikes(spot, SPORE_RADIUS, Material.RED_MUSHROOM, 6, 1.1f, 1f, SPORE_TICKS - 8);
                hazard(spot, SPORE_RADIUS, SPORE_TICKS, 20, player -> {
                    poison(player);
                    hurt(player, SPORE_DAMAGE);
                }, at2 -> BossFx.disc(at2, SPORE_RADIUS, Particle.SPORE_BLOSSOM_AIR, 10));
            });
        }
    }

    private void poison(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, POISON_TICKS, 0));
    }

    // ---- 뒤로 뛰기 ------------------------------------------------------------------------

    private void leapAway() {
        Player close = nearest();
        Location from = body.getLocation();
        Vector away = close == null ? facing().multiply(-1) : flatDirection(close.getLocation(), from);
        Location to = clamp(from.clone().add(away.multiply(LEAP_DISTANCE)), 1.5);
        if (flatDistance(to, from) < 3) {
            // Cornered: jump across the room instead of into the wall.
            to = spotAwayFromPlayers(7, 2);
        }
        world.playSound(from, Sound.ENTITY_BOGGED_AMBIENT, 1.2f, 1.4f);
        leap(to, 12, null);
    }
}
