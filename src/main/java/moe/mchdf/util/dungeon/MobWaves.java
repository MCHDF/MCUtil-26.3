package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * The fight of a combat room: the waves planned by {@link MobPlanner} come one after the other, each
 * announced at the room's spawn markers a second before it appears, and the room is won when the last one
 * is dead. While a wave is out, mobs that left the room or got stuck are put back on a marker.
 */
final class MobWaves implements RoomHandler {

    /** From a wave's death to the next wave: 2 seconds of quiet, then the 1-second warning. */
    private static final int GAP_TICKS = 40;
    private static final int WARNING_TICKS = 20;
    /** Markers this close to a player are not used. */
    private static final double MARKER_CLEARANCE = 4;
    /** A mob that has not moved half a block for this long, with no player in sight, goes back to a marker. */
    private static final int STUCK_TICKS = 160;
    private static final double STUCK_DISTANCE = 0.5;
    /** After this long without damage the last mobs glow. */
    private static final int GLOW_TICKS = 300;
    private static final int GLOW_MOBS = 2;

    private final MobModule module;
    private final DungeonApi api;

    MobWaves(MobModule module) {
        this.module = module;
        this.api = module.api;
    }

    @Override
    public void fightStart(DungeonRun run, Room room, List<Player> players) {
        int extra = 0;
        for (Player player : players) {
            PlayerState state = api.state(player);
            if (state != null) {
                extra = Math.max(extra, (int) Math.round(state.stats.raw(Stats.Stat.EXTRA_WAVES)));
            }
        }
        MobFight fight = MobPlanner.plan(api.random(), run, room, extra);
        room.data.put(MobFight.KEY, fight);
        room.waves = fight.waves.size();
        room.wave = 0;
        announce(fight, room, players, Bukkit.getCurrentTick());
    }

    @Override
    public boolean fightTick(DungeonRun run, Room room, List<Player> players, int tick) {
        MobFight fight = module.fight(room);
        if (fight == null || room.origin == null) {
            return true;
        }
        int now = Bukkit.getCurrentTick();
        room.mobs.removeIf(mob -> !mob.isValid() || mob.isDead());
        switch (fight.phase) {
            case WARNING -> {
                if (now - fight.phaseTick >= WARNING_TICKS) {
                    spawnWave(run, room, fight, players, now);
                } else {
                    showWarning(fight, false);
                }
            }
            case ACTIVE -> {
                if (!room.mobs.isEmpty()) {
                    keepInPlay(run, room, fight, now);
                } else if (!module.pending(room, now)) {
                    if (fight.lastWave()) {
                        module.drops.roomCleared(run, room, fight);
                        return true;
                    }
                    fight.phase = MobFight.Phase.GAP;
                    fight.phaseTick = now;
                }
            }
            case GAP -> {
                if (now - fight.phaseTick >= GAP_TICKS) {
                    fight.index++;
                    announce(fight, room, players, now);
                }
            }
        }
        return false;
    }

    @Override
    public void removed(DungeonRun run, Room room) {
        module.forgetRoom(run, room);
    }

    // ---- waves --------------------------------------------------------------------------

    /** Chooses where the wave will appear and starts the one-second warning there. */
    private void announce(MobFight fight, Room room, List<Player> players, int now) {
        fight.phase = MobFight.Phase.WARNING;
        fight.phaseTick = now;
        fight.spots.clear();
        List<Location> markers = new ArrayList<>(room.markers);
        if (markers.isEmpty()) {
            markers.add(room.center());
        }
        Collections.shuffle(markers, api.random());
        for (Location marker : markers) {
            if (clearance(marker, players) >= MARKER_CLEARANCE * MARKER_CLEARANCE) {
                fight.spots.add(marker);
            }
        }
        if (fight.spots.isEmpty()) {
            // Players stand on every marker: the ones farthest from them will have to do.
            markers.sort(Comparator.comparingDouble((Location marker) -> clearance(marker, players)).reversed());
            fight.spots.addAll(markers.subList(0, Math.max(1, markers.size() / 2)));
        }
        showWarning(fight, true);
    }

    /** Squared distance from the marker to the nearest player. */
    private static double clearance(Location marker, List<Player> players) {
        double nearest = Double.MAX_VALUE;
        for (Player player : players) {
            if (player.getWorld().equals(marker.getWorld())) {
                nearest = Math.min(nearest, player.getLocation().distanceSquared(marker));
            }
        }
        return nearest;
    }

