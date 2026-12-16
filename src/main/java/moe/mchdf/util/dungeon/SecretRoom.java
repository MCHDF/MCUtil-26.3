package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What one secret room holds and does, by kind. The room is laid out around its centre and turned towards
 * its entrance: positions are given as (steps to the side, steps towards the door, height above the room's
 * floor level).
 *
 * The shared furniture (labels, click boxes, decoration) is spawned by {@link #furnish()} from the room's
 * current state, so it can be put up again if its entities were dropped with an unloaded chunk.
 */
abstract class SecretRoom {

    /** Key of the room's logic in {@link Room#data}. */
    static final String DATA_KEY = "secret:room";

    static final Component USED = Component.text("이미 썼어요", NamedTextColor.GRAY);

    /** How far from its middle a kind places blocks at most. */
    private static final int REACH = 3;

    final SecretModule module;
    final DungeonApi api;
    final DungeonRun run;
    final Room room;
    final SecretKind kind;
    final World world;
    /** The side the entrance is on; everything faces it. */
    final Dir door;
    /**
     * The block everything is laid out around (room coordinates): the middle of the room, or where the template
     * marked this kind ({@link RoomSpot#of(SecretKind)}). {@code midY} is how far above the floor it stands.
     */
    private final int midX;
    private final int midY;
    private final int midZ;
    /** Depth the room was built at: its prices, chances and scaling. */
    final int depth;
    final Depth.Zone zone;
    /** Tells this room from every other of the entry, for pick keys. */
    final String key;
    /** The room has been taken down; delayed tasks stop here. */
    boolean gone;

    /** The player whose choice window of this room's object is open, and nobody else may use it meanwhile. */
    private @Nullable UUID user;
    private String userName = "";

    private final List<Entity> props = new ArrayList<>();
    private final Map<UUID, TextDisplay> notes = new HashMap<>();

    SecretRoom(SecretModule module, DungeonRun run, Room room, SecretKind kind) {
        this.module = module;
        this.api = module.api;
        this.run = run;
        this.room = room;
        this.kind = kind;
        this.world = room.origin.getWorld();
        this.door = room.doors.isEmpty() ? Dir.SOUTH : room.doors.iterator().next();
        RoomSpot mark = RoomSpot.of(kind);
        Location marked = mark == null ? null : room.marked(mark);
        if (marked == null) {
            this.midX = Room.SIZE / 2;
            this.midY = 0;
            this.midZ = Room.SIZE / 2;
        } else {
            // Far enough from the walls for the widest layout.
            this.midX = Math.clamp(marked.getBlockX() - room.origin.getBlockX(), 1 + REACH, Room.SIZE - 2 - REACH);
            this.midY = marked.getBlockY() - room.origin.getBlockY() - 1;
            this.midZ = Math.clamp(marked.getBlockZ() - room.origin.getBlockZ(), 1 + REACH, Room.SIZE - 2 - REACH);
        }
        this.depth = Math.max(1, run.depth);
        this.zone = Depth.zone(depth);
        this.key = depth + "_" + room.gx + "_" + room.gz;
    }

    // ---- what a kind provides -------------------------------------------------------------

    /** Places the room's few blocks. Called once. */
    abstract void placeBlocks();

    /** Spawns the shared entities for the room's current state. */
    abstract void furnish();

    /** Brings the shared labels up to date with the room's state. */
    abstract void refresh();

    /** A right-click on one of the room's objects by a player of the entry who is on their feet. */
    abstract void click(Player player, int object);

    void tick(List<Player> inside, int now) {
    }

    void menuClick(Player player, int option) {
    }

    /** Forget records and running animations; the entities are removed by the core. */
    void cleanup() {
    }

    /** What only this player reads above the object ("이미 썼어요"), or null. */
    @Nullable Component personalNote(Player player) {
        return null;
    }

    Location noteSpot() {
        return spot(0, 0, 2.3);
    }

    // ---- driven by the module -------------------------------------------------------------

    final void tickRoom(List<Player> inside, int now) {
        if (user != null) {
            Player player = Bukkit.getPlayer(user);
            if (player == null || !(player.getOpenInventory().getTopInventory().getHolder(false) instanceof SecretMenu menu)
                    || menu.room != this) {
                release();
            }
        }
        if (!inside.isEmpty()) {
            boolean broken = false;
            for (Entity prop : props) {
                broken |= !prop.isValid();
            }
            if (broken) {
                clearProps();
                furnish();
            }
            for (Player player : inside) {
                showNote(player);
            }
        }
        tick(inside, now);
    }

    final void menuClosed(Player player) {
        if (player.getUniqueId().equals(user)) {
            release();
        }
    }

    /** Closes the player's window of this room once the click that asked for it is over. */
    final void close(Player player) {
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof SecretMenu menu && menu.room == this) {
                player.closeInventory();
            }
        });
    }

    final void remove() {
        gone = true;
        cleanup();
        props.clear();
        notes.clear();
    }

    // ---- one user at a time ---------------------------------------------------------------

    /** Whether somebody else has the object's window open; tells the player if so. */
    final boolean lockedFor(Player player) {
        if (user == null || user.equals(player.getUniqueId())) {
            return false;
        }
        module.deny(player, userName + " 님이 사용 중이에요.");
        return true;
    }

    final void lock(Player player) {
        user = player.getUniqueId();
        userName = player.getName();
        refresh();
    }

    private void release() {
        user = null;
        refresh();
    }

    /** The shared label of an object with a choice window: its title, or who is using it. */
    final Component windowLabel(String title, String hint) {
        return user == null ? title(title, hint) : inUse(userName);
    }

    // ---- positions ------------------------------------------------------------------------

    final Block block(int side, int toDoor, int y) {
        return world.getBlockAt(room.origin.getBlockX() + midX - door.dz * side + door.dx * toDoor,
                room.origin.getBlockY() + midY + y, room.origin.getBlockZ() + midZ + door.dx * side + door.dz * toDoor);
    }

    /** A point of the room, looking at the door. */
    final Location spot(double side, double toDoor, double y) {
        Location at = room.origin.clone().add(midX + 0.5 - door.dz * side + door.dx * toDoor, midY + y,
                midZ + 0.5 + door.dx * side + door.dz * toDoor);
        at.setYaw((float) Math.toDegrees(Math.atan2(-door.dx, door.dz)));
        at.setPitch(0);
        return at;
    }

    // ---- entities -------------------------------------------------------------------------

    private <T extends Entity> T prop(T entity) {
        props.add(entity);
        return api.track(room, entity);
    }

    private void clearProps() {
        for (Entity prop : props) {
            module.unregister(prop);
            prop.remove();
        }
        props.clear();
    }

    /** A floating text everybody sees. */
    final TextDisplay label(Location at, Component text) {
        return prop(text(at, text, true));
    }

    private TextDisplay text(Location at, Component text, boolean visible) {
        return world.spawn(at, TextDisplay.class, display -> {
            display.setPersistent(false);
            display.setVisibleByDefault(visible);
            display.setBillboard(Display.Billboard.CENTER);
            display.setShadowed(true);
            display.text(text);
        });
    }

    /** A floating item everybody sees. */
    final ItemDisplay item(Location at, ItemStack stack, float scale) {
        return prop(itemDisplay(at, stack, scale, true, Display.Billboard.VERTICAL));
    }

    final ItemDisplay itemDisplay(Location at, ItemStack stack, float scale, boolean visible, Display.Billboard billboard) {
        return world.spawn(at, ItemDisplay.class, display -> {
            display.setPersistent(false);
            display.setVisibleByDefault(visible);
            display.setBillboard(billboard);
            display.setItemStack(stack);
            display.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale),
                    new AxisAngle4f()));
        });
    }

    /** A text only this player sees; tracked with the room. */
    final TextDisplay personalText(Player player, Location at, Component text) {
        TextDisplay display = api.track(room, text(at, text, false));
        player.showEntity(api.plugin(), display);
        return display;
    }

    /** The box whose right-click is object {@code object} of this room. */
    final Interaction clickBox(Location at, float width, float height, int object) {
        Interaction box = prop(world.spawn(at, Interaction.class, interaction -> {
            interaction.setPersistent(false);
            interaction.setInteractionWidth(width);
            interaction.setInteractionHeight(height);
            interaction.setResponsive(true);
        }));
        module.register(box, this, object);
        return box;
    }

    /** Puts up the player's own note if they have one and it isn't standing. */
    final void showNote(Player player) {
        Component note = personalNote(player);
        if (note == null) {
            return;
        }
        TextDisplay standing = notes.get(player.getUniqueId());
        if (standing == null || !standing.isValid()) {
            notes.put(player.getUniqueId(), personalText(player, noteSpot(), note));
        }
    }

    // ---- small things ---------------------------------------------------------------------

    static Component title(String title, String hint) {
        return Component.text(title, NamedTextColor.GOLD).append(Component.newline())
                .append(Component.text(hint, NamedTextColor.GRAY));
    }

    static Component inUse(String name) {
        return Component.text(name + " 님이 사용 중", NamedTextColor.YELLOW);
    }

    /** A silver amount of this room: base × 1.15^(D-1), rounded to 5, at least 5. */
    final int silver(double base) {
        return Depth.price(base, depth);
    }

    final boolean deep() {
        return zone.ordinal() >= Depth.Zone.DEEP.ordinal();
    }

    final void sound(Location at, Sound sound, float pitch) {
        world.playSound(at, sound, 1f, pitch);
    }

    /** Whether the player can still be handed things: online, in this entry and on their feet. */
    final boolean present(@Nullable Player player) {
        return player != null && player.isOnline() && api.run(player) == run && !api.isDown(player);
    }

    /** A random consumable of this depth, or null while the consumable list is missing. */
    final @Nullable String rollConsumable() {
        return Services.consumables == null ? null : Services.consumables.random(api.random(), depth,
                Services.Consumables.Rarity.COMMON, Services.Consumables.Rarity.RARE);
    }

    /**
     * Hands one of the consumable to the player; if they are gone, down or full it is left on the floor.
     * Returns the consumable's name.
     */
    final String giveOrDrop(@Nullable Player player, String consumable, Location at) {
        ItemStack item = Services.consumables.item(consumable, 1);
        if (present(player)) {
            if (api.giveConsumable(player, item.clone()) <= 0) {
                return Services.consumables.name(consumable);
            }
            api.info(player, "소모품 칸이 가득 차서 바닥에 떨어졌어요.");
        }
        api.track(room, world.dropItem(at, item, drop -> {
            drop.setPersistent(false);
            drop.setCanMobPickup(false);
        }));
        return Services.consumables.name(consumable);
    }

    final void log(Player player, String choice, String result, int silverChange) {
        module.log(this, player.getName(), choice, result, silverChange);
    }
}
