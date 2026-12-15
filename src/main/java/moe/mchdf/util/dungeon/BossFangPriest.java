package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spellcaster;
import org.bukkit.entity.Vex;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * 송곳니 대사제 (deep zone): an evoker that casts only what its patterns announce. It sends a line of fangs
 * along a floor line, closes a ring of fangs around one player (get out of the circle) and calls three vexes,
 * never more than six at once. From 66% it teleports and bites along a cross through the room. From 33% the
 * fang wave: the floor is split into 4×4 cells, one or two are marked green and every other cell is bitten,
 * three times in a row. Awakened: two more vexes come between the waves.
 */
final class BossFangPriest extends BossFight {

    /** An evoker's own speed would outrun any player once the class moves it. */
    private static final double SPEED = 0.25;
    private static final double RANGE_NEAR = 5;
    private static final double RANGE_FAR = 10;
    private static final double LINE_RANGE = 18;
    private static final double LINE_WIDTH = 1.6;
    private static final double LINE_DAMAGE = 1.0;
    private static final double FANG_SPACING = 1.2;
    private static final double RING_RADIUS = 3.5;
    private static final double RING_DAMAGE = 1.2;
    private static final int VEX_COUNT = 3;
    private static final int VEX_MAX = 6;
    private static final double VEX_HEALTH = 0.5;
    private static final double VEX_DAMAGE = 0.4;
    private static final double CROSS_HALF_WIDTH = 1.1;
    private static final double CROSS_DAMAGE = 1.2;
    /** The wave: cells per side, safe cells, rounds, and the time to reach a safe cell in the first and later rounds. */
    private static final int WAVE_CELLS = 4;
    private static final int WAVE_ROUNDS = 3;
    private static final int WAVE_FIRST_WARNING = 60;
    private static final int WAVE_NEXT_WARNING = 34;
    private static final double WAVE_DAMAGE = 1.5;
    private static final int WAVE_FANGS_PER_CELL = 3;
    private static final int WAVE_VEXES = 2;

    private final List<Vex> vexes = new ArrayList<>();
    private Line line;
    private Location ringAt;
    private Location crossAt;
    /** Safe cells of the wave round being announced, as {@code x * WAVE_CELLS + z}. */
    private final List<Integer> safeCells = new ArrayList<>();
    private int waveRound;

    BossFangPriest(Spec spec) {
        super(spec);
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(Evoker.class, at, evoker -> {
            evoker.setCanJoinRaid(false);
            base(evoker, Attribute.MOVEMENT_SPEED, SPEED);
            stripGoals(evoker);
        });
    }

