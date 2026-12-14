package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Random;

/**
 * What the dungeon's mobs leave behind: their part of the room's silver, the room's clear bonus and, rarely,
 * a consumable. Silver piles are the core's; this only decides how much falls where.
 */
final class MobDrops {

    static final double HEAL_CHANCE = 0.005;
    static final double HEAL_CHANCE_ELITE = 0.08;
    static final double HEAL_CHANCE_CLEAR = 0.05;
    static final double ITEM_CHANCE = 0.01;
    static final double ITEM_CHANCE_ELITE = 0.10;
    static final double ITEM_CHANCE_CLEAR = 0.10;
    /** Items mobs and room clears may drop on one floor, and how many more per extra party member. */
    static final int FLOOR_ITEM_CAP = 4;
    static final int FLOOR_ITEM_CAP_PER_MEMBER = 2;

    private final MobModule module;
    private final DungeonApi api;

    MobDrops(MobModule module) {
        this.module = module;
        this.api = module.api;
    }

    /**
     * A rewarded mob died: its silver share falls where it stood (a pack's when its last body dies), and it
     * rolls once for an item.
     *
     * @param last it was the last mob of the room's last wave, so it also drops what is left in the pool
     */
    void mobDied(MobData data, Location at, @Nullable MobFight fight, boolean last) {
        int silver = takeShare(data);
        if (silver < 0) {
            return;
        }
        if (last && fight != null) {
            silver += fight.pool;
            fight.pool = 0;
        }
        if (silver > 0) {
            api.dropSilver(data.run, data.room, at, silver, DungeonApi.SilverSource.MOB);
        }
        rollItem(data.run, data.room, at, data.elite ? HEAL_CHANCE_ELITE : HEAL_CHANCE,
                data.elite ? ITEM_CHANCE_ELITE : ITEM_CHANCE, data.elite);
    }

    /** A rewarded mob is gone without dying (a creeper that blew up): its share goes back to the room's pool. */
    void mobVanished(MobData data, @Nullable MobFight fight) {
        int silver = takeShare(data);
        if (silver > 0 && fight != null) {
            fight.pool += silver;
        }
    }

    /** The mob's silver, taken from it; -1 while other bodies of its pack are still alive. */
    private static int takeShare(MobData data) {
        if (data.pack == null) {
            int silver = data.silver;
            data.silver = 0;
            return silver;
        }
        data.pack.alive--;
        if (data.pack.alive > 0) {
            return -1;
        }
        int silver = data.pack.silver;
        data.pack.silver = 0;
        return silver;
    }

    /** The room is won: the clear bonus and whatever mob silver never dropped lie in the middle of the room. */
    void roomCleared(DungeonRun run, Room room, MobFight fight) {
        Location middle = room.center();
        if (fight.pool > 0) {
            api.dropSilver(run, room, middle.clone().add(0.7, 0, 0), fight.pool, DungeonApi.SilverSource.MOB);
            fight.pool = 0;
        }
        if (fight.clearSilver > 0) {
            api.dropSilver(run, room, middle, fight.clearSilver, DungeonApi.SilverSource.ROOM_CLEAR);
            fight.clearSilver = 0;
        }
        if (room.grade == Room.Grade.HARD) {
            rollItem(run, room, middle.clone().add(-0.7, 0, 0), HEAL_CHANCE_CLEAR, ITEM_CHANCE_CLEAR, true);
        }
    }

    /**
     * One roll for a healing potion or, failing that, another consumable; never both. The players' drop
     * stats (the highest among those on their feet) raise the chances, and the floor's cap ends them.
     *
     * @param rustyKey the rusty key may come out (elites and hard-room clears)
     */
    private void rollItem(DungeonRun run, Room room, Location at, double healChance, double itemChance, boolean rustyKey) {
        Services.Consumables consumables = Services.consumables;
        MobModule.RunRecord record = module.record(run);
        if (consumables == null || record.items >= FLOOR_ITEM_CAP + FLOOR_ITEM_CAP_PER_MEMBER * (run.partySize - 1)) {
            return;
        }
        double bonus = 0;
        double factor = 1;
        for (Player player : api.alive(run)) {
            PlayerState state = api.state(player);
            if (state != null) {
                bonus = Math.max(bonus, state.stats.raw(Stats.Stat.DROP_BONUS));
                factor = Math.max(factor, state.stats.raw(Stats.Stat.DROP_MULT));
            }
        }
        Random random = api.random();
        double roll = random.nextDouble();
        double heal = healChance * factor;
        String id;
        if (roll < heal) {
            id = Services.Consumables.HEAL;
        } else if (roll < heal + (itemChance + bonus) * factor) {
            id = otherConsumable(consumables, random, run.depth, rustyKey);
        } else {
            return;
        }
        if (id == null) {
            return;
        }
        ItemStack stack = consumables.item(id, 1);
        Item item = at.getWorld().dropItem(at.clone().add(0, 0.3, 0), stack, entity -> {
            entity.setCanMobPickup(false);
            entity.setPersistent(false);
        });
        api.track(room, item);
        record.items++;
    }

    /** A common or uncommon consumable that is not the healing potion, and not the rusty key unless allowed. */
    private static @Nullable String otherConsumable(Services.Consumables consumables, Random random, int depth,
                                                    boolean rustyKey) {
        for (int i = 0; i < 6; i++) {
            String id = consumables.random(random, depth, Services.Consumables.Rarity.COMMON,
                    Services.Consumables.Rarity.UNCOMMON);
            if (id != null && !id.equals(Services.Consumables.HEAL)
                    && (rustyKey || !id.equals(Services.Consumables.RUSTY_KEY))) {
                return id;
            }
        }
        return null;
    }
}
