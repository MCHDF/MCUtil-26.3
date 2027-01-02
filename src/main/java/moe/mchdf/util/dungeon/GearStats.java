package moe.mchdf.util.dungeon;

import moe.mchdf.util.dungeon.Stats.Stat;
import moe.mchdf.util.mod.Wire;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/** The numbers of one player as the equipment window lists them, each with what it is made of. */
final class GearStats {

    private static final String NOTHING_YET = "아직 오른 것이 없어요";

    private final DungeonApi api;
    private final Player player;
    private final Stats stats;
    private final GearSheet sheet;

    GearStats(DungeonApi api, Player player, PlayerState state, GearSheet sheet) {
        this.api = api;
        this.player = player;
        this.stats = state.stats;
        this.sheet = sheet;
    }

    List<Wire.GearRow> rows() {
        List<Wire.GearRow> rows = new ArrayList<>(List.of(health(), dealt(), hit(), taken(), critical()));
        if (sheet.spec != null) {
            rows.add(pace(sheet.spec));
        }
        rows.add(speed());
        rows.add(silver());
        rare(rows);
        return rows;
    }

    private Wire.GearRow health() {
        List<Wire.GearNote> parts = new ArrayList<>();
        // Stats.BASE_MAX_HEALTH, and whatever else of the player's own counts.
        parts.add(GearSheet.part("기본", number(api.maxHealth(player) - stats.raw(Stat.MAX_HEALTH))));
        shares(Stat.MAX_HEALTH).forEach((source, value) -> {
            if (source.equals(PowerModule.SOURCE_MAX_HEALTH)) {
                powerHealth(parts, value);
            } else {
                parts.add(GearSheet.part(name(source), signed(value)));
            }
        });
        if (player.getAbsorptionAmount() > 0) {
            parts.add(GearSheet.part("흡수", "+" + number(player.getAbsorptionAmount())));
        }
        return new Wire.GearRow("체력", number(player.getHealth()) + "/" + number(api.maxHealth(player)), null, parts);
    }

    /** The power-ups put their health into one share, because it is capped as a whole. */
    private void powerHealth(List<Wire.GearNote> parts, double total) {
        double sum = 0;
        for (PowerType type : List.of(PowerType.THICK_SKIN, PowerType.BLOOD_PACT, PowerType.SLOW_HEART)) {
            int count = sheet.stacks.getOrDefault(type, 0);
            double health = count * switch (type) {
                case THICK_SKIN -> PowerType.SKIN_HEALTH;
                case BLOOD_PACT -> PowerType.PACT_HEALTH;
                default -> PowerType.HEART_HEALTH;
            };
            if (count > 0) {
                parts.add(GearSheet.part(name(type), signed(health)));
                sum += health;
            }
        }
        if (sum > total) {
            parts.add(GearSheet.part("파워업으로 올릴 수 있는 최대", signed(total)));
        }
    }

    private Wire.GearRow dealt() {
        List<Wire.GearNote> parts = percents(Stat.DAMAGE);
        double cap = stats.damageCap();
        if (stats.raw(Stat.DAMAGE) > cap) {
            parts.add(GearSheet.part("올릴 수 있는 최대", signedPercent(cap)));
        }
        shares(Stat.DAMAGE_MULT).forEach((source, value) -> parts.add(GearSheet.part(name(source), times(value))));
        return new Wire.GearRow("주는 피해", times(stats.damageFactor()), "RED", orNothing(parts));
    }

    private Wire.GearRow hit() {
        if (sheet.spec != null && sheet.spec.family == WeaponFamily.DAGGER) {
            return dagger(api.weaponPower(player));
        }
        List<Wire.GearNote> parts = new ArrayList<>();
        parts.add(GearSheet.part(sheet.weapon.name(), number(sheet.spec == null ? 1 : sheet.spec.power())));
        if (stats.damageFactor() != 1) {
            parts.add(GearSheet.part("주는 피해", times(stats.damageFactor())));
        }
        return new Wire.GearRow("한 방 피해", number(api.weaponPower(player)), null, parts);
    }

    /** Six small hits instead of one; what power-ups deal is counted from the weapon's whole damage. */
    private Wire.GearRow dagger(double power) {
        List<Wire.GearNote> parts = new ArrayList<>(List.of(GearSheet.part("던질 때", number(sheet.spec.power() * WeaponDaggers.THROWN)),
                GearSheet.part("돌아올 때", number(sheet.spec.power() * WeaponDaggers.BACK))));
        if (stats.damageFactor() != 1) {
            parts.add(GearSheet.part("주는 피해", times(stats.damageFactor())));
        }
        parts.add(GearSheet.part("파워업이 세는 무기 피해", number(power)));
        return new Wire.GearRow("한 자루 피해", number(power * (WeaponDaggers.THROWN + WeaponDaggers.BACK)), null, parts);
    }