    @Override
    void patterns() {
        pattern("line", "송곳니 줄").weight(4).cooldown(70).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1f)
                .onStart(() -> {
                    clearLine();
                    cast(Spellcaster.Spell.FANGS);
                    line = new Line(body.getLocation(), BossFx.DANGER, BossFx.RED, LINE_WIDTH);
                    aim();
                })
                .onTelegraph(elapsed -> {
                    if (elapsed >= telegraphLength() - AIM_LOCK) {
                        line.lock();
                    } else {
                        aim();
                    }
                })
                .onFire(this::biteLine)
                .onEnd(() -> cast(Spellcaster.Spell.NONE))
                .onCancel(() -> {
                    clearLine();
                    cast(Spellcaster.Spell.NONE);
                });
        pattern("ring", "송곳니 원").weight(3).cooldown(100).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_EVOKER_PREPARE_ATTACK, 0.7f)
                .onStart(() -> {
                    cast(Spellcaster.Spell.FANGS);
                    ringAt = onFloor((valid(focus) ? focus : body).getLocation());
                    Location at = ringAt;
                    strike(at, RING_RADIUS, telegraphLength(), RING_DAMAGE, null, () -> biteRing(at));
                })
                .onEnd(() -> cast(Spellcaster.Spell.NONE))
                .onCancel(() -> cast(Spellcaster.Spell.NONE));
        pattern("vexes", "벡스 소환").weight(2).cooldown(240).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1f)
                .when(() -> liveVexes() + VEX_COUNT <= VEX_MAX)
                .onStart(() -> cast(Spellcaster.Spell.SUMMON_VEX))
                .onTelegraph(elapsed -> world.spawnParticle(Particle.END_ROD, body.getLocation().add(0, 2.2, 0), 4, 0.4, 0.3, 0.4, 0.02))
                .onFire(() -> callVexes(VEX_COUNT))
                .onEnd(() -> cast(Spellcaster.Spell.NONE))
                .onCancel(() -> cast(Spellcaster.Spell.NONE));
        pattern("cross", "십자 송곳니").fromPhase(2).weight(3).cooldown(140).glow(BossPattern.BIG).big()
                .sound(Sound.ENTITY_ILLUSIONER_PREPARE_BLINDNESS, 0.8f)
                .onStart(this::markCross)
                .onFire(this::biteCross)
                .onEnd(() -> cast(Spellcaster.Spell.NONE))
                .onCancel(() -> cast(Spellcaster.Spell.NONE));
        pattern("wave", "송곳니 파도").fromPhase(3).weight(4).cooldown(320).glow(BossPattern.BIG).big()
                .sound(Sound.ENTITY_EVOKER_PREPARE_WOLOLO, 0.6f)
                .telegraph(WAVE_FIRST_WARNING).repeatTelegraph(WAVE_NEXT_WARNING)
                .repeats(() -> {
                    waveRound = 0;
                    return WAVE_ROUNDS;
                })
                .onStart(this::markWave)
                .onFire(this::biteWave)
                .onEnd(() -> cast(Spellcaster.Spell.NONE))
                .onCancel(() -> cast(Spellcaster.Spell.NONE));
    }

    @Override
    void onIdle() {
        if (age % 10 == 0) {
            Player target = nearest();
            if (target != null) {
                keepRange(target, RANGE_NEAR, RANGE_FAR);
            }
        }
    }

    /** Raises or lowers the evoker's arms. */
    private void cast(Spellcaster.Spell spell) {
        if (body instanceof Evoker evoker && evoker.isValid()) {
            evoker.setSpell(spell);
        }
    }

    // ---- 송곳니 줄 ------------------------------------------------------------------------

    private void aim() {
        Location from = body.getLocation();
        Vector direction = valid(focus) ? flatDirection(from, focus.getLocation()) : facing();
        face(direction);
        line.aim(from, direction, LINE_RANGE);
    }

    private void biteLine() {
        Location from = line.from.clone();
        Vector direction = line.direction.clone();
        double length = line.length;
        clearLine();
        for (double d = 1; d <= length; d += FANG_SPACING) {
            fangs(from.clone().add(direction.clone().multiply(d)));
        }
        world.playSound(from, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1.4f, 1f);
        for (Player player : along(from, direction, length, LINE_WIDTH / 2)) {
            hurt(player, LINE_DAMAGE);
        }
    }

    private void clearLine() {
        if (line != null) {
            line.remove();
            line = null;
        }
    }

    // ---- 송곳니 원 ------------------------------------------------------------------------

    private void biteRing(Location at) {
        world.playSound(at, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1.4f, 0.9f);
        fangs(at);
        for (double radius = RING_RADIUS / 2; radius <= RING_RADIUS; radius += RING_RADIUS / 2) {
            int count = (int) Math.ceil(Math.PI * 2 * radius / FANG_SPACING);
            for (int i = 0; i < count; i++) {
                double angle = Math.PI * 2 * i / count;
                fangs(at.clone().add(Math.cos(angle) * radius * 0.9, 0, Math.sin(angle) * radius * 0.9));
            }
        }
    }

    // ---- 벡스 ----------------------------------------------------------------------------

    private int liveVexes() {
        vexes.removeIf(vex -> !vex.isValid());
        return vexes.size();
    }

    private void callVexes(int count) {
        world.playSound(body.getLocation(), Sound.ENTITY_EVOKER_CAST_SPELL, 1.4f, 1f);
        for (int i = 0; i < count && liveVexes() < VEX_MAX; i++) {
            Location at = body.getLocation().add(random.nextDouble() * 3 - 1.5, 1.2, random.nextDouble() * 3 - 1.5);
            // Bound to the middle of the room, so one that loses its target drifts back there and not through a wall.
            Vex vex = summon(Vex.class, at, "벡스", VEX_HEALTH, VEX_DAMAGE, mob -> mob.setBound(center()));
            if (vex == null) {
                return;
            }
            vexes.add(vex);
            world.spawnParticle(Particle.POOF, vex.getLocation(), 8, 0.2, 0.2, 0.2, 0.02);
        }
    }

    // ---- 십자 송곳니 ----------------------------------------------------------------------

    /** Teleports away from the players and marks the two arms of the cross through the new spot. */
    private void markCross() {
        world.spawnParticle(Particle.WITCH, body.getLocation().add(0, 1, 0), 30, 0.3, 0.8, 0.3, 0.1);
        teleportBody(spotAwayFromPlayers(6, 3));
        world.spawnParticle(Particle.WITCH, body.getLocation().add(0, 1, 0), 30, 0.3, 0.8, 0.3, 0.1);
        world.playSound(body.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.8f);
        cast(Spellcaster.Spell.FANGS);
        crossAt = onFloor(body.getLocation());
        Location middle = center();
        double half = (Room.SIZE - 2) / 2.0;
        rect(new Location(world, middle.getX(), floorY(), crossAt.getZ()), half, CROSS_HALF_WIDTH, telegraphLength(),
                BossFx.DANGER, BossFx.RED, true);
        rect(new Location(world, crossAt.getX(), floorY(), middle.getZ()), CROSS_HALF_WIDTH, half, telegraphLength(),
                BossFx.DANGER, BossFx.RED, true);
    }

    private void biteCross() {
        Location at = crossAt;
        if (at == null) {
            return;
        }
        Location middle = center();
        double half = (Room.SIZE - 2) / 2.0;
        for (double d = -half + 0.6; d < half; d += FANG_SPACING) {
            fangs(new Location(world, middle.getX() + d, floorY(), at.getZ()));
            fangs(new Location(world, at.getX(), floorY(), middle.getZ() + d));
        }
        world.playSound(at, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1.6f, 0.8f);
        for (Player player : targets()) {
            Location feet = player.getLocation();
            boolean onArm = Math.abs(feet.getX() - at.getX()) <= CROSS_HALF_WIDTH || Math.abs(feet.getZ() - at.getZ()) <= CROSS_HALF_WIDTH;
            if (onArm && Math.abs(feet.getY() - floorY()) < 3) {
                hurt(player, CROSS_DAMAGE);
            }
        }
    }

    // ---- 송곳니 파도 ----------------------------------------------------------------------

    private double cellSize() {
        return (Room.SIZE - 2) / (double) WAVE_CELLS;
    }

    private int cellOf(Location at) {
        int x = Math.clamp((int) Math.floor((at.getX() - room.origin.getX() - 1) / cellSize()), 0, WAVE_CELLS - 1);
        int z = Math.clamp((int) Math.floor((at.getZ() - room.origin.getZ() - 1) / cellSize()), 0, WAVE_CELLS - 1);
        return x * WAVE_CELLS + z;
    }

    private Location cellCenter(int cell) {
        return new Location(world, room.origin.getX() + 1 + (cell / WAVE_CELLS + 0.5) * cellSize(), floorY(),
                room.origin.getZ() + 1 + (cell % WAVE_CELLS + 0.5) * cellSize());
    }

    /** A cell next to the given one (or that cell itself), so the way to safety is never across the room. */
    private int cellNear(int cell) {
        int x = Math.clamp(cell / WAVE_CELLS + random.nextInt(3) - 1, 0, WAVE_CELLS - 1);
        int z = Math.clamp(cell % WAVE_CELLS + random.nextInt(3) - 1, 0, WAVE_CELLS - 1);
        return x * WAVE_CELLS + z;
    }

    /**
     * Chooses and shows the safe cells of the next wave. The first round puts one next to each of up to two
     * players; later rounds move the first one to a neighbouring cell and sometimes keep a second.
     */
    private void markWave() {
        cast(Spellcaster.Spell.FANGS);
        List<Integer> next = new ArrayList<>();
        if (waveRound == 0 || safeCells.isEmpty()) {
            List<Player> targets = targets();
            for (int i = 0; i < Math.min(2, targets.size()); i++) {
                next.add(cellNear(cellOf(targets.get(i).getLocation())));
            }
            if (next.isEmpty()) {
                next.add(random.nextInt(WAVE_CELLS * WAVE_CELLS));
            }
        } else {
            next.add(cellNear(safeCells.getFirst()));
            if (random.nextBoolean()) {
                next.add(cellNear(safeCells.getLast()));
            }
        }
        safeCells.clear();
        for (int cell : next) {
            if (!safeCells.contains(cell)) {
                safeCells.add(cell);
                safeZone(cellCenter(cell), cellSize() / 2, cellSize() / 2, telegraphLength());
            }
        }
        waveRound++;
    }

    private void biteWave() {
        double size = cellSize();
        for (int cell = 0; cell < WAVE_CELLS * WAVE_CELLS; cell++) {
            if (safeCells.contains(cell)) {
                continue;
            }
            Location middle = cellCenter(cell);
            for (int i = 0; i < WAVE_FANGS_PER_CELL; i++) {
                fangs(middle.clone().add((random.nextDouble() - 0.5) * size * 0.8, 0, (random.nextDouble() - 0.5) * size * 0.8));
            }
        }
        world.playSound(center(), Sound.ENTITY_EVOKER_FANGS_ATTACK, 2f, 0.7f);
        for (Player player : targets()) {
            if (!safeCells.contains(cellOf(player.getLocation()))) {
                hurt(player, WAVE_DAMAGE);
            }
        }
        if (awakened && waveRound < WAVE_ROUNDS) {
            callVexes(WAVE_VEXES);
        }
    }
}
