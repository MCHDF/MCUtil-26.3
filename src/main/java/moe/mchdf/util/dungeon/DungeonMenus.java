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

/**
 * The core's chest windows: the reward storage, the give-up question and the choice after a run clear. All
 * are view-and-click only: {@link DungeonManager} cancels every click in them and acts on the slot. Shops,
 * power-up picks and the rest belong to their modules, with holders of their own.
 */
final class DungeonMenus {

    enum Kind { REWARDS, GIVE_UP, RUN_CLEAR }

    static final int YES_SLOT = 11;
    static final int NO_SLOT = 15;

    static final class Holder implements InventoryHolder {
        final Kind kind;
        private Inventory inventory;

        Holder(Kind kind) {
            this.kind = kind;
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

    /**
     * The reward storage: the top two rows hold the rewards of runs already cleared (safe), the third row is
     * glass, the bottom rows show what clearing the run in progress will add.
     */
    static Inventory rewards(DungeonRun run, PlayerState state) {
        Inventory inventory = create(new Holder(Kind.REWARDS), 54, "보상 보관함 · " + run.run + "회차 진행 중");
        int slot = 0;
        slot = stacks(inventory, slot, CustomItem.SEAL_NORMAL, state.seals);
        slot = stacks(inventory, slot, CustomItem.SEAL_UPPER, state.upperSeals);
        stacks(inventory, slot, CustomItem.RETURN_FEATHER, state.feathers);
        ItemStack pane = DungeonItems.icon(Material.GRAY_STAINED_GLASS_PANE, 1, "위: 확정된 보상 · 아래: 이번 회차 보상",
                NamedTextColor.GRAY, "이번 회차 보상은 회차를 클리어해야 확정돼요.",
                "쓰러지거나 포기하면 아래 보상 대신",
                "보스를 잡은 층마다 일반 인장 1개를 받아요. (지금 " + run.bossesBeaten + "개)");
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

    static Inventory giveUp(DungeonRun run) {
        Inventory inventory = create(new Holder(Kind.GIVE_UP), 27, "던전을 포기할까요?");
        inventory.setItem(YES_SLOT, DungeonItems.icon(Material.RED_CONCRETE, 1, "포기하고 나가기", NamedTextColor.RED,
                "이미 끝낸 회차의 보상은 지켜요.", "진행 중인 회차는 보스를 잡은 층마다",
                "일반 인장 1개를 받아요. (지금 " + run.bossesBeaten + "개)"));
        inventory.setItem(NO_SLOT, DungeonItems.icon(Material.LIME_CONCRETE, 1, "계속하기", NamedTextColor.GREEN));
        return inventory;
    }

    static Inventory runClear(DungeonRun run) {
        Inventory inventory = create(new Holder(Kind.RUN_CLEAR), 27, run.run + "회차 클리어!");
        inventory.setItem(YES_SLOT, DungeonItems.icon(Material.OAK_DOOR, 1, "귀환하기", NamedTextColor.GREEN,
                "지금까지 확정된 보상을 받고 나가요."));
        inventory.setItem(NO_SLOT, DungeonItems.icon(Material.NETHERITE_SWORD, 1, (run.run + 1) + "회차로 계속하기",
                NamedTextColor.GOLD, "몹이 더 강해져요. 파워업과 은화는 이어져요.", "남은 파티원이 모두 고르면 시작해요.",
                "다음 회차에서 쓰러져도 지금까지의 보상은 지켜요."));
        return inventory;
    }
}
