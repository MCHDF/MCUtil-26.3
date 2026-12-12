package moe.mchdf.util.custom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Plugin-made items, handed out only by the vault gacha. Each is a vanilla item with a name, a description,
 * a glint and a {@code mcutil:custom_item} tag; the tag is what the plugin checks, so renaming the item or
 * putting it on an anvil keeps it working. No resource pack is used.
 */
public enum CustomItem {

    REPAIR_KIT("repair_kit", "수리 키트", Material.FLINT, true,
            "왼손에 들고 우클릭하면 오른손에 든",
            "도구·무기·갑옷의 내구도를 최대치의 25%만큼 채웁니다.",
            "한 번 쓰면 사라집니다."),
    RECALL_SCROLL("recall_scroll", "귀환 두루마리", Material.PAPER, true,
            "우클릭하면 5초 동안 시전한 뒤 내 침대로 돌아갑니다.",
            "침대가 없으면 월드 스폰으로 갑니다.",
            "시전 중 움직이거나 피해를 입으면 취소됩니다.",
            "한 번 쓰면 사라집니다."),
    MAGNET_CHARM("magnet_charm", "자석 부적", Material.HEART_OF_THE_SEA, false,
            "인벤토리에 있으면 반경 6블록 안의 떨어진",
            "아이템과 경험치 구슬을 끌어옵니다.",
            "Shift+우클릭으로 켜고 끕니다."),
    EXPERIENCE_JAR("experience_jar", "경험치 보관 병", Material.EXPERIENCE_BOTTLE, false,
            "우클릭: 내 경험치를 담습니다.",
            "Shift+우클릭: 담긴 경험치를 꺼냅니다.",
            "최대 30레벨분까지 담을 수 있습니다."),
    MINER_HAMMER("miner_hammer", "광부의 망치", Material.IRON_PICKAXE, false,
            "바라보는 면을 기준으로 3×3 범위를 한 번에 캡니다.",
            "웅크리면 1칸만 캡니다.",
            "캔 블록 수만큼 내구도가 줄어듭니다. 인챈트할 수 없습니다."),
    LUMBER_AXE("lumber_axe", "벌목 도끼", Material.IRON_AXE, false,
            "원목 하나를 베면 이어진 같은 원목을 한 번에 벱니다. (최대 64개)",
            "웅크리면 1개만 벱니다.",
            "벤 원목 수만큼 내구도가 줄어듭니다. 인챈트할 수 없습니다."),
    SOUL_CHARM("soul_charm", "영혼 보존 부적", Material.ECHO_SHARD, true,
            "인벤토리에 지닌 채 죽으면 아이템과 경험치를 그대로 지킵니다.",
            "발동하면 부적 1개가 사라집니다.");

    public static final NamespacedKey KEY = new NamespacedKey("mcutil", "custom_item");
    private static final TextColor NAME_COLOR = NamedTextColor.LIGHT_PURPLE;

    public final String id;
    public final String label;
    public final Material material;
    /** Identical copies stack; items that keep their own state (on/off, stored experience) don't. */
    final boolean stackable;
    private final String[] description;

    CustomItem(String id, String label, Material material, boolean stackable, String... description) {
        this.id = id;
        this.label = label;
        this.material = material;
        this.stackable = stackable;
        this.description = description;
    }

    public ItemStack create(int amount) {
        ItemStack item = new ItemStack(material, amount);
        item.editMeta(meta -> {
            meta.displayName(Component.text(label, NAME_COLOR).decoration(TextDecoration.ITALIC, false));
            meta.setEnchantmentGlintOverride(true);
            if (!stackable) {
                meta.setMaxStackSize(1);
            }
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, id);
            meta.lore(lore(meta, List.of()));
        });
        return item;
    }

    /** The description lines, followed by {@code extra} lines such as a state ("상태: 켜짐"). */
    List<Component> lore(ItemMeta meta, List<Component> extra) {
        List<Component> lines = new ArrayList<>();
        for (String line : description) {
            lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        }
        lines.addAll(extra);
        lines.add(Component.text("가챠 전용 아이템", NamedTextColor.DARK_PURPLE).decoration(TextDecoration.ITALIC, false));
        return lines;
    }

    public static @Nullable CustomItem of(@Nullable ItemStack item) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) {
            return null;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        return id == null ? null : byId(id);
    }

    public static @Nullable CustomItem byId(String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        for (CustomItem item : values()) {
            if (item.id.equals(lower)) {
                return item;
            }
        }
        return null;
    }

    public boolean is(@Nullable ItemStack item) {
        return of(item) == this;
    }
}
