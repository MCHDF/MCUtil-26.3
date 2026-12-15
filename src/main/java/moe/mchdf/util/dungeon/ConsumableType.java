package moe.mchdf.util.dungeon;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.PotionContents;
import io.papermc.paper.datacomponent.item.UseCooldown;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The 15 dungeon consumables: the reference list every module names its drops and stock from. A row is the
 * id, the Korean name, the vanilla look, the stack limit, the rarity, the first depth it appears at and how
 * it is used; what it does is in {@link ConsumableUse}.
 */
enum ConsumableType {
    HEAL(Services.Consumables.HEAL, "회복 물약", Material.POTION, Color.fromRGB(0xE0323C), false, 5,
            Services.Consumables.Rarity.COMMON, 1, Use.DRINK, "마시면 최대 체력의 30%를 바로 회복해요."),
    BOMB(Services.Consumables.BOMB, "폭탄", Material.TNT, null, false, 5,
            Services.Consumables.Rarity.COMMON, 1, Use.THROW, "앞으로 던지면 2초 뒤 터져요.",
            "반경 3블록 몹에게 무기 공격력 × 3 피해를 줘요."),
    FIRE_BOTTLE("fire_bottle", "화염 병", Material.FIRE_CHARGE, null, false, 5,
            Services.Consumables.Rarity.COMMON, 1, Use.THROW, "깨진 자리 반경 2.5블록에 5초 동안 불 지대가 생겨요.",
            "몹이 1초마다 무기 공격력 × 0.5 피해를 받아요."),
    FROST_ORB("frost_orb", "서리 구슬", Material.SNOWBALL, null, false, 5,
            Services.Consumables.Rarity.COMMON, 1, Use.THROW, "맞은 자리 반경 4블록 몹이 4초 동안 크게 느려져요.",
            "보스는 1.5초예요."),
    MILK("milk", "정화 우유", Material.MILK_BUCKET, null, false, 3,
            Services.Consumables.Rarity.COMMON, 1, Use.DRINK, "나쁜 효과를 모두 지우고 3초 동안 새 나쁜 효과를 막아요.",
            "저주받은 보물의 저주는 못 지워요."),
    GALE("gale", "질풍 물약", Material.POTION, Color.fromRGB(0x7FD4FF), false, 3,
            Services.Consumables.Rarity.COMMON, 1, Use.DRINK, "10초 동안 신속 II와 점프 강화 I을 얻어요."),
    BIG_HEAL("big_heal", "큰 회복 물약", Material.POTION, Color.fromRGB(0xFF7EB6), true, 3,
            Services.Consumables.Rarity.UNCOMMON, 1, Use.DRINK, "최대 체력의 70%를 바로 회복하고,",
            "5초 동안 재생 I을 얻어요."),
    STONESKIN("stoneskin", "돌가죽 물약", Material.POTION, Color.fromRGB(0x8A8A8A), false, 3,
            Services.Consumables.Rarity.UNCOMMON, 1, Use.DRINK, "8초 동안 받는 피해가 40% 줄어요."),
    BERSERK("berserk", "광폭 물약", Material.POTION, Color.fromRGB(0xFF8C1A), false, 3,
            Services.Consumables.Rarity.UNCOMMON, 1, Use.DRINK, "8초 동안 주는 피해가 40% 늘어요."),
    SMOKE_ORB("smoke_orb", "연막 구슬", Material.GUNPOWDER, null, false, 3,
            Services.Consumables.Rarity.UNCOMMON, 1, Use.INSTANT, "발밑에 연기를 터뜨려요.",
            "반경 6블록 몹이 4초 동안 나를 놓쳐요.", "보스는 노리던 대상만 바뀌어요."),
    SECRET_BELL("secret_bell", "탐지의 종", Material.BELL, null, false, 2,
            Services.Consumables.Rarity.UNCOMMON, 1, Use.INSTANT, "이 층의 숨은 비밀 방을 지도에 보라색으로 표시하고,",
            "금 간 벽을 60초 동안 벽 너머로도 보이게 빛내요.", "숨은 비밀 방이 없으면 쓰이지 않아요."),
    RUSTY_KEY(Services.Consumables.RUSTY_KEY, "녹슨 열쇠", Material.TRIPWIRE_HOOK, null, false, 3,
            Services.Consumables.Rarity.UNCOMMON, 3, Use.INSTANT, "열쇠 상자를 은화 없이 열어요."),
    THUNDER_SCROLL("thunder_scroll", "벼락 두루마리", Material.PAPER, null, false, 2,
            Services.Consumables.Rarity.RARE, 3, Use.INSTANT, "가까운 몹 최대 5마리에게 번개가 떨어져요.",
            "하나당 무기 공격력 × 2.5 피해를 줘요."),
    WOLF_WHISTLE("wolf_whistle", "늑대 뼈피리", Material.BONE, null, false, 2,
            Services.Consumables.Rarity.RARE, 3, Use.INSTANT, "늑대 2마리가 20초 동안 함께 싸워요.",
            "방을 나가면 사라져요."),
    REVIVE_LANTERN("revive_lantern", "되살림 등불", Material.SOUL_LANTERN, null, false, 1,
            Services.Consumables.Rarity.RARE, 3, Use.INSTANT, "죽을 만큼 다치면 저절로 쓰여요.",
            "최대 체력의 50%로 버티고 2초 동안 무적이에요.", "우클릭: 쓰러진 파티원 한 명을 내 옆에 되살려요.",
            "한 사람이 1개까지만 가져요.");

