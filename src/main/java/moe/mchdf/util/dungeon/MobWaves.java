package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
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

    /** Key in {@link Room#data} of a fight that was planned before it began, because somebody looked in. */
    private static final String PLAN = "mob:plan";

    private record Plan(MobFight fight, int extraWaves) {
    }

    private final MobModule module;
    private final DungeonApi api;

    MobWaves(MobModule module) {
        this.module = module;
        this.api = module.api;
    }

    @Override
    public void fightStart(DungeonRun run, Room room, List<Player> players) {
        int extra = extraWaves(players);
        MobFight fight = plan(run, room, extra);
        room.data.remove(PLAN);
        room.data.put(MobFight.KEY, fight);
        room.waves = fight.waves.size();
        room.wave = 0;
        if (fight.waves.size() > 1) {
            fight.bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        }
        announce(fight, room, players, Bukkit.getCurrentTick());
        updateBar(run, room, fight);
    }

    private int extraWaves(List<Player> players) {
        int extra = 0;
        for (Player player : players) {
            PlayerState state = api.state(player);
            if (state != null) {
                extra = Math.max(extra, (int) Math.round(state.stats.raw(Stats.Stat.EXTRA_WAVES)));
            }
        }
        return extra;
    }

    /** The room's fight: as it was seen before, unless the party has changed since. */
    private MobFight plan(DungeonRun run, Room room, int extraWaves) {
        if (room.data.get(PLAN) instanceof Plan plan && plan.extraWaves == extraWaves
                && plan.fight.plannedParty == run.partySize) {
            return plan.fight;
        }
        return MobPlanner.plan(api.random(), run, room, extraWaves);
    }

    /** The first wave of a fight that has not begun, on the room's spawn markers. The fight will be this one. */
    List<Services.WaitingMob> waiting(DungeonRun run, Room room) {
        int extra = extraWaves(api.alive(run));
        MobFight fight = plan(run, room, extra);
        room.data.put(PLAN, new Plan(fight, extra));
        List<Services.WaitingMob> mobs = new ArrayList<>();
        int place = 0;
        List<Location> markers = room.markers.isEmpty() ? List.of(room.center()) : room.markers;
        for (MobFight.Planned planned : fight.waves.getFirst()) {
            Location at = markers.get(place++ % markers.size());
            EntityType type = MobSpawner.entityType(planned.kind.type);
            for (int i = 0; i < planned.kind.bodies(); i++) {
                mobs.add(new Services.WaitingMob(type, planned.elite, at.clone().add(0.7 * (i % 2), 0, 0.7 * (i / 2))));
            }
        }
        return mobs;
    }

    /**
     * The waves' bar: "웨이브 2/3 · 남은 적 4", filled by how far the room has come: the waves already beaten
     * and the share of the current wave that is dead. Shown to the entry's players while the fight runs, but not
     * to those with the MCUtil mod, which has a line of its own ({@link ModHud}).
     */
    private void updateBar(DungeonRun run, Room room, MobFight fight) {
        BossBar bar = fight.bar;
        if (bar == null) {
            return;
        }
        int total = fight.waves.size();
        double done;
        Component name;
        switch (fight.phase) {
            case ACTIVE -> {
                int alive = room.mobs.size();
                double dead = fight.spawned <= 0 ? 0 : Math.clamp(1 - (double) alive / fight.spawned, 0, 1);
                done = fight.index + dead;
                name = Component.text("웨이브 " + (fight.index + 1) + "/" + total, NamedTextColor.YELLOW)
                        .append(Component.text(" · 남은 적 " + alive, NamedTextColor.WHITE));
            }
            case GAP -> {
                done = fight.index + 1;
                name = Component.text("웨이브 " + (fight.index + 1) + "/" + total + " 정리 · 다음 웨이브 준비 중",
                        NamedTextColor.YELLOW);
            }
            default -> {
                done = fight.index;
                name = Component.text("웨이브 " + (fight.index + 1) + "/" + total + " · 몹이 나타나요", NamedTextColor.GOLD);
            }
        }
        bar.name(name);
        bar.progress((float) Math.clamp(done / total, 0, 1));
        java.util.List<Player> players = api.players(run);
        for (Player viewer : new java.util.ArrayList<>(fight.viewers)) {
            if (!players.contains(viewer) || !viewer.isOnline() || ModLink.has(viewer)) {
                viewer.hideBossBar(bar);
                fight.viewers.remove(viewer);
            }
        }
        for (Player player : players) {
            if (!ModLink.has(player) && fight.viewers.add(player)) {
                player.showBossBar(bar);
            }
        }
    }

    private static void hideBar(MobFight fight) {
        if (fight.bar != null) {
            for (Player viewer : fight.viewers) {
                viewer.hideBossBar(fight.bar);
            }
            fight.viewers.clear();
            fight.bar = null;
        }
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
                        hideBar(fight);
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
        updateBar(run, room, fight);
        return false;
    }

    @Override
    public void removed(DungeonRun run, Room room) {
        MobFight fight = module.fight(room);
        if (fight != null) {
            hideBar(fight);
        }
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
        fight.spawned = Math.max(1, room.mobs.size());
        if (fight.waves.size() > 1) {
            Component text = Component.text("웨이브 " + room.wave + "/" + fight.waves.size(), NamedTextColor.YELLOW);
            players.stream().filter(player -> !ModLink.has(player)).forEach(player -> player.sendActionBar(text));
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
