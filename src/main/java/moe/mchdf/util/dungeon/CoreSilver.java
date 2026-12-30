package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dungeon silver: each player's wallet ({@link PlayerState#silver}) and the piles on the floor. A pile is one
 * iron nugget named "+n 은화" that only members of its entry can pick up; picking it up pays everyone on
 * their feet. A pile lies for 90 seconds, and one that belongs to a room is paid out by itself 3 seconds
 * after that room's fight is won.
 */
final class CoreSilver implements Listener {

    /** On a silver pile: what it is worth before anyone's multipliers, an int. */
    private static final NamespacedKey PILE = new NamespacedKey("mcutil", "dungeon_silver");

    static final int PILE_LIFETIME = 90 * 20;
    static final int PILE_WARNING = 10 * 20;
    static final int ROOM_CLEAR_COLLECT = 3 * 20;

    private static final Sound CHIME = Sound.sound(Key.key("entity.experience_orb.pickup"), Sound.Source.PLAYER, 0.5f, 1.6f);

    private static final class Pile {
        final Item item;
        final DungeonRun run;
        final @Nullable Room room;
        final int amount;
        final DungeonApi.SilverSource source;
        final int droppedTick;
        boolean warned;

        Pile(Item item, DungeonRun run, @Nullable Room room, int amount, DungeonApi.SilverSource source, int droppedTick) {
            this.item = item;
            this.run = run;
            this.room = room;
            this.amount = amount;
            this.source = source;
            this.droppedTick = droppedTick;
        }
    }

    private final DungeonManager manager;
    private final Map<UUID, Pile> piles = new HashMap<>();

    CoreSilver(DungeonManager manager) {
        this.manager = manager;
    }

    void add(Player player, int amount) {
        PlayerState state = manager.state(player);
        if (state == null || amount == 0) {
            return;
        }
        int before = state.silver;
        state.silver = Math.max(0, state.silver + amount);
        if (state.silver > before) {
            gained(player, state, state.silver - before);
        }
    }

    boolean spend(Player player, int amount) {
        PlayerState state = manager.state(player);
        if (state == null || amount < 0 || state.silver < amount) {
            return false;
        }
        state.silver -= amount;
        return true;
    }

    void earn(DungeonRun run, int amount, DungeonApi.SilverSource source) {
        if (amount <= 0) {
            return;
        }
        run.income.merge(source, amount, Integer::sum);
        for (Player player : manager.alive(run)) {
            PlayerState state = run.states.get(player.getUniqueId());
            double factor = Math.max(0, 1 + state.stats.raw(Stats.Stat.SILVER));
            if (source == DungeonApi.SilverSource.MOB) {
                factor *= state.stats.raw(Stats.Stat.MOB_SILVER);
            }
            int gain = (int) Math.round(amount * factor);
            if (gain > 0) {
                state.silver += gain;
                gained(player, state, gain);
            }
        }
    }

    private static void gained(Player player, PlayerState state, int gain) {
        if (!ModLink.has(player)) {
            // The mod shows it on its coin.
            player.sendActionBar(Component.text("은화 " + state.silver + " ", NamedTextColor.WHITE)
                    .append(Component.text("(+" + gain + ")", NamedTextColor.GREEN)));
        }
        player.playSound(CHIME, Sound.Emitter.self());
    }

    void drop(DungeonRun run, @Nullable Room room, Location at, int amount, DungeonApi.SilverSource source) {
        if (amount <= 0 || at.getWorld() == null) {
            return;
        }
        Item item = at.getWorld().dropItem(at, new ItemStack(Material.IRON_NUGGET), drop -> {
            drop.customName(Component.text("+" + amount + " 은화", NamedTextColor.WHITE));
            drop.setCustomNameVisible(true);
            drop.setCanMobPickup(false);
            // The 90 seconds are counted here, so the name can turn red before the end.
            drop.setUnlimitedLifetime(true);
            drop.setPersistent(false);
            drop.getPersistentDataContainer().set(PILE, PersistentDataType.INTEGER, amount);
            drop.getPersistentDataContainer().set(DungeonKeys.RUN, PersistentDataType.INTEGER, run.id);
        });
        piles.put(item.getUniqueId(), new Pile(item, run, room, amount, source, manager.now()));
    }

    /** Ages the piles: red names for the last ten seconds, gone after ninety, paid out once their room is won. */
    void tick(int now) {
        for (Pile pile : List.copyOf(piles.values())) {
            int age = now - pile.droppedTick;
            if (!pile.item.isValid() || !manager.active(pile.run)) {
                forget(pile);
            } else if (pile.room != null && pile.room.state == Room.State.CLEARED
                    && now - pile.room.clearedTick >= ROOM_CLEAR_COLLECT && age >= ROOM_CLEAR_COLLECT) {
                forget(pile);
                earn(pile.run, pile.amount, pile.source);
            } else if (age >= PILE_LIFETIME) {
                forget(pile);
            } else if (age >= PILE_LIFETIME - PILE_WARNING && !pile.warned) {
                pile.warned = true;
                pile.item.customName(Component.text("+" + pile.amount + " 은화", NamedTextColor.RED));
            }
        }
    }

    private void forget(Pile pile) {
        piles.remove(pile.item.getUniqueId());
        pile.item.remove();
    }

    /** Removes every pile of the entry (it is over). */
    void clear(DungeonRun run) {
        for (Pile pile : new ArrayList<>(piles.values())) {
            if (pile.run == run) {
                forget(pile);
            }
        }
    }

    void clearAll() {
        new ArrayList<>(piles.values()).forEach(this::forget);
    }

    /** One line for the log: the base silver of the floor just left, by source. */
    static String incomeLine(DungeonRun run) {
        Map<DungeonApi.SilverSource, Integer> income = new EnumMap<>(run.income);
        int total = income.values().stream().mapToInt(Integer::intValue).sum();
        return "Dungeon slot " + run.slot + ", run " + run.run + " floor " + run.floor + " (depth " + run.depth
                + "): base silver " + total + " " + income;
    }

    static boolean isPile(Item item) {
        return item.getPersistentDataContainer().has(PILE);
    }

    /**
     * Silver never enters an inventory. A member of the pile's entry who is on their feet takes it for the
     * whole party; anyone else walks over it.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        Item item = event.getItem();
        if (!isPile(item)) {
            return;
        }
        event.setCancelled(true);
        Pile pile = piles.get(item.getUniqueId());
        if (pile == null) {
            // A pile nothing remembers (its entry is gone): it is worth nothing any more.
            item.remove();
            return;
        }
        if (!(event.getEntity() instanceof Player player) || manager.run(player) != pile.run || manager.isDown(player)) {
            return;
        }
        forget(pile);
        earn(pile.run, pile.amount, pile.source);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        if (isPile(event.getEntity()) || isPile(event.getTarget())) {
            event.setCancelled(true);
        }
    }
}
