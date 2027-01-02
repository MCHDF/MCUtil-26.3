package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataHolder;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * One weapon: a family, a tier (1 낡은 to 4 전승의) and its traits. It builds the item for hotbar slot 1, and its
 * {@link #encode() short text form} travels on that item and on every projectile the weapon sends, so a hit
 * can tell which weapon it came from.
 */
final class WeaponSpec implements Services.WeaponOffer {

    /** On a weapon item and on its projectiles: {@link #encode()}. */
    static final NamespacedKey KEY = new NamespacedKey("mcutil", "dungeon_weapon");
    private static final NamespacedKey DAMAGE_MODIFIER = new NamespacedKey("mcutil", "dungeon_weapon_damage");
    private static final NamespacedKey SPEED_MODIFIER = new NamespacedKey("mcutil", "dungeon_weapon_speed");

    /** A player's attack damage and attack speed with an empty hand; the modifiers are added on top. */
    private static final double BASE_ATTACK_DAMAGE = 1;
    private static final double BASE_ATTACK_SPEED = 4;

    private static final String[] TIER_NAMES = {"낡은", "벼린", "명장의", "전승의", "신화의", "태초의"};
    private static final TextColor[] TIER_COLORS = {NamedTextColor.GRAY, NamedTextColor.BLUE, NamedTextColor.YELLOW,
            NamedTextColor.GOLD, NamedTextColor.RED, NamedTextColor.LIGHT_PURPLE};
    /** Shop price before depth scaling; the starting tier is never sold. */
    private static final int[] BASE_PRICE = {0, 50, 90, 150, 220, 300};
    /** From this tier on a weapon carries traits (and glints). */
    static final int TRAIT_TIER = 3;
    /** From this tier on a weapon always carries two traits. */
    static final int TWO_TRAIT_TIER = 5;
    /** 태초의, the last of the six tiers. */
    static final int MAX_TIER = 6;
    /** What the bonus of every melee weapon is called. */
    static final String STANCE = "근접 태세";
    private static final String ONCE_BACK = "연쇄 번개와 넉백은 비도가 돌아올 때 적마다 한 번만 일어나요";

    /**
     * Chance in percent of tier 2, 3, 4, "tier 4 with two traits", 5 and 6. The first run goes by depth zone and
     * never offers more than tier 3; from the second run on the run decides: tier 4 from the second, tier 5
     * from the third, tier 6 from the fourth.
     */
    private static final int[][] FIRST_RUN_TABLE = {
            {75, 25, 0, 0, 0, 0},
            {25, 75, 0, 0, 0, 0},
            {0, 100, 0, 0, 0, 0},
            {0, 100, 0, 0, 0, 0}};
    private static final int[][] RUN_TABLE = {
            {0, 40, 45, 15, 0, 0},
            {0, 0, 40, 30, 30, 0},
            {0, 0, 0, 25, 50, 25}};

    final WeaponFamily family;
    final int tier;
    final List<WeaponTrait> traits;

    WeaponSpec(WeaponFamily family, int tier, List<WeaponTrait> traits) {
        this.family = family;
        this.tier = Math.clamp(tier, 1, WeaponFamily.TIERS);
        this.traits = List.copyOf(traits);
    }

    /** Strength of this weapon's traits: I on tier 3, II on tiers 4 and 5, III on tier 6. */
    int strength() {
        return tier >= 6 ? 3 : tier >= 4 ? 2 : 1;
    }

    boolean has(WeaponTrait trait) {
        return traits.contains(trait);
    }

    /** Base damage of one hit: the table's number. */
    double power() {
        return family.power(tier);
    }

    double rangedFactor() {
        return family.rangedFactor(tier);
    }

    // ---- rolling ------------------------------------------------------------------------

    /**
     * Rolls a weapon of the family for the shop pool of this depth and run (회차). The tier is never below
     * {@code current}'s; at the same tier the traits differ from the current weapon's, and a weapon that would
     * be the very same one (same family and tier, no traits to tell them apart) comes one tier higher instead.
     */
    static WeaponSpec roll(Random random, int depth, int run, WeaponFamily family, @Nullable WeaponSpec current) {
        int[] row = run <= 1 ? FIRST_RUN_TABLE[Depth.zone(depth).ordinal()]
                : RUN_TABLE[Math.min(run, RUN_TABLE.length + 1) - 2];
        // Columns: tier 2, 3, 4, 4 with two traits, 5, 6.
        int[] tiers = {2, 3, 4, 4, 5, 6};
        int roll = random.nextInt(100);
        int column = 0;
        for (int sum = row[0]; column < row.length - 1 && roll >= sum; sum += row[++column]) {
            // Walks to the column the roll falls in.
        }
        int tier = tiers[column];
        boolean twoTraits = column == 3 || tier >= TWO_TRAIT_TIER;
        int currentTier = current == null ? 1 : current.tier;
        tier = Math.max(tier, currentTier);
        if (current != null && tier == currentTier && tier < TRAIT_TIER && family == current.family) {
            tier++;
        }
        List<WeaponTrait> pool = new ArrayList<>();
        if (tier >= TRAIT_TIER) {
            for (WeaponTrait trait : WeaponTrait.values()) {
                if (trait.fits(family) && !(current != null && tier == currentTier && current.has(trait))) {
                    pool.add(trait);
                }
            }
        }
        List<WeaponTrait> traits = new ArrayList<>();
        int count = twoTraits ? 2 : 1;
        while (traits.size() < count && !pool.isEmpty()) {
            traits.add(pool.remove(random.nextInt(pool.size())));
        }
        return new WeaponSpec(family, tier, traits);
    }

    // ---- text form ----------------------------------------------------------------------

    /** "family;tier;trait,trait". */
    String encode() {
        StringBuilder text = new StringBuilder(family.id).append(';').append(tier).append(';');
        for (int i = 0; i < traits.size(); i++) {
            text.append(i == 0 ? "" : ",").append(traits.get(i).id);
        }
        return text.toString();
    }

    static @Nullable WeaponSpec decode(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.split(";", -1);
        WeaponFamily family = parts.length == 3 ? WeaponFamily.byId(parts[0]) : null;
        if (family == null) {
            return null;
        }
        int tier;
        try {
            tier = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return null;
        }
        List<WeaponTrait> traits = new ArrayList<>();
        for (String id : parts[2].split(",")) {
            WeaponTrait trait = WeaponTrait.byId(id);
            if (trait != null) {
                traits.add(trait);
            }
        }
        return new WeaponSpec(family, tier, traits);
    }

    /** The weapon an item or a projectile carries, or null. */
    static @Nullable WeaponSpec of(@Nullable PersistentDataHolder holder) {
        return holder == null ? null : decode(holder.getPersistentDataContainer().get(KEY, PersistentDataType.STRING));
    }

    static @Nullable WeaponSpec of(@Nullable ItemStack item) {
        return item == null || item.isEmpty() ? null
                : decode(item.getPersistentDataContainer().get(KEY, PersistentDataType.STRING));
    }

    // ---- the offer ----------------------------------------------------------------------

    @Override
    public String family() {
        return family.id;
    }

    @Override
    public int tier() {
        return tier;
    }

    @Override
    public int price(int depth) {
        int base = BASE_PRICE[tier - 1];
        return base == 0 ? 0 : Depth.price(base, depth);
    }

    /** "명장의 도끼 · 출혈", "전승의 비도 · 관통 II". */
    @Override
    public String name() {
        StringBuilder name = new StringBuilder(title());
        for (WeaponTrait trait : traits) {
            name.append(" · ").append(trait.label).append(strength() >= 2 ? " " + WeaponTrait.roman(strength()) : "");
        }
        return name.toString();
    }

    /** The name without the traits: "명장의 도끼". */
    String title() {
        return TIER_NAMES[tier - 1] + ' ' + family.label;
    }

    TextColor color() {
        return TIER_COLORS[tier - 1];
    }

    /** The lines under the name: tier and family, the numbers, one line per trait. */
    List<Component> lore() {
        List<Component> lore = new ArrayList<>();
        lore.add(line(tier + "단계 · " + family.label, NamedTextColor.GRAY));
        lore.add(line(numbers(), NamedTextColor.WHITE));
        if (family.melee()) {
            lore.add(line(STANCE + ": " + stance(), NamedTextColor.GREEN));
        }
        if (family == WeaponFamily.RESONANCE) {
            lore.add(line("우클릭으로 모았다가 떼면 일직선 음파를 쏴요. 경로의 적을 모두 뚫어요.", NamedTextColor.GRAY));
            lore.add(line("잔향: " + echo(), NamedTextColor.LIGHT_PURPLE));
        }
        if (family == WeaponFamily.DAGGER) {
            lore.add(line("우클릭을 누르고 있으면 여섯 자루를 한 자루씩 던져요.", NamedTextColor.GRAY));
            lore.add(line("귀환: " + comeBack(), NamedTextColor.LIGHT_PURPLE));
        }
        for (WeaponTrait trait : traits) {
            lore.add(line(trait.describe(strength()), NamedTextColor.AQUA));
        }
        if (family == WeaponFamily.DAGGER && traits.stream().anyMatch(WeaponDaggers::onlyComingBack)) {
            lore.add(line(ONCE_BACK, NamedTextColor.GRAY));
        }
        lore.add(line("내구도가 닳지 않아요.", NamedTextColor.DARK_GRAY));
        return lore;
    }

    private String numbers() {
        return switch (family) {
            case SWORD, AXE -> "피해 " + number(power()) + " · 공격 속도 " + number(family.attackSpeed);
            case TRIDENT -> "근접 " + number(power()) + " · 던지기 ×" + number(rangedFactor()) + " · 공격 속도 "
                    + number(family.attackSpeed) + " · 충성 III";
            case DAGGER -> "한 자루 피해 " + PowerType.number(power() * WeaponDaggers.THROWN) + " · 돌아올 때 "
                    + PowerType.number(power() * WeaponDaggers.BACK) + " · " + number(WeaponDaggers.THROW_TICKS / 20.0)
                    + "초마다 · 사거리 " + number(WeaponDaggers.RANGE);
            case RESONANCE -> "음파 피해 " + number(power()) + " · 충전 " + number(family.chargeTicks(tier) / 20.0)
                    + "초 · 사거리 " + number(WeaponResonance.BASE_RANGE);
        };
    }

    private static String stance() {
        return "받는 피해 -" + Math.round((1 - WeaponArsenal.MELEE_TAKEN) * 100) + "%, 근접 피해 +"
                + Math.round(WeaponArsenal.MELEE_DAMAGE * 100) + "%, 근접 적중 시 피해의 "
                + Math.round(WeaponArsenal.MELEE_HEAL * 100) + "% 회복";
    }

    private static String echo() {
        return number(WeaponResonance.ECHO_DELAY_TICKS / 20.0) + "초 뒤 같은 자리에 "
                + Math.round(WeaponResonance.ECHO_FRACTION * 100) + "% 음파가 한 번 더";
    }

    private static String comeBack() {
        return "좌클릭하면 모두 돌아오며 박힌 적과 길에 있는 적을 한 번 더 베어요";
    }

    /** This weapon in the equipment window: the traits first, then what the family brings along. */
    Wire.GearPiece gear(Player player) {
        // One dagger's whole way, there and back.
        String line = "피해 " + (family == WeaponFamily.DAGGER
                ? PowerType.number(power() * (WeaponDaggers.THROWN + WeaponDaggers.BACK)) : number(power()));
        if (!traits.isEmpty()) {
            line += " · " + String.join("·", traits.stream().map(trait -> trait.label).toList()) + " " + WeaponTrait.roman(strength());
        }
        List<Wire.GearNote> notes = new ArrayList<>();
        for (WeaponTrait trait : traits) {
            String[] parts = trait.describe(strength()).split(": ", 2);
            notes.add(GearSheet.note("RED", parts[0], parts[1]));
        }
        if (family.melee()) {
            notes.add(GearSheet.note("GREEN", STANCE, stance()));
        }
        if (family == WeaponFamily.RESONANCE) {
            notes.add(GearSheet.note("VIOLET", "잔향", echo()));
        }
        if (family == WeaponFamily.DAGGER) {
            notes.add(GearSheet.note("VIOLET", "귀환", comeBack()));
            if (traits.stream().anyMatch(WeaponDaggers::onlyComingBack)) {
                notes.add(GearSheet.note(ONCE_BACK));
            }
        }
        if (family.ranged()) {
            notes.add(GearSheet.note(numbers()));
        }
        if (tier < TRAIT_TIER) {
            notes.add(GearSheet.note("SOFT", "특성", TRAIT_TIER + "단계 무기부터 붙어요"));
        }
        String icon = family == WeaponFamily.DAGGER ? WeaponDaggers.icon(player) : family.material(tier).getKey().getKey();
        return new Wire.GearPiece("WEAPON", icon, title(), null, tier, MAX_TIER,
                line, notes);
    }

    @Override
    public ItemStack item() {
        ItemStack item = new ItemStack(family.material(tier));
        item.editMeta(meta -> {
            meta.displayName(line(name(), color()));
            meta.lore(lore());
            meta.setUnbreakable(true);
            if (family.melee()) {
                meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(DAMAGE_MODIFIER,
                        power() - BASE_ATTACK_DAMAGE, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
                meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(SPEED_MODIFIER,
                        family.attackSpeed - BASE_ATTACK_SPEED, AttributeModifier.Operation.ADD_NUMBER,
                        EquipmentSlotGroup.MAINHAND));
            }
            if (family == WeaponFamily.TRIDENT) {
                meta.addEnchant(Enchantment.LOYALTY, WeaponFamily.LOYALTY, true);
            }
            // The glint tells the tiers of look-alike weapons apart, so the enchantments must not add their own.
            meta.setEnchantmentGlintOverride(tier >= TRAIT_TIER);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE);
            meta.getPersistentDataContainer().set(DungeonItems.TAG, PersistentDataType.STRING, "weapon");
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, encode());
        });
        if (family == WeaponFamily.RESONANCE) {
            WeaponResonance.makeChargeable(item);
        } else if (family == WeaponFamily.DAGGER) {
            WeaponDaggers.sharpen(item);
        }
        return item;
    }

    static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /** 13.5 → "13.5", 8.0 → "8". */
    static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }
}