    private Wire.GearRow taken() {
        List<Wire.GearNote> parts = new ArrayList<>();
        shares(Stat.TAKEN_MULT).forEach((source, value) -> parts.add(GearSheet.part(name(source), signedPercent(value - 1))));
        shares(Stat.TAKEN_REDUCTION).forEach((source, value) -> parts.add(GearSheet.part(name(source), signedPercent(-value))));
        if (stats.raw(Stat.TAKEN_REDUCTION) > Stats.REDUCTION_CAP) {
            parts.add(GearSheet.part("파워업으로 줄일 수 있는 최대", signedPercent(-Stats.REDUCTION_CAP)));
        }
        return new Wire.GearRow("받는 피해", times(stats.takenFactor()), "BLUE", orNothing(parts));
    }

    private Wire.GearRow critical() {
        int count = sheet.stacks.getOrDefault(PowerType.CRITICAL, 0);
        String chance = PowerType.percent(PowerType.CRIT_CHANCE * count);
        return new Wire.GearRow("치명타 확률", chance, null, count == 0 ? List.of(GearSheet.note(NOTHING_YET))
                : List.of(GearSheet.part(name(PowerType.CRITICAL), chance),
                        GearSheet.part("치명타 피해", times(PowerType.CRIT_FACTOR))));
    }

    /** How fast the weapon can be used again: swings a second, or how long a shot takes. */
    private Wire.GearRow pace(WeaponSpec weapon) {
        List<Wire.GearNote> parts = percents(Stat.ATTACK_SPEED);
        if (weapon.family == WeaponFamily.RESONANCE) {
            parts.addFirst(GearSheet.part("기본", seconds(weapon.family.chargeTicks(weapon.tier))));
            return new Wire.GearRow("충전 시간", seconds(WeaponResonance.chargeTicks(stats, weapon)), null, parts);
        }
        if (!weapon.family.melee()) {
            return new Wire.GearRow("던지는 간격", seconds(WeaponDaggers.THROW_TICKS), null, List.of(GearSheet.note("공격 속도가 올라도 그대로예요")));
        }
        parts.addAll(percents(Stat.MELEE_ATTACK_SPEED));
        parts.addFirst(GearSheet.part(weapon.family.label + ", 1초에 휘두르는 횟수", number(weapon.family.attackSpeed)));
        double faster = Math.max(-0.9, stats.raw(Stat.ATTACK_SPEED) + stats.raw(Stat.MELEE_ATTACK_SPEED));
        return new Wire.GearRow("공격 속도", number(weapon.family.attackSpeed * (1 + faster)), null, parts);
    }

    private Wire.GearRow speed() {
        List<Wire.GearNote> parts = percents(Stat.SPEED);
        if (!parts.isEmpty()) {
            parts.add(GearSheet.part("올릴 수 있는 최대", signedPercent(Stats.SPEED_CAP)));
        }
        return new Wire.GearRow("이동 속도", signedPercent(stats.speed()), null, orNothing(parts));
    }

    private Wire.GearRow silver() {
        List<Wire.GearNote> parts = percents(Stat.SILVER);
        shares(Stat.MOB_SILVER).forEach((source, value) -> parts.add(GearSheet.part(name(source), "몹 은화 " + times(value))));
        int tokens = Services.treasures == null ? 0 : Services.treasures.discountTokens(player);
        if (tokens > 0) {
            parts.add(GearSheet.part("할인 증표", tokens + "장"));
        }
        if (parts.isEmpty()) {
            parts.add(GearSheet.note("몹과 상자에서 얻어요"));
        }
        return new Wire.GearRow("은화", String.valueOf(api.silver(player)), null, parts);
    }