    private void showWarning(MobFight fight, boolean sound) {
        int mobs = fight.waves.get(fight.index).size();
        for (int i = 0; i < Math.min(mobs, fight.spots.size()); i++) {
            Location spot = fight.spots.get(i);
            World world = spot.getWorld();
            world.spawnParticle(Particle.WITCH, spot.clone().add(0, 0.5, 0), 14, 0.3, 0.5, 0.3, 0.02);
            world.spawnParticle(Particle.SMOKE, spot.clone().add(0, 0.2, 0), 8, 0.3, 0.1, 0.3, 0.01);
            if (sound) {
                world.playSound(spot, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.7f, 1.2f);
            }
        }
    }

    private void spawnWave(DungeonRun run, Room room, MobFight fight, List<Player> players, int now) {
        fight.phase = MobFight.Phase.ACTIVE;
        fight.phaseTick = now;
        fight.lastDamageTick = now;
        room.wave = fight.index + 1;
        room.waveStartTick = now;
        Random random = api.random();
        List<MobFight.Planned> wave = fight.waves.get(fight.index);
        for (int i = 0; i < wave.size(); i++) {
            MobFight.Planned planned = wave.get(i);
            if (room.mobs.size() + planned.kind.heads() > MobPlanner.aliveCap(run) || fight.spots.isEmpty()) {
                // Too crowded: the mob stays away and its silver joins the leftovers.
                fight.pool += planned.silver;
                continue;
            }
            Location at = fight.spots.get(i % fight.spots.size()).clone()
                    .add(random.nextDouble() * 0.6 - 0.3, 0, random.nextDouble() * 0.6 - 0.3);
            module.spawner.spawnKind(run, room, at, planned.kind, planned.elite, planned.silver, true, true);
            at.getWorld().spawnParticle(Particle.POOF, at.clone().add(0, 0.5, 0), 8, 0.3, 0.5, 0.3, 0.02);
        }
        if (fight.waves.size() > 1) {
            Component text = Component.text("웨이브 " + room.wave + "/" + fight.waves.size(), NamedTextColor.YELLOW);
            players.forEach(player -> player.sendActionBar(text));
        }
    }

    // ---- safety -------------------------------------------------------------------------

    /** Puts strays and stuck mobs back, keeps everyone aimed at a player and shows where the last mobs hide. */
    private void keepInPlay(DungeonRun run, Room room, MobFight fight, int now) {
        List<Player> fighters = module.fighters(run, room);
        boolean glow = now - fight.lastDamageTick >= GLOW_TICKS && room.mobs.size() <= GLOW_MOBS;
        for (LivingEntity mob : List.copyOf(room.mobs)) {
            MobData data = module.data(mob);
            Location here = mob.getLocation();
            if (glow && !mob.isGlowing()) {
                mob.setGlowing(true);
            }
            if (mob.isInsideVehicle()) {
                continue;
            }
            if (!room.contains(here)) {
                backToMarker(room, mob, here);
                continue;
            }
            if (data == null) {
                continue;
            }
            if (data.lastSpot == null || !here.getWorld().equals(data.lastSpot.getWorld())
                    || here.distanceSquared(data.lastSpot) > STUCK_DISTANCE * STUCK_DISTANCE) {
                data.lastSpot = here;
                data.lastMoved = now;
            } else if (now - data.lastMoved >= STUCK_TICKS && !data.frozen) {
                data.lastMoved = now;
                if (fighters.stream().noneMatch(mob::hasLineOfSight)) {
                    backToMarker(room, mob, here);
                    continue;
                }
            }
            if (mob instanceof Mob creature && creature.getTarget() == null && !data.has(MobKind.Trait.HEALER)) {
                Player target = module.nearest(run, room, here, 64);
                if (target != null) {
                    creature.setTarget(target);
                }
            }
        }
    }

    private void backToMarker(Room room, LivingEntity mob, Location from) {
        Location best = null;
        for (Location marker : room.markers) {
            if (best == null || marker.distanceSquared(from) < best.distanceSquared(from)) {
                best = marker;
            }
        }
        module.teleport(mob, best == null ? room.center() : best.clone());
        MobData data = module.data(mob);
        if (data != null) {
            data.lastSpot = null;
        }
    }
}