    /** How the item is used: drunk over about a second, thrown as a projectile, or fired on right click. */
    enum Use { DRINK, THROW, INSTANT }

    /** The value of {@link DungeonItems#TAG} on every consumable. */
    static final String TAG = "consumable";
    /** All consumables share one cooldown group, so the vanilla overlay shows on every one of them. */
    static final Key COOLDOWN_GROUP = Key.key("mcutil", "dungeon_consumable");
    /** The shared cooldown that stops spamming, in ticks. */
    static final int COOLDOWN_TICKS = 20;
    /** How long a drink takes, in seconds. */
    static final float DRINK_SECONDS = 1.0f;

    final String id;
    final String label;
    final Material material;
    /** Tint of a potion's liquid; null for anything that is not a potion. */
    final @Nullable Color color;
    final boolean glint;
    final int stack;
    final Services.Consumables.Rarity rarity;
    /** The first depth it can be rolled at. */
    final int minDepth;
    final Use use;
    final String[] lore;

    ConsumableType(String id, String label, Material material, @Nullable Color color, boolean glint, int stack,
                   Services.Consumables.Rarity rarity, int minDepth, Use use, String... lore) {
        this.id = id;
        this.label = label;
        this.material = material;
        this.color = color;
        this.glint = glint;
        this.stack = stack;
        this.rarity = rarity;
        this.minDepth = minDepth;
        this.use = use;
        this.lore = lore;
    }

    static @Nullable ConsumableType byId(@Nullable String id) {
        for (ConsumableType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }

    /** The consumable this item is, or null for anything else. */
    static @Nullable ConsumableType of(@Nullable ItemStack item) {
        if (item == null || item.isEmpty()
                || !TAG.equals(item.getPersistentDataContainer().get(DungeonItems.TAG, PersistentDataType.STRING))) {
            return null;
        }
        return byId(item.getPersistentDataContainer().get(DungeonKeys.ITEM_ID, PersistentDataType.STRING));
    }

    static String rarityLabel(Services.Consumables.Rarity rarity) {
        return switch (rarity) {
            case COMMON -> "흔함";
            case UNCOMMON -> "드묾";
            case RARE -> "희귀";
        };
    }

    static TextColor rarityColor(Services.Consumables.Rarity rarity) {
        return switch (rarity) {
            case COMMON -> NamedTextColor.WHITE;
            case UNCOMMON -> NamedTextColor.AQUA;
            case RARE -> NamedTextColor.LIGHT_PURPLE;
        };
    }

    /**
     * The item as it sits in hotbar slots 2-6. Two items of one type are equal, so they stack; the stack
     * limit is the item's max stack size. The look is the vanilla item; its vanilla behaviour is replaced
     * in {@link TreasureModule}.
     */
    ItemStack item(int amount) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(Component.text(label, rarityColor(rarity)).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            lines.add(Component.text(rarityLabel(rarity) + " 소모품", NamedTextColor.DARK_GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            for (String line : lore) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lines);
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            meta.getPersistentDataContainer().set(DungeonItems.TAG, PersistentDataType.STRING, TAG);
            meta.getPersistentDataContainer().set(DungeonKeys.ITEM_ID, PersistentDataType.STRING, id);
        });
        item.setData(DataComponentTypes.MAX_STACK_SIZE, stack);
        item.setData(DataComponentTypes.USE_COOLDOWN,
                UseCooldown.useCooldown(COOLDOWN_TICKS / 20f).cooldownGroup(COOLDOWN_GROUP).build());
        if (color != null) {
            // Only the colour: the effect is applied by the plugin when the drink is finished.
            item.setData(DataComponentTypes.POTION_CONTENTS, PotionContents.potionContents().customColor(color).build());
        }
        if (use == Use.DRINK) {
            item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().consumeSeconds(DRINK_SECONDS)
                    .animation(ItemUseAnimation.DRINK).hasConsumeParticles(false).build());
        }
        if (glint) {
            item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        item.setAmount(Math.clamp(amount, 1, stack));
        return item;
    }
}