    /** The numbers most players never change: listed only while they are not as usual. */
    private void rare(List<Wire.GearRow> rows) {
        if (stats.reach() > 0) {
            List<Wire.GearNote> parts = new ArrayList<>();
            shares(Stat.REACH).forEach((source, value) -> parts.add(GearSheet.part(name(source), signed(value) + "블록")));
            rows.add(new Wire.GearRow("근접 사거리", signed(stats.reach()) + "블록", null, parts));
        }
        if (sheet.spec != null && sheet.spec.family == WeaponFamily.RESONANCE) {
            List<Wire.GearNote> range = new ArrayList<>(List.of(GearSheet.part("기본", number(WeaponResonance.BASE_RANGE) + "블록")));
            shares(Stat.RESONANCE_RANGE).forEach((source, value) -> range.add(GearSheet.part(name(source), signed(value) + "블록")));
            rows.add(new Wire.GearRow("음파 사거리", number(WeaponResonance.range(stats.raw(Stat.RESONANCE_RANGE))) + "블록", null, range));
            List<Wire.GearNote> more = percents(Stat.OVERCHARGE);
            if (!more.isEmpty()) {
                rows.add(new Wire.GearRow("과충전 최대", signedPercent(stats.raw(Stat.OVERCHARGE)), null, more));
            }
        }
        if (sheet.spec != null && sheet.spec.family == WeaponFamily.DAGGER) {
            power(rows, "한 자루 더 던질 확률", Stat.MULTI_SHOT);
            power(rows, "박힌 비도마다 돌아올 때", Stat.DEEP_STAB);
        }
        List<Wire.GearNote> heal = new ArrayList<>();
        shares(Stat.HEAL).forEach((source, value) -> heal.add(GearSheet.part(name(source), times(value))));
        if (!heal.isEmpty()) {
            rows.add(new Wire.GearRow("받는 회복", times(stats.raw(Stat.HEAL)), null, heal));
        }
    }

    private void power(List<Wire.GearRow> rows, String name, Stat stat) {
        List<Wire.GearNote> parts = percents(stat);
        if (!parts.isEmpty()) {
            rows.add(new Wire.GearRow(name, signedPercent(stats.raw(stat)), null, parts));
        }
    }

    /** The shares of a stat by their source: what is worn first, the blessing of the run last. */
    private SortedMap<String, Double> shares(Stat stat) {
        SortedMap<String, Double> shares = new TreeMap<>(Comparator.comparingInt(GearStats::rank).thenComparing(Comparator.naturalOrder()));
        shares.putAll(stats.shares(stat));
        return shares;
    }

    private static int rank(String source) {
        return source.startsWith("shop:") ? 0 : source.startsWith("power:") ? 1 : source.startsWith("core:") ? 3 : 2;
    }

    // ---- who a share comes from ---------------------------------------------------------

    /** What the player knows the source of a share as ({@link Stats} has only its id). */
    private String name(String source) {
        for (PowerType type : PowerType.values()) {
            if (type.source().equals(source)) {
                return name(type);
            }
        }
        for (FateCard card : FateCard.values()) {
            // One card has a second share that comes and goes, under a longer id.
            if (source.startsWith(card.source())) {
                return card.label;
            }
        }
        for (TreasureCurse curse : TreasureCurse.values()) {
            if (source.equals(TreasureCurse.PREFIX + curse.id)) {
                return curse.label;
            }
        }
        return switch (source) {
            case PowerModule.SOURCE_WAR_CRY_AURA -> PowerType.WAR_CRY.label;
            case BoonType.SOURCE -> sheet.boon.name();
            case ShopArmor.SOURCE -> sheet.armor.name();
            case WeaponArsenal.MELEE_SOURCE -> WeaponSpec.STANCE;
            case CoreRunBlessing.SOURCE -> "회차 가호";
            case RelicUse.IDOL_SOURCE -> RelicType.GREED_IDOL.label;
            case ConsumableUse.STONESKIN_SOURCE -> ConsumableType.STONESKIN.label;
            case ConsumableUse.BERSERK_SOURCE -> ConsumableType.BERSERK.label;
            case SecretModule.ALTAR_SOURCE -> "피의 제단";
            default -> "그 밖";
        };
    }

    private String name(PowerType type) {
        return type.max > 1 ? type.label + " " + sheet.stacks.getOrDefault(type, 0) + "개" : type.label;
    }

    // ---- numbers ------------------------------------------------------------------------

    private List<Wire.GearNote> percents(Stat stat) {
        List<Wire.GearNote> parts = new ArrayList<>();
        shares(stat).forEach((source, value) -> parts.add(GearSheet.part(name(source), signedPercent(value))));
        return parts;
    }

    private static List<Wire.GearNote> orNothing(List<Wire.GearNote> parts) {
        return parts.isEmpty() ? List.of(GearSheet.note(NOTHING_YET)) : parts;
    }

    private static String number(double value) {
        return PowerType.number(value);
    }

    /** 2 → "+2", −4 → "−4". */
    private static String signed(double value) {
        return (value < 0 ? "−" : "+") + number(Math.abs(value));
    }

    /** 0.24 → "+24%". */
    private static String signedPercent(double fraction) {
        return (fraction < 0 ? "−" : "+") + PowerType.percent(Math.abs(fraction));
    }

    /** 1.612 → "×1.61". */
    private static String times(double factor) {
        return "×" + BigDecimal.valueOf(factor).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static String seconds(int ticks) {
        return number(ticks / 20.0) + "초";
    }
}
