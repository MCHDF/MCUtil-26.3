package moe.mchdf.util.dungeon;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import org.bukkit.Bukkit;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The way into secret rooms. The doorway on the neighbouring room's side is filled with the cracked variant of
 * the wall block ({@link Room#hidden}); three melee hits at least 0.4 seconds apart, one arrow, bolt or
 * trident, or a bomb's blast break it open. A wall holds while its room has a fight still to win, so it is no
 * way out of one. How loudly the wall gives itself away depends on the depth zone.
 */
final class CoreSecrets implements Listener {

    static final int HITS_TO_OPEN = 3;
    /** Ticks between two melee hits that both count (0.4 seconds). */
    static final int HIT_GAP = 8;
    /** Core ticks (10 game ticks each) between two hint puffs: 3 seconds. */
    static final int HINT_PERIOD = 6;
    /** Deeper than the middle zone the hint is only shown to players this close. */
    static final double FAINT_HINT_RANGE = 8;
    /** How long a wall found with 탐지의 종 glows: 60 seconds. */
    static final int REVEAL_TICKS = 1200;
    /** How long the line from the bell's ringer to each wall shows. */
    static final int REVEAL_LINE_TICKS = 40;
    private static final Color REVEAL_GLOW = Color.fromRGB(0xD67BFF);

    private static final Particle.DustOptions DUST = new Particle.DustOptions(Color.fromRGB(170, 170, 170), 1.1f);
    private static final Particle.DustOptions FAINT_DUST = new Particle.DustOptions(Color.fromRGB(120, 120, 120), 0.5f);

    private final DungeonManager manager;

    CoreSecrets(DungeonManager manager) {
        this.manager = manager;
    }

    /** Whether the wall on that side of the room gives way right now. */
    private static boolean gives(DungeonRun run, Room room) {
        if (run.busy || room.state == Room.State.FIGHTING) {
            return false;
        }
        boolean fightRoom = room.type == RoomType.COMBAT || room.type == RoomType.BOSS;
        return !fightRoom || room.state == Room.State.CLEARED;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHit(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.LEFT_CLICK_BLOCK || block == null || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        DungeonRun run = manager.run(player);
        if (run == null || manager.isDown(player) || block.getType() != RoomBuilder.hiddenDoor(run.floor)) {
            return;
        }
        Room room = run.roomAt(block.getLocation());
        Dir dir = room == null ? null : RoomBuilder.doorAt(room, block);
        if (dir == null || !room.hidden.contains(dir)) {
            return;
        }
        int now = manager.now();
        if (now - room.lastSecretHitTick < HIT_GAP) {
            return;
        }
        room.lastSecretHitTick = now;
        Location at = block.getLocation().add(0.5, 0.5, 0.5);
        if (!gives(run, room)) {
            block.getWorld().playSound(Sound.sound(Key.key("block.stone.hit"), Sound.Source.BLOCK, 0.8f, 0.5f),
                    at.getX(), at.getY(), at.getZ());
            return;
        }
        int hits = room.secretHits.merge(dir, 1, Integer::sum);
        if (hits >= HITS_TO_OPEN) {
            open(run, room, dir);
        } else {
            block.getWorld().playSound(Sound.sound(Key.key("block.stone.break"), Sound.Source.BLOCK, 0.8f, 0.7f + 0.2f * hits),
                    at.getX(), at.getY(), at.getZ());
            block.getWorld().spawnParticle(Particle.BLOCK, at, 12, 0.3, 0.3, 0.3, block.getBlockData());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onProjectile(ProjectileHitEvent event) {
        Block block = event.getHitBlock();
        if (block == null || !(event.getEntity() instanceof AbstractArrow arrow)
                || !(arrow.getShooter() instanceof Player player)) {
            return;
        }
        DungeonRun run = manager.run(player);
        if (run == null || block.getType() != RoomBuilder.hiddenDoor(run.floor)) {
            return;
        }
        Room room = run.roomAt(block.getLocation());
        Dir dir = room == null ? null : RoomBuilder.doorAt(room, block);
        if (dir == null || !room.hidden.contains(dir) || !gives(run, room)) {
            return;
        }
        open(run, room, dir);
        // A thrown trident still has to fly back; an arrow would be left hanging in the air.
        if (!(arrow instanceof Trident)) {
            arrow.remove();
        }
    }

    /** Opens every hidden doorway of the entry's floors within {@code radius} of the location. */
    boolean crack(Location at, double radius) {
        boolean opened = false;
        for (DungeonRun run : manager.activeRuns()) {
            for (Room room : run.rooms) {
                for (Dir dir : List.copyOf(room.hidden)) {
                    Location door = RoomBuilder.doorCenter(room, dir);
                    // The doorway is three blocks wide: one block of slack reaches its edge.
                    if (door.getWorld().equals(at.getWorld()) && door.distance(at) <= radius + 1 && gives(run, room)) {
                        open(run, room, dir);
                        opened = true;
                    }
                }
            }
        }
        return opened;
    }

    /**
     * 탐지의 종: every cracked wall of the entry's current floor glows through the walls for a minute, a violet
     * line points to it from the player for a moment, and the secret room behind it shows on the minimap.
     */
    int reveal(DungeonRun run, Player player) {
        int found = 0;
        Location from = player.getLocation().add(0, 1.2, 0);
        for (Room room : run.rooms) {
            for (Dir dir : List.copyOf(room.hidden)) {
                found++;
                if (reveal(run, room, dir)) {
                    DisplayFx.beam(from, RoomBuilder.doorCenter(room, dir), Material.AMETHYST_BLOCK, REVEAL_GLOW, 0.06f,
                            REVEAL_LINE_TICKS);
                }
            }
        }
        return found;
    }

    /** Lets the cracked wall on that side of the room glow for a minute and shows the room behind it. False if it does already. */
    private boolean reveal(DungeonRun run, Room room, Dir dir) {
        Room other = FloorPlan.at(run.rooms, room.gx + dir.dx, room.gz + dir.dz);
        if (other != null) {
            other.revealed = true;
        }
        if (room.revealMarkers.containsKey(dir)) {
            return false;
        }
        List<Entity> markers = new ArrayList<>();
        for (Block block : RoomBuilder.doorBlocks(room, dir)) {
            if (block.getType() != RoomBuilder.hiddenDoor(run.floor)) {
                continue;
            }
            BlockDisplay glow = block.getWorld().spawn(block.getLocation(), BlockDisplay.class, display -> {
                display.setPersistent(false);
                display.setBlock(block.getBlockData());
                display.setTransformation(new Transformation(new Vector3f(-0.01f, -0.01f, -0.01f),
                        new Quaternionf(), new Vector3f(1.02f, 1.02f, 1.02f), new Quaternionf()));
                display.setBrightness(new Display.Brightness(15, 15));
                display.setGlowing(true);
                display.setGlowColorOverride(REVEAL_GLOW);
            });
            markers.add(glow);
            room.entities.add(glow);
        }
        room.revealMarkers.put(dir, markers);
        Location door = RoomBuilder.doorCenter(room, dir);
        door.getWorld().spawnParticle(Particle.END_ROD, door, 20, 0.8, 0.8, 0.8, 0.02);
        Bukkit.getScheduler().runTaskLater(manager.plugin(), () -> unmark(room, dir), REVEAL_TICKS);
        return true;
    }

    /** Takes the glow off a wall: it opened, or its minute is up. */
    private static void unmark(Room room, Dir dir) {
        List<Entity> markers = room.revealMarkers.remove(dir);
        if (markers != null) {
            for (Entity marker : markers) {
                room.entities.remove(marker);
                marker.remove();
            }
        }
    }

    private void open(DungeonRun run, Room room, Dir dir) {
        if (!room.hidden.remove(dir)) {
            return;
        }
        unmark(room, dir);
        room.secretHits.remove(dir);
        Material wall = RoomBuilder.hiddenDoor(run.floor);
        RoomBuilder.fillDoor(room, dir, Material.AIR);
        Location at = RoomBuilder.doorCenter(room, dir);
        World world = at.getWorld();
        world.spawnParticle(Particle.BLOCK, at, 60, 0.8, 0.8, 0.8, wall.createBlockData());
        world.playSound(Sound.sound(Key.key("block.stone.break"), Sound.Source.BLOCK, 1.2f, 0.6f), at.getX(), at.getY(), at.getZ());
        Sound found = Sound.sound(Key.key("block.amethyst_block.chime"), Sound.Source.MASTER, 1f, 0.8f);
        for (Player member : manager.players(run)) {
            member.playSound(found, Sound.Emitter.self());
            manager.info(member, "비밀 방을 찾았어요");
        }
    }

    /**
     * The hint, every three seconds: dust anyone can see in the shallow zone, nothing in the middle zone, and
     * deeper a faint puff shown only to players within eight blocks.
     */
    void tick(DungeonRun run, int coreTick) {
        if (coreTick % HINT_PERIOD != 0) {
            return;
        }
        Depth.Zone zone = Depth.zone(run.depth);
        if (zone == Depth.Zone.MIDDLE) {
            return;
        }
        Random random = manager.random();
        for (Room room : run.rooms) {
            for (Dir dir : room.hidden) {
                Location door = RoomBuilder.doorCenter(room, dir);
                // Just inside the room, somewhere on the face of the three-by-three doorway.
                Location at = door.clone().add(-dir.dx * 0.6, 0, -dir.dz * 0.6);
                double along = random.nextDouble() * 2.4 - 1.2;
                at.add(dir.dx == 0 ? along : 0, random.nextDouble() * 2.4 - 1.2, dir.dz == 0 ? along : 0);
                if (zone == Depth.Zone.SHALLOW) {
                    at.getWorld().spawnParticle(Particle.DUST, at, 6, 0.4, 0.4, 0.4, 0, DUST);
                    continue;
                }
                for (Player player : manager.alive(run)) {
                    if (player.getWorld().equals(door.getWorld())
                            && player.getLocation().distanceSquared(door) <= FAINT_HINT_RANGE * FAINT_HINT_RANGE) {
                        player.spawnParticle(Particle.DUST, at, 2, 0.3, 0.3, 0.3, 0, FAINT_DUST);
                    }
                }
            }
        }
    }
}
