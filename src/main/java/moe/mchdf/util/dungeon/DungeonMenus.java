package moe.mchdf.util.dungeon;

import moe.mchdf.util.custom.CustomItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The dungeon's chest windows. All are view-and-click only: {@link DungeonManager} cancels every click in
 * them and acts on the slot. The {@link Holder} says which window it is and what it was opened for.
 */
final class DungeonMenus {

    enum Kind { PICK, SHOP, REWARDS, GIVE_UP, RUN_CLEAR }

    static final int[] OPTION_SLOTS = {11, 13, 15};
    static final int HEAL_SLOT = 21;
    static final int APPLE_SLOT = 23;
    static final int YES_SLOT = 11;
    static final int NO_SLOT = 15;

    static final int POWER_UP_PRICE = 8;
    static final int HEAL_PRICE = 3;
    static final int APPLE_PRICE = 4;

    static final class Holder implements InventoryHolder {
        final Kind kind;
        /** The treasure, secret or shop room the window belongs to; null for a blessing pick and the rest. */
        final @Nullable Room room;
        /** The power-ups on offer, in {@link #OPTION_SLOTS} order. */
        final List<PowerUp> options;
        private Inventory inventory;

        Holder(Kind kind, @Nullable Room room, List<PowerUp> options) {
            this.kind = kind;
            this.room = room;
            this.options = options;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private DungeonMenus() {
    }

    private static Inventory create(Holder holder, int size, String title) {
        holder.inventory = Bukkit.createInventory(holder, size, Component.text(title));
        return holder.inventory;
    }

    static Inventory pick(@Nullable Room room, List<PowerUp> options, PlayerState state) {
        Inventory inventory = create(new Holder(Kind.PICK, room, options), 27, "강화 하나를 고르세요");
        for (int i = 0; i < options.size(); i++) {
            PowerUp powerUp = options.get(i);
            inventory.setItem(OPTION_SLOTS[i], DungeonItems.icon(powerUp.icon, 1, powerUp.label, NamedTextColor.LIGHT_PURPLE,
                    powerUp.description, "지금 " + state.count(powerUp) + "개 보유 · 클릭해서 고르기"));
        }
        return inventory;
    }

    static Inventory shop(Room room, PlayerState state) {
        Inventory inventory = create(new Holder(Kind.SHOP, room, room.offers), 36, "던전 상점 · 코인 " + state.coins);
        for (int i = 0; i < room.offers.size(); i++) {
            PowerUp powerUp = room.offers.get(i);
            inventory.setItem(OPTION_SLOTS[i], DungeonItems.icon(powerUp.icon, 1, powerUp.label, NamedTextColor.LIGHT_PURPLE,
                    powerUp.description, "가격: 코인 " + POWER_UP_PRICE));
        }
        inventory.setItem(HEAL_SLOT, DungeonItems.icon(Material.POTION, 1, "치유 물약", NamedTextColor.RED,
                "마시면 체력을 4칸 회복해요.", "가격: 코인 " + HEAL_PRICE));
        inventory.setItem(APPLE_SLOT, DungeonItems.icon(Material.GOLDEN_APPLE, 1, "황금 사과", NamedTextColor.YELLOW,
                "먹으면 흡수와 재생을 얻어요.", "가격: 코인 " + APPLE_PRICE));
        inventory.setItem(31, DungeonItems.icon(Material.SUNFLOWER, state.coins, "내 코인 " + state.coins + "개",
                NamedTextColor.GOLD, "몹을 처치하고 방을 클리어하면 얻어요."));
        return inventory;
    }

    /**
     * The reward storage: the top two rows hold the rewards of runs already cleared (safe), the third row is
     * glass, the bottom rows show what clearing the run in progress will add.
     */
    static Inventory rewards(DungeonRun run, PlayerState state) {
        Inventory inventory = create(new Holder(Kind.REWARDS, null, List.of()), 54, "보상 보관함 · " + run.run + "회차 진행 중");
        int slot = 0;
        slot = stacks(inventory, slot, CustomItem.SEAL_NORMAL, state.seals);
        slot = stacks(inventory, slot, CustomItem.SEAL_UPPER, state.upperSeals);
        stacks(inventory, slot, CustomItem.RETURN_FEATHER, state.feathers);
        ItemStack pane = DungeonItems.icon(Material.GRAY_STAINED_GLASS_PANE, 1, "위: 확정된 보상 · 아래: 이번 회차 보상",
                NamedTextColor.GRAY, "이번 회차 보상은 회차를 클리어해야 확정돼요.", "죽거나 포기하면 아래 보상만 잃어요.");
        for (int i = 18; i < 27; i++) {
            inventory.setItem(i, pane);
        }
        if (!run.runCleared) {
            slot = stacks(inventory, 27, CustomItem.SEAL_NORMAL, DungeonManager.SEALS_PER_RUN);
            if (run.run >= 2) {
                slot = stacks(inventory, slot, CustomItem.SEAL_UPPER, DungeonManager.UPPER_SEALS_PER_RUN);
            }
            stacks(inventory, slot, CustomItem.RETURN_FEATHER, DungeonManager.FEATHERS_PER_RUN);
        }
        return inventory;
    }

    private static int stacks(Inventory inventory, int slot, CustomItem item, int amount) {
        while (amount > 0 && slot < inventory.getSize()) {
            int stack = Math.min(amount, 64);
            inventory.setItem(slot++, item.create(stack));
            amount -= stack;
        }
        return slot;
    }

    static Inventory giveUp() {
        Inventory inventory = create(new Holder(Kind.GIVE_UP, null, List.of()), 27, "던전을 포기할까요?");
        inventory.setItem(YES_SLOT, DungeonItems.icon(Material.RED_CONCRETE, 1, "포기하고 나가기", NamedTextColor.RED,
                "진행 중인 회차의 보상을 잃어요.", "이미 끝낸 회차의 보상은 지켜요."));
        inventory.setItem(NO_SLOT, DungeonItems.icon(Material.LIME_CONCRETE, 1, "계속하기", NamedTextColor.GREEN));
        return inventory;
    }

    static Inventory runClear(DungeonRun run) {
        Inventory inventory = create(new Holder(Kind.RUN_CLEAR, null, List.of()), 27, run.run + "회차 클리어!");
        inventory.setItem(YES_SLOT, DungeonItems.icon(Material.OAK_DOOR, 1, "귀환하기", NamedTextColor.GREEN,
                "지금까지 확정된 보상을 받고 나가요."));
        inventory.setItem(NO_SLOT, DungeonItems.icon(Material.NETHERITE_SWORD, 1, (run.run + 1) + "회차로 계속하기",
                NamedTextColor.GOLD, "몹이 더 강해져요. 판 내부 강화는 이어져요.", "남은 파티원이 모두 고르면 시작해요.",
                "다음 회차에서 죽어도 지금까지의 보상은 지켜요."));
        return inventory;
    }
}
