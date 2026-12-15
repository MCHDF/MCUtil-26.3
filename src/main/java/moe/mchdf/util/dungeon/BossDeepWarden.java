package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Warden;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 심연의 파수꾼 (abyss): a warden whose own mind is switched off for the whole fight, so it never gets
 * angry, sniffs, digs itself away, booms or darkens on its own; the class walks it and every attack is a
 * pattern. It swings at the fan in front of it (1.5 times the base attack instead of vanilla's 30), fires a
 * sonic boom along a floor line that armour does not stop, sends a ring across the floor that must be jumped,
 * leaves an echo where a player stands and booms that spot 1.5 s later, and raises sculk tendrils that throw
 * players up.
 * <ul>
 * <li>From 75%, sound marks: sprinting, jumping, attacking and walking on the sculk patches that now cover
 * part of the floor each add a mark (three at most); sneaking or standing still takes one off every two
 * seconds. Whoever reaches three is the next target of the sonic boom.</li>
 * <li>From 50%, the shrieker ward: shriekers stand in the corners; while one is left the warden takes half
 * damage and everyone is darkened every four seconds. Three melee hits or one arrow break a shrieker.</li>
 * <li>From 25%, the heartbeat: eight beats, ever faster, then a shockwave through the whole room that only
 * the four green tiles are safe from. From then on the sonic boom comes twice in a row.</li>
 * </ul>
 * Awakened: two rings, two echoes and six shriekers.
 */
final class BossDeepWarden extends BossFight {

    private static final double WALK_SPEED = 0.22;
    private static final double WALK_STOP = 2.5;
    private static final double MELEE_RADIUS = 4;
    private static final double MELEE_HALF_ANGLE = Math.toRadians(55);
    private static final double MELEE_DAMAGE = 1.5;
    private static final double SONIC_RANGE = 24;
    private static final double SONIC_WIDTH = 1.8;
    private static final double SONIC_DAMAGE = 1.2;
    /** Ticks between two sonic booms that sound marks call for. */
    private static final int SONIC_MARK_COOLDOWN = 100;
    /** The ring: blocks it grows a tick, how far, how wide the band that hurts is, and where it starts to hurt. */
    private static final double RING_SPEED = 0.35;
    private static final double RING_MAX = 14;
    private static final double RING_BAND = 0.6;
    private static final double RING_FROM = 1.5;
    private static final int RING_GAP = 16;
    private static final double RING_DAMAGE = 1.0;
    /** Feet this far above the floor are in the air: over the ring, and a jump for the sound marks. */
    private static final double JUMP_CLEAR = 0.35;
    private static final int ECHO_TICKS = 30;
    private static final int ECHO_SECOND = 10;
    private static final double ECHO_RADIUS = 2.2;
    private static final double ECHO_DAMAGE = 1.0;
    private static final int TENDRIL_COUNT = 3;
    private static final int TENDRIL_WARNING = 20;
    private static final double TENDRIL_RADIUS = 1.8;
    private static final double TENDRIL_DAMAGE = 1.0;
    private static final double TENDRIL_LIFT = 0.75;
    private static final int TENDRIL_STAND = 24;
    private static final int MARK_MAX = 3;
    /** At most one mark in this many ticks, and one mark less after this many quiet ticks. */
    private static final int MARK_GAP = 30;
    private static final int MARK_DECAY = 40;
    private static final double SPRINT_MOVED = 0.15;
    private static final double STILL_MOVED = 0.03;
    private static final int SCULK_PATCHES = 5;
    private static final double SCULK_RADIUS = 2;
    /** As good as the rest of the fight; the base puts the floor back when it ends. */
    private static final int SCULK_TICKS = 1_000_000;
    private static final double WARD_MARGIN = 2.5;
    private static final int WARD_HITS = 3;
    private static final double WARD_TAKEN = 0.5;
    private static final int WARD_PULSE = 80;
    private static final int WARD_DARK_TICKS = 60;
    /** The heartbeat: when each of the eight beats sounds, and when the shockwave follows. */
    private static final int[] BEATS = {0, 16, 30, 44, 56, 66, 76, 84};
    private static final int HEARTBEAT_TICKS = 92;
    private static final int HEARTBEAT_COOLDOWN = 520;
    private static final double HEARTBEAT_DAMAGE = 1.8;
    private static final int TILE_COUNT = 4;
    private static final double TILE_HALF = 1.5;
    private static final double TILE_MARGIN = 2.5;
    private static final Color TEAL = Color.fromRGB(0x20, 0xB8, 0xB8);

    /** A shrieker of the ward: the box that takes the hits, the block players see, and the hits so far. */
    private static final class Ward {
        LivingEntity box;
        BlockDisplay block;
        int hits;
    }

    private Line line;
    private final List<Ward> wards = new ArrayList<>();
    private final List<Location> tiles = new ArrayList<>();
    private final Set<Block> sculk = new HashSet<>();
    private boolean marking;
    private @Nullable Player marked;
    private final Map<UUID, Integer> marks = new HashMap<>();
    private final Map<UUID, Integer> markReadyAt = new HashMap<>();
    private final Map<UUID, Integer> quietTicks = new HashMap<>();
    private final Map<UUID, Integer> graceUntil = new HashMap<>();
    private final Map<UUID, Location> lastSpot = new HashMap<>();
    private final Set<UUID> airborne = new HashSet<>();

    BossDeepWarden(Spec spec) {
        super(spec);
        debris = Material.SCULK;
    }

    @Override
    Mob spawnBody(Location at) {
        // Its mind never runs: no anger, sniffing, digging away, vanilla boom or darkness.
        puppet = true;
        return spawn(Warden.class, at, warden -> warden.setAware(false));
    }

    @Override
    void patterns() {
        // The two reactions come first: an urgent pattern is taken as soon as it is ready.
        pattern("heartbeat", "심장 박동").fromPhase(4).urgent().cooldown(HEARTBEAT_COOLDOWN).telegraph(HEARTBEAT_TICKS).big()
                .glow(BossPattern.BIG)
                .onStart(this::markTiles)
                .onTelegraph(this::beat)
                .onFire(this::shockwave);
        sonic(pattern("sonic_mark", "음파 포격").urgent().cooldown(SONIC_MARK_COOLDOWN).when(() -> valid(marked)));
        sonic(pattern("sonic", "음파 포격").weight(3).cooldown(100));
        pattern("melee", "내려치기").weight(5).cooldown(40).glow(BossPattern.MELEE)
                .sound(Sound.ENTITY_WARDEN_ANGRY, 1.2f)
                .when(() -> near(MELEE_RADIUS))
                .onStart(this::swing);
        pattern("tremor", "땅 울림").weight(3).cooldown(140).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_WARDEN_DIG, 0.7f)
                .onStart(() -> circle(body.getLocation(), RING_FROM, telegraphLength(), BossFx.DANGER, BossFx.RED, true))
                .onFire(this::tremor);
        pattern("echo", "메아리 분신").weight(2).cooldown(120).telegraph(ECHO_TICKS).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_WARDEN_LISTENING, 0.8f)
                .onStart(this::echo);
        pattern("tendrils", "스컬크 촉수").weight(2).cooldown(140).telegraph(TENDRIL_WARNING).glow(BossPattern.RANGED)
                .sound(Sound.BLOCK_SCULK_CHARGE, 0.6f)
                .onStart(this::tendrils);
    }

    @Override
    void onPhase(int phase) {
        // The push of the phase change is no jump of the players' own.
        for (Player player : targets()) {
            grace(player, 40);
        }
        if (phase == 2) {
            marking = true;
            laySculk();
            actionBar("소리를 내면 표식이 쌓여요. 웅크리거나 멈추면 줄어들어요.", NamedTextColor.AQUA);
        } else if (phase == 3) {
            raiseWards();
            actionBar("비명체를 부수세요!", NamedTextColor.AQUA);
        }
    }

    @Override
    void onIdle() {
        Player target = nearest();
        if (target != null && flatDistance(body.getLocation(), target.getLocation()) > WALK_STOP) {
            walk(target.getLocation(), WALK_SPEED);
        }
    }

    @Override
    void onStep() {
        if (!wards.isEmpty() && state != State.PHASE_CHANGE && age % WARD_PULSE == 0) {
            darkPulse();
        }
        if (marking) {
            for (Player player : targets()) {
                listen(player);
            }
        }
    }

    @Override
    void onDamaged(Player attacker, double amount) {
        noise(attacker);
    }

    @Override
    double takenFactor(Player attacker, LivingEntity hit) {
        return wards.isEmpty() ? 1 : WARD_TAKEN;
    }

    private void grace(Player player, int ticks) {
        graceUntil.put(player.getUniqueId(), age + ticks);
    }

    // ---- 근접 ----------------------------------------------------------------------------

    private void swing() {
        Player target = nearest();
        Location at = body.getLocation();
        Vector direction = target == null ? facing() : flatDirection(at, target.getLocation());
        face(direction);
        slash(at, direction, MELEE_RADIUS, MELEE_HALF_ANGLE, telegraphLength(), MELEE_DAMAGE, player -> {
            knock(player, at, 0.9, 0.4);
            grace(player, 30);
        }, () -> {
            body.playEffect(EntityEffect.ENTITY_ATTACK);
            world.playSound(at, Sound.ENTITY_WARDEN_ATTACK_IMPACT, 1.6f, 1f);
        });
    }

    // ---- 음파 포격 ------------------------------------------------------------------------

    private void sonic(BossPattern pattern) {
        pattern.glow(BossPattern.RANGED).sound(Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f).recover(14)
                .repeats(() -> phase >= 4 ? 2 : 1)
                .repeatTelegraph(telegraph)
                .onStart(() -> {
                    // Three sound marks call the boom onto whoever made them.
                    if (valid(marked)) {
                        focus = marked;
                    }
                    marked = null;
                    clearLine();
                    line = new Line(body.getLocation(), BossFx.DANGER, BossFx.RED, SONIC_WIDTH);
                    aim();
                })
                .onTelegraph(elapsed -> {
                    if (elapsed >= telegraphLength() - AIM_LOCK) {
                        line.lock();
                    } else {
                        aim();
                    }
                })
                .onFire(this::boom)
                .onCancel(this::clearLine);
    }

    private void aim() {
        Location from = body.getLocation();
        Vector direction = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(direction);
        line.aim(from, direction, SONIC_RANGE);
    }

    private void boom() {
        Location from = line.from.clone();
        Vector direction = line.direction.clone();
        double length = line.length;
        clearLine();
        body.playEffect(EntityEffect.WARDEN_SONIC_ATTACK);
        world.playSound(from, Sound.ENTITY_WARDEN_SONIC_BOOM, 2f, 1f);
        DisplayFx.beam(from.clone().add(0, 1.6, 0), from.clone().add(direction.clone().multiply(length)).add(0, 1.6, 0),
                Material.CYAN_STAINED_GLASS, TEAL, (float) SONIC_WIDTH * 0.5f, 4);
        for (double d = 1.5; d <= length; d += 1.5) {
            world.spawnParticle(Particle.SONIC_BOOM, from.clone().add(direction.clone().multiply(d)).add(0, 1.6, 0), 1, 0, 0, 0, 0);
        }
        for (Player player : along(from, direction, length, SONIC_WIDTH / 2)) {
            pierce(player, SONIC_DAMAGE);
            knock(player, from, 0.8, 0.3);
            grace(player, 30);
        }
    }

    private void clearLine() {
        if (line != null) {
            line.remove();
            line = null;
        }
    }

    // ---- 땅 울림 --------------------------------------------------------------------------

    private void tremor() {
        Location middle = onFloor(body.getLocation());
        world.playSound(middle, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.5f);
        ring(middle);
        if (awakened) {
            later(RING_GAP, () -> ring(middle));
        }
    }

    /** A ring that widens across the floor and hurts whoever it passes on the ground, once. */
    private void ring(Location middle) {
        Set<UUID> hit = new HashSet<>();
        DisplayFx.Ring wave = new DisplayFx.Ring(middle, Material.CYAN_STAINED_GLASS, TEAL, 20, 0.3, 0.3f, 0.3f);
        wave.segments().forEach(this::prop);
        every(elapsed -> {
            double radius = RING_SPEED * elapsed;
            if (radius > RING_MAX) {
                wave.segments().forEach(this::discard);
                return false;
            }
            wave.set(Math.max(0.3, radius), 0.3f, 0.3f, STEP);
            world.spawnParticle(Particle.SCULK_SOUL, middle.clone().add(0, 0.2, 0), 2, radius * 0.5, 0, radius * 0.5, 0.01);
            if (radius < RING_FROM) {
                return true;
            }
            for (Player player : targets()) {
                Location feet = player.getLocation();
                if (Math.abs(flatDistance(feet, middle) - radius) <= RING_BAND && feet.getY() - floorY() < JUMP_CLEAR
                        && hit.add(player.getUniqueId())) {
                    hurt(player, RING_DAMAGE);
                }
            }
            return true;
        });
    }

    // ---- 메아리 분신 ----------------------------------------------------------------------

    private void echo() {
        Player target = valid(focus) ? focus : nearest();
        if (target == null) {
            return;
        }
        image(target.getLocation(), telegraphLength());
        if (awakened) {
            later(ECHO_SECOND, () -> {
                if (valid(target)) {
                    image(target.getLocation(), ECHO_TICKS);
                }
            });
        }
    }

    /** Leaves a teal afterimage on the spot and booms it when the time is up. */
    private void image(Location where, int ticks) {
        Location spot = onFloor(where);
        ItemDisplay shard = prop(world.spawn(spot.clone().add(0, 1.1, 0), ItemDisplay.class, display -> {
            display.setItemStack(new ItemStack(Material.ECHO_SHARD));
            display.setBillboard(Display.Billboard.VERTICAL);
            display.setGlowing(true);
            display.setGlowColorOverride(TEAL);
            display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1.6f, 1.6f, 1.6f),
                    new Quaternionf()));
        }));
        later(ticks, () -> discard(shard));
        strike(spot, ECHO_RADIUS, ticks, ECHO_DAMAGE, null, () -> {
            world.playSound(spot, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.2f, 1.4f);
            world.spawnParticle(Particle.SONIC_BOOM, spot.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
            DisplayFx.beam(body.getLocation().add(0, 1.8, 0), spot.clone().add(0, 1, 0), Material.CYAN_STAINED_GLASS, TEAL, 0.2f, 3);
            DisplayFx.burst(spot.clone().add(0, 1, 0), Material.ECHO_SHARD, 6, ECHO_RADIUS, 0.8f);
        });
    }

    // ---- 스컬크 촉수 ----------------------------------------------------------------------

    private void tendrils() {
        List<Player> targets = targets();
        for (int i = 0; i < TENDRIL_COUNT; i++) {
            Location spot = i < targets.size() ? onFloor(targets.get(i).getLocation()) : randomSpot(2);
            strike(spot, TENDRIL_RADIUS, telegraphLength(), TENDRIL_DAMAGE, Material.CYAN_STAINED_GLASS, TEAL, player -> {
                player.setVelocity(player.getVelocity().setY(TENDRIL_LIFT));
                grace(player, 50);
            }, () -> column(spot));
        }
    }

    /** A sculk column shoots out of the floor and sinks back. */
    private void column(Location spot) {
        float width = (float) TENDRIL_RADIUS;
        BlockDisplay column = prop(BossFx.plate(spot, Material.SCULK, columnShape(width, 0.1f), TEAL));
        world.playSound(spot, Sound.BLOCK_SCULK_SPREAD, 1.6f, 0.6f);
        every(elapsed -> {
            if (elapsed >= TENDRIL_STAND || !column.isValid()) {
                discard(column);
                return false;
            }
            if (elapsed == STEP) {
                BossFx.morph(column, columnShape(width, 3f), 4);
            } else if (elapsed == TENDRIL_STAND - 6) {
                BossFx.morph(column, columnShape(width, 0.1f), 6);
            }
            return true;
        });
    }

    private static Transformation columnShape(float width, float height) {
        return new Transformation(new Vector3f(-width / 2, 0, -width / 2), new Quaternionf(), new Vector3f(width, height, width),
                new Quaternionf());
    }

    // ---- 소리 표식 ------------------------------------------------------------------------

    /** Covers a few patches of the floor with sculk until the fight ends. */
    private void laySculk() {
        int floor = room.origin.getBlockY();
        for (int i = 0; i < SCULK_PATCHES; i++) {
            Location patch = randomSpot(SCULK_RADIUS + 0.5);
            for (int x = (int) Math.floor(patch.getX() - SCULK_RADIUS); x <= patch.getX() + SCULK_RADIUS; x++) {
                for (int z = (int) Math.floor(patch.getZ() - SCULK_RADIUS); z <= patch.getZ() + SCULK_RADIUS; z++) {
                    Location middle = new Location(world, x + 0.5, floor, z + 0.5);
                    if (!inside(middle, 0) || flatDistance(middle, patch) > SCULK_RADIUS) {
                        continue;
                    }
                    Block block = world.getBlockAt(x, floor, z);
                    if (block.getType().isSolid() && block.getRelative(0, 1, 0).isPassable()) {
                        tempBlock(block, Material.SCULK, SCULK_TICKS);
                        sculk.add(block);
                    }
                }
            }
            world.spawnParticle(Particle.SCULK_SOUL, patch.clone().add(0, 0.3, 0), 20, SCULK_RADIUS * 0.5, 0.1, SCULK_RADIUS * 0.5, 0.02);
        }
        world.playSound(center(), Sound.BLOCK_SCULK_SPREAD, 2f, 0.7f);
    }

    /** One step of watching a player: what they did that makes a sound, and whether they kept quiet. */
    private void listen(Player player) {
        UUID id = player.getUniqueId();
        Location now = player.getLocation();
        Location before = lastSpot.put(id, now);
        double moved = before == null || before.getWorld() != world ? 0 : flatDistance(before, now);
        boolean up = now.getY() - floorY() > JUMP_CLEAR;
        boolean wasUp = up ? !airborne.add(id) : airborne.remove(id);
        if (up) {
            // Thrown up by the warden is no jump.
            if (!wasUp && age >= graceUntil.getOrDefault(id, 0)) {
                noise(player);
            }
        } else if (player.isSprinting() && moved > SPRINT_MOVED) {
            noise(player);
        } else if (!player.isSneaking() && moved > STILL_MOVED
                && sculk.contains(world.getBlockAt(now.getBlockX(), room.origin.getBlockY(), now.getBlockZ()))) {
            noise(player);
        }
        boolean quiet = !up && (player.isSneaking() || moved < STILL_MOVED);
        int kept = quiet ? quietTicks.getOrDefault(id, 0) + STEP : 0;
        int count = marks.getOrDefault(id, 0);
        if (kept >= MARK_DECAY) {
            kept = 0;
            if (count > 0) {
                count--;
                marks.put(id, count);
                showMarks(player, count);
            }
        }
        quietTicks.put(id, kept);
        if (count > 0 && age % 10 == 0) {
            showMarks(player, count);
        }
    }

    /** The player made a sound: one more mark, and at three the next sonic boom is theirs. */
    private void noise(Player player) {
        UUID id = player.getUniqueId();
        if (!marking || !valid(player) || age < markReadyAt.getOrDefault(id, 0)) {
            return;
        }
        markReadyAt.put(id, age + MARK_GAP);
        quietTicks.put(id, 0);
        int count = marks.getOrDefault(id, 0) + 1;
        world.playSound(player.getLocation(), Sound.ENTITY_WARDEN_TENDRIL_CLICKS, 1.2f, 1f);
        if (count >= MARK_MAX) {
            marks.put(id, 0);
            marked = player;
            world.playSound(player.getLocation(), Sound.ENTITY_WARDEN_LISTENING_ANGRY, 1.6f, 1f);
            player.sendActionBar(Component.text("소리 표식이 가득 찼어요! 음파가 날아와요", NamedTextColor.RED));
            return;
        }
        marks.put(id, count);
        showMarks(player, count);
    }

    private void showMarks(Player player, int count) {
        player.sendActionBar(Component.text("소리 표식 " + "●".repeat(count) + "○".repeat(MARK_MAX - count), NamedTextColor.AQUA));
        Location head = player.getLocation().add(0, player.getHeight() + 0.5, 0);
        for (int i = 0; i < count; i++) {
            BossFx.dust(head.clone().add(0, i * 0.3, 0), TEAL, 2, 0.03);
        }
    }

    // ---- 비명체 결계 ----------------------------------------------------------------------

    private void raiseWards() {
        double low = WARD_MARGIN + 1;
        double high = Room.SIZE - 1 - WARD_MARGIN;
        double middle = Room.SIZE / 2.0;
        List<double[]> spots = new ArrayList<>(List.of(new double[]{low, low}, new double[]{high, low}, new double[]{low, high},
                new double[]{high, high}));
        if (awakened) {
            spots.add(new double[]{low, middle});
            spots.add(new double[]{high, middle});
        }
        for (double[] spot : spots) {
            Location at = new Location(world, room.origin.getX() + spot[0], floorY(), room.origin.getZ() + spot[1]);
            Ward ward = new Ward();
            ward.box = fixture(at, 2, "스컬크 비명체");
            ward.block = prop(world.spawn(at.clone().add(-0.5, 0, -0.5), BlockDisplay.class, block -> {
                block.setBlock(Material.SCULK_SHRIEKER.createBlockData());
                block.setGlowing(true);
                block.setGlowColorOverride(TEAL);
            }));
            wards.add(ward);
            world.spawnParticle(Particle.SCULK_SOUL, at.clone().add(0, 0.5, 0), 20, 0.3, 0.4, 0.3, 0.03);
        }
        world.playSound(center(), Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 2f, 0.7f);
    }

    private void darkPulse() {
        for (Ward ward : wards) {
            Location at = ward.box.getLocation();
            world.playSound(at, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 1f, 1.2f);
            world.spawnParticle(Particle.SCULK_SOUL, at.clone().add(0, 0.8, 0), 12, 0.3, 0.5, 0.3, 0.05);
            DisplayFx.pulse(onFloor(at), 2.5, Material.BLACK_STAINED_GLASS, TEAL);
        }
        for (Player player : targets()) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, WARD_DARK_TICKS, 0));
        }
    }

    @Override
    void onSummonDamaged(LivingEntity summon, @Nullable Player attacker, EntityDamageEvent event) {
        Ward ward = null;
        for (Ward candidate : wards) {
            if (candidate.box == summon) {
                ward = candidate;
            }
        }
        if (ward == null) {
            return;
        }
        event.setCancelled(true);
        if (attacker == null) {
            return;
        }
        noise(attacker);
        // An arrow, bolt or trident breaks it at once; anything else is one of three hits.
        boolean shot = event instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Projectile;
        ward.hits += shot ? WARD_HITS : 1;
        Location at = summon.getLocation().add(0, 0.5, 0);
        world.playSound(at, Sound.BLOCK_SCULK_SHRIEKER_HIT, 1.6f, 1f);
        DisplayFx.debris(at, 1.2, Material.SCULK, 5);
        if (ward.hits >= WARD_HITS) {
            wards.remove(ward);
            world.playSound(at, Sound.BLOCK_SCULK_SHRIEKER_BREAK, 1.8f, 0.8f);
            dismiss(ward.box);
            discard(ward.block);
            if (wards.isEmpty()) {
                actionBar("비명체 결계가 사라졌어요!", NamedTextColor.GREEN);
            }
        }
    }

    // ---- 심장 박동 ------------------------------------------------------------------------

    /** Chooses four tiles spread over the room and marks them green. */
    private void markTiles() {
        tiles.clear();
        for (int i = 0; i < TILE_COUNT; i++) {
            Location best = randomSpot(TILE_MARGIN);
            double bestGap = -1;
            for (int tries = 0; tries < 10; tries++) {
                Location spot = randomSpot(TILE_MARGIN);
                double gap = Double.MAX_VALUE;
                for (Location tile : tiles) {
                    gap = Math.min(gap, flatDistance(spot, tile));
                }
                if (gap > bestGap) {
                    best = spot;
                    bestGap = gap;
                }
            }
            tiles.add(best);
            safeZone(best, TILE_HALF, TILE_HALF, telegraphLength());
        }
    }

    private void beat(int elapsed) {
        for (int i = 0; i < BEATS.length; i++) {
            if (BEATS[i] == elapsed) {
                world.playSound(body.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 3f, 0.7f + 0.08f * i);
                DisplayFx.pulse(onFloor(body.getLocation()), 1.5 + i * 0.5, Material.RED_STAINED_GLASS, BossFx.RED);
            }
        }
    }

    private void shockwave() {
        Location middle = center();
        world.playSound(middle, Sound.ENTITY_WARDEN_SONIC_BOOM, 2.5f, 0.6f);
        world.playSound(middle, Sound.ENTITY_WARDEN_ROAR, 2f, 0.8f);
        world.spawnParticle(Particle.SONIC_BOOM, middle.clone().add(0, 1.5, 0), 12, 6, 1, 6, 0);
        DisplayFx.shockwave(middle, Room.SIZE / 2.0, Material.CYAN_STAINED_GLASS, TEAL);
        DisplayFx.shockwave(middle.clone().add(0, 1.2, 0), Room.SIZE / 2.0, Material.CYAN_STAINED_GLASS, TEAL);
        for (Player player : targets()) {
            Location feet = player.getLocation();
            boolean safe = false;
            for (Location tile : tiles) {
                safe |= Math.abs(feet.getX() - tile.getX()) <= TILE_HALF && Math.abs(feet.getZ() - tile.getZ()) <= TILE_HALF;
            }
            if (!safe) {
                hurt(player, HEARTBEAT_DAMAGE);
            }
        }
        tiles.clear();
    }
}
