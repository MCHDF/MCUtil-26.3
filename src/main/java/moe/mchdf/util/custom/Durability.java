package moe.mchdf.util.custom;

import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

/**
 * The miner's hammer's and the lumber axe's own durability (0..{@link CustomItem#TOOL_DURABILITY}). The vanilla
 * bar is hidden (the items are unbreakable); at 0 the tool is "broken": it stays, but works as a plain tool.
 */
public final class Durability {

    private Durability() {
    }

    public static boolean isTool(@Nullable ItemStack item) {
        CustomItem custom = CustomItem.of(item);
        return custom == CustomItem.MINER_HAMMER || custom == CustomItem.LUMBER_AXE;
    }

    public static int get(ItemStack tool) {
        return tool.getPersistentDataContainer()
                .getOrDefault(Keys.TOOL_DURABILITY, PersistentDataType.INTEGER, CustomItem.TOOL_DURABILITY);
    }

    public static boolean isBroken(ItemStack tool) {
        return get(tool) <= 0;
    }

    /** Sets the durability (clamped) and rewrites the lore line. */
    public static void set(ItemStack tool, int value) {
        int clamped = Math.clamp(value, 0, CustomItem.TOOL_DURABILITY);
        tool.editPersistentDataContainer(data -> data.set(Keys.TOOL_DURABILITY, PersistentDataType.INTEGER, clamped));
        CustomItem.refreshLore(tool);
    }

    /**
     * Restores {@code percent} of the full bar, which also un-breaks a broken tool.
     * Returns the points restored (0 when the tool was already full).
     */
    public static int restorePercent(ItemStack tool, int percent) {
        int before = get(tool);
        set(tool, before + CustomItem.TOOL_DURABILITY * percent / 100);
        return get(tool) - before;
    }

    /** Text for the action bar: "내구도 812/1000" or "고장". */
    public static String describe(ItemStack tool) {
        int value = get(tool);
        return value <= 0 ? "고장 · 수리 키트나 장인의 은총으로 고쳐요" : "내구도 " + value + "/" + CustomItem.TOOL_DURABILITY;
    }
}
