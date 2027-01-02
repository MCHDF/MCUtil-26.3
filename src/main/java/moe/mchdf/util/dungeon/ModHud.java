package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * The bottom of the screen for players with the MCUtil mod: tells it what is in the consumable slots, how the relic
 * and the wallet stand and how far the waves have come, and takes its keys 1-4. The mod reads the health itself.
 * The slots are the hotbar slots 2-5; the weapon stays in the hand all the time.
 */
final class ModHud implements DungeonModule {

    private static final Wire.Wave NO_WAVE = new Wire.Wave(null, 0, 0, 0);

    /** What a new {@link Wire.Hud} is worth sending for: everything but the time that runs down by itself. */
    private record HudKey(List<Wire.Slot> slots, int nextConsumable, Services.@Nullable RelicStatus relic, int silver) {
    }

    private final DungeonApi api;

    ModHud(DungeonApi api) {
        this.api = api;
        ModLink.on(Wire.Use.class, (player, use) -> {
            if (own(player, use.slot())) {
                Services.treasures.useConsumable(player, DungeonItems.FIRST_CONSUMABLE + use.slot());
            }
        });
        ModLink.on(Wire.Discard.class, (player, discard) -> discard(player, discard.slot()));
    }

    /** Whether the player is on their feet in the dungeon and this is one of the mod's slots. */
    private boolean own(Player player, int slot) {
        PlayerState state = api.state(player);
        return state != null && state.admitted && !state.down && slot >= 0 && slot < DungeonItems.MOD_CONSUMABLES;
    }

    /** As with the drop key in vanilla, a consumable thrown away is gone. */
    private void discard(Player player, int slot) {
        if (!own(player, slot)) {
            return;
        }
        ItemStack item = player.getInventory().getItem(DungeonItems.FIRST_CONSUMABLE + slot);
        if (!DungeonItems.isConsumable(item)) {
            return;
        }
        player.getInventory().setItem(DungeonItems.FIRST_CONSUMABLE + slot, null);
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.4f, 0.6f);
        api.info(player, Services.consumables.name(DungeonItems.id(item)) + " " + item.getAmount() + "개를 버렸어요.");
    }

    @Override
    public void view(DungeonRun run, Player player, PlayerState state) {
        if (!api.ownsInventory(player)) {
            makeRoomForFifth(player);
        }
        List<Wire.Slot> slots = Arrays.asList(new Wire.Slot[DungeonItems.MOD_CONSUMABLES]);
        for (int i = 0; i < slots.size(); i++) {
            slots.set(i, slot(player.getInventory().getItem(DungeonItems.FIRST_CONSUMABLE + i)));
        }
        int now = Bukkit.getCurrentTick();
        int nextConsumable = Services.treasures.nextConsumable(player);
        Services.RelicStatus relic = Services.treasures.relicStatus(player);
        ModLink.state(player, new Wire.Hud(slots, seconds(nextConsumable - now), seconds(ConsumableType.COOLDOWN_TICKS),
                relic == null ? null : new Wire.Relic(relic.id(), relic.name(), seconds(relic.ready() - now),
                        seconds(relic.cooldown()), relic.spent(), relic.charge(), relic.chargeOf()), state.silver),
                new HudKey(slots, nextConsumable, relic, state.silver));

        Wire.Wave wave = Services.mobs.wave(run);
        ModLink.state(player, wave == null ? NO_WAVE : wave);
    }

    private static Wire.@Nullable Slot slot(@Nullable ItemStack item) {
        String id = DungeonItems.isConsumable(item) ? DungeonItems.id(item) : null;
        return id == null ? null : new Wire.Slot(id, Services.consumables.name(id), item.getAmount(), item.getMaxStackSize());
    }

    private static double seconds(int ticks) {
        return Math.max(0, ticks) / 20.0;
    }

    /**
     * Someone whose mod answered only after they had filled all five slots keeps the fifth stack: it moves up as
     * soon as one of the four has room for it.
     */
    private void makeRoomForFifth(Player player) {
        ItemStack fifth = player.getInventory().getItem(DungeonItems.LAST_CONSUMABLE);
        if (!DungeonItems.isConsumable(fifth) || !api.canFit(player, fifth.asOne())) {
            return;
        }
        player.getInventory().setItem(DungeonItems.LAST_CONSUMABLE, null);
        int left = api.giveConsumable(player, fifth);
        if (left > 0) {
            player.getInventory().setItem(DungeonItems.LAST_CONSUMABLE, fifth.asQuantity(left));
        }
    }
}
