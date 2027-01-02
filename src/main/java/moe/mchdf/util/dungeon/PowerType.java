package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The power-ups of a dungeon entry: picked one at a time, stacked up to {@link #max}, kept until the player
 * leaves. This is the table only (name, category, rarity, stack limit, texts and the numbers per stack); what
 * each one does is in {@link PowerEffects} and {@link PowerModule}.
 */
enum PowerType {

    // ---- attack ---------------------------------------------------------------------------
    SHARP_BLADE("sharp_blade", "날카로운 칼날", Category.ATTACK, Rarity.COMMON, 5, null,
            "모든 무기 피해 +8%"),
    CRITICAL("critical", "급소 노리기", Category.ATTACK, Rarity.COMMON, 5, null,
            "치명타 확률 +6%. 치명타는 피해 ×1.5"),
    GIANT_HUNTER("giant_hunter", "거인 사냥꾼", Category.ATTACK, Rarity.COMMON, 3, null,
            "엘리트 몹과 보스에게 피해 +12%"),
    EXECUTIONER("executioner", "처형자", Category.ATTACK, Rarity.RARE, 2, null,
            "체력 25% 이하인 적에게 피해 +30%. 보스에게는 절반"),
    BERSERK("berserk", "광전사", Category.ATTACK, Rarity.RARE, 1, null,
            "내 체력이 절반 이하면 피해 +25%, 공격 속도 +15%"),
    ECHO("echo", "메아리", Category.ATTACK, Rarity.MYSTIC, 2, null,
            "적중 시 20% 확률로 0.4초 뒤 같은 피해의 60%가 한 번 더 들어가요"),
    QUICK_HANDS("quick_hands", "날랜 손", Category.ATTACK, Rarity.COMMON, 4, null,
            "근접 무기 공격 속도 +10%. 비도·공명포에는 효과가 없어요"),
    LONG_REACH("long_reach", "긴 팔", Category.ATTACK, Rarity.COMMON, 3, null,
            "근접 공격 사거리 +0.5블록. 비도·공명포에는 효과가 없어요"),
    ARCANE_SHOT("arcane_shot", "마력 사격", Category.ATTACK, Rarity.RARE, 2, null,
            "던진 삼지창·공명포·돌아오는 비도가 맞히면 25% 확률로 폭발·빙결·번개·출혈·약점 표식 중 하나가 터져요"),

    // ---- defence and healing --------------------------------------------------------------
    THICK_SKIN("thick_skin", "단단한 피부", Category.DEFENSE, Rarity.COMMON, 5, null,
            "최대 체력 +2(하트 1칸). 고르는 순간 늘어난 만큼 회복해요"),
    IRON_CLAD("iron_clad", "철갑", Category.DEFENSE, Rarity.COMMON, 4, null,
            "받는 피해 -7%"),
    THORNS("thorns", "가시", Category.DEFENSE, Rarity.COMMON, 3, null,
            "근접 공격을 받으면 받은 피해의 40%를 되돌려요. 보스에게는 절반"),
    LIFESTEAL("lifesteal", "흡혈", Category.DEFENSE, Rarity.COMMON, 5, null,
            "준 피해의 3%만큼 체력 회복"),
    SHIELD("shield", "보호막 발생기", Category.DEFENSE, Rarity.RARE, 2, null,
            "전투 방에 들어가면 흡수 체력 4(하트 2칸)를 받아요. 방이 끝나면 사라져요"),
    SECOND_WIND("second_wind", "두 번째 숨", Category.DEFENSE, Rarity.MYSTIC, 1, null,
            "죽을 피해를 받으면 체력 6(하트 3칸)으로 버티고 1.5초 무적. 층마다 1번"),

    // ---- movement -------------------------------------------------------------------------
    LIGHT_FOOT("light_foot", "가벼운 발", Category.MOVE, Rarity.COMMON, 4, null,
            "이동 속도 +7%"),
    DASH("dash", "질주", Category.MOVE, Rarity.RARE, 2, null,
            "웅크리기를 빠르게 두 번 누르면 보는 방향으로 돌진해요. 돌진 중 0.4초 무적. 쿨다운 6초(2개면 4초)"),

    // ---- kill effects ---------------------------------------------------------------------
    SOUL_HARVEST("soul_harvest", "영혼 수확", Category.KILL, Rarity.COMMON, 3, null,
            "적을 처치하면 체력 1 회복"),
    KILL_EXPLOSION("kill_explosion", "처치 폭발", Category.KILL, Rarity.RARE, 3, null,
            "처치한 적 자리에서 폭발해요. 반경 3 안 적에게 무기 피해 50%(개수마다 +25%, 반경 +0.5)"),
    POISON_CLOUD("poison_cloud", "독 구름", Category.KILL, Rarity.RARE, 2, null,
            "처치한 자리에 3초간 독 구름이 남아요(2개면 5초). 안의 적은 초당 무기 피해 15%"),
    CHAIN_LIGHTNING("chain_lightning", "연쇄 번개", Category.KILL, Rarity.MYSTIC, 2, null,
            "처치 시 25% 확률로 가까운 적 최대 3마리에 번개, 무기 피해 60%"),

    // ---- weapon-specific ------------------------------------------------------------------
    SWORD_WAVE("sword_wave", "검기", Category.WEAPON, Rarity.RARE, 1, "sword",
            "공격 게이지가 다 찬 채로 휘두르면 검기가 7블록 날아가 무기 피해 60%. 쿨다운 1.5초"),
    AXE_SLAM("axe_slam", "내려찍기", Category.WEAPON, Rarity.RARE, 1, "axe",
            "떨어지는 중에 공격하면 반경 3 충격파, 무기 피해 80%에 살짝 띄워요. 쿨다운 5초"),
    MULTI_SHOT("multi_shot", "멀티 샷", Category.WEAPON, Rarity.RARE, 2, "dagger",
            "비도를 던지면 25% 확률로 한 자루가 더 나가요. 덤으로 나간 비도도 돌아오며 한 번 더 베고 사라져요"),
    DEEP_STAB("deep_stab", "깊이 박기", Category.WEAPON, Rarity.COMMON, 4, "dagger",
            "비도를 불러들이면 적에게 박혀 있던 한 자루마다 그 적이 받는 피해 +3%(여섯 자루까지)"),
    WHIRL("whirl", "칼바람", Category.WEAPON, Rarity.RARE, 1, "dagger",
            "비도를 네 자루 이상 불러들이면 2초 동안 내 둘레를 돌며 2.5블록 안의 적을 0.5초마다 베어요. 한 번에 무기 피해 20%"),
    RESONANT_BURST("resonant_burst", "공명 폭발", Category.WEAPON, Rarity.RARE, 2, "resonance",
            "잔향이 적에게 닿으면 그 자리에서 공명이 터져 반경 2.5 안 다른 적에게 무기 피해 35%(2개면 55%)"),
    OVERCHARGE("overcharge", "과충전", Category.WEAPON, Rarity.COMMON, 4, "resonance",
            "공명포가 다 찬 뒤에도 계속 모으면 0.5초에 걸쳐 피해가 최대 +25%까지 올라요. 잔향도 같이 세져요"),
    SONIC_REACH("sonic_reach", "멀리 울림", Category.WEAPON, Rarity.COMMON, 4, "resonance",
            "공명포 사거리 +3블록(기본 9블록, 최대 21블록)"),
    TIDAL("tidal", "해일", Category.WEAPON, Rarity.RARE, 1, "trident",
            "던진 삼지창이 닿은 자리에 반경 2.5 물보라. 무기 피해 50%에 구속 II 2초"),

    // ---- party support --------------------------------------------------------------------
    WAR_CRY("war_cry", "전투 함성", Category.PARTY, Rarity.RARE, 2, null,
            "나와 12블록 안 파티원의 피해 +10%. 여러 명이 가지면 가장 높은 것 하나만"),
    GUARDIAN_BOND("guardian_bond", "수호 결속", Category.PARTY, Rarity.RARE, 1, null,
            "8블록 안 파티원이 받는 피해의 15%를 내가 대신 받아요. 대신 내가 받는 피해 -10%"),
    REVIVE_OATH("revive_oath", "부활의 맹세", Category.PARTY, Rarity.MYSTIC, 1, null,
            "파티원이 죽을 피해를 받으면 체력 4로 버티게 해요. 층마다 1번. 나에게는 안 돼요"),

    // ---- trades ---------------------------------------------------------------------------
    BLOOD_PACT("blood_pact", "피의 계약", Category.TRADE, Rarity.TRADE, 1, null,
            "피해 +35%. 대신 최대 체력 -6(하트 3칸)"),
    GLASS_CANNON("glass_cannon", "유리 대포", Category.TRADE, Rarity.TRADE, 1, null,
            "피해 +50%. 대신 받는 피해 +35%"),
    GREED("greed", "탐욕의 대가", Category.TRADE, Rarity.TRADE, 1, null,
            "은화 획득 +40%(나만). 대신 회복 물약 회복량 -50%"),
    SLOW_HEART("slow_heart", "느린 심장", Category.TRADE, Rarity.TRADE, 1, null,
            "최대 체력 +8(하트 4칸). 대신 이동 속도 -15%");

    /** The sections of the indicator's list; also decides the icon of a candidate. */
    enum Category {
        ATTACK("공격", Material.BLAZE_POWDER),
        DEFENSE("방어·회복", Material.GLISTERING_MELON_SLICE),
        MOVE("이동", Material.FEATHER),
        KILL("처치 효과", Material.FIRE_CHARGE),
        /** The icon is the weapon of the power-up's family. */
        WEAPON("무기 전용", Material.IRON_SWORD),
        PARTY("파티 지원", Material.BELL),
        TRADE("거래", Material.FERMENTED_SPIDER_EYE);

        final String label;
        final Material icon;

        Category(String label, Material icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    /** 보통 · 귀함 · 신비 roll by the depth table; 거래 only takes the offer's trade slot. */
    enum Rarity {
        COMMON("보통", NamedTextColor.WHITE),
        RARE("귀함", NamedTextColor.BLUE),
        MYSTIC("신비", NamedTextColor.GOLD),
        TRADE("거래", NamedTextColor.RED);

        final String label;
        final NamedTextColor color;

        Rarity(String label, NamedTextColor color) {
            this.label = label;
            this.color = color;
        }
    }

    // ---- numbers per stack, as on the design board -----------------------------------------

    static final double BLADE_DAMAGE = 0.08;
    static final double CRIT_CHANCE = 0.06;
    static final double CRIT_FACTOR = 1.5;
    static final double GIANT_DAMAGE = 0.12;
    static final double EXECUTE_THRESHOLD = 0.25;
    static final double EXECUTE_DAMAGE = 0.30;
    static final double BERSERK_DAMAGE = 0.25;
    static final double BERSERK_ATTACK_SPEED = 0.15;
    static final double QUICK_ATTACK_SPEED = 0.10;
    static final double REACH_BLOCKS = 0.5;
    static final double SONIC_REACH_BLOCKS = 3;
    static final double OVERCHARGE_DAMAGE = 0.25;
    static final double MULTI_SHOT_CHANCE = 0.25;
    static final double DEEP_STAB_DAMAGE = 0.03;
    static final double ARCANE_CHANCE = 0.25;
    static final double ECHO_CHANCE = 0.20;
    static final double ECHO_FRACTION = 0.60;
    static final int ECHO_DELAY_TICKS = 8;
    static final double SKIN_HEALTH = 2;
    static final double IRON_REDUCTION = 0.07;
    static final double THORNS_FRACTION = 0.40;
    static final double LIFESTEAL_FRACTION = 0.03;
    static final double SHIELD_ABSORPTION = 4;
    static final double SECOND_WIND_HEALTH = 6;
    static final int SECOND_WIND_INVULNERABLE_TICKS = 30;
    static final double FOOT_SPEED = 0.07;
    static final double SOUL_HEAL = 1;
    static final double WAR_CRY_DAMAGE = 0.10;
    static final double WAR_CRY_RANGE = 12;
    static final double BOND_SHARE = 0.15;
    static final double BOND_RANGE = 8;
    static final double BOND_REDUCTION = 0.10;
    static final double OATH_HEALTH = 4;
    static final double PACT_DAMAGE = 0.35;
    static final double PACT_HEALTH = -6;
    static final double GLASS_DAMAGE = 0.50;
    static final double GLASS_TAKEN = 1.35;
    static final double GREED_SILVER = 0.40;
    static final double GREED_HEAL = 0.50;
    static final double HEART_HEALTH = 8;
    static final double HEART_SPEED = -0.15;

    final String id;
    final String label;
    final Category category;
    final Rarity rarity;
    /** Most stacks one player can hold; a maxed power-up is no longer offered. */
    final int max;
    /** The weapon family this one belongs to ("sword", "axe", ...), or null for any weapon. */
    final @Nullable String family;
    /** The full effect, as shown in the shop and the chat list. */
    final String text;

    PowerType(String id, String label, Category category, Rarity rarity, int max, @Nullable String family,
              String text) {
        this.id = id;
        this.label = label;
        this.category = category;
        this.rarity = rarity;
        this.max = max;
        this.family = family;
        this.text = text;
    }

    /** Offered and active only with two or more players on their feet. */
    boolean partyOnly() {
        return category == Category.PARTY;
    }

    /**
     * Whether this power-up does anything for someone holding a weapon of the family; one that does not is
     * never offered to them. 날랜 손 and 긴 팔 are melee only, 마력 사격 works only on hits from afar.
     */
    boolean fitsFamily(String family) {
        boolean dagger = family.equals("dagger");
        boolean resonance = family.equals("resonance");
        return switch (this) {
            case QUICK_HANDS -> !dagger && !resonance;
            case LONG_REACH -> !dagger && !resonance;
            case ARCANE_SHOT -> dagger || resonance || family.equals("trident");
            default -> true;
        };
    }

    /** The {@link Stats} source id of this power-up's share. */
    String source() {
        return "power:" + id;
    }

    /** The short "what I have now" text for {@code stacks} of this power-up. */
    String summary(int stacks) {
        int n = Math.clamp(stacks, 1, max);
        return switch (this) {
            case SHARP_BLADE -> "피해 +" + percent(BLADE_DAMAGE * n);
            case CRITICAL -> "치명타 확률 " + percent(CRIT_CHANCE * n);
            case GIANT_HUNTER -> "엘리트·보스에게 피해 +" + percent(GIANT_DAMAGE * n);
            case EXECUTIONER -> "체력 25% 이하인 적에게 피해 +" + percent(EXECUTE_DAMAGE * n);
            case BERSERK -> "체력 절반 이하면 피해 +" + percent(BERSERK_DAMAGE);
            case ECHO -> percent(ECHO_CHANCE * n) + " 확률로 한 번 더";
            case QUICK_HANDS -> "공격 속도 +" + percent(QUICK_ATTACK_SPEED * n);
            case LONG_REACH -> "근접 사거리 +" + number(REACH_BLOCKS * n) + "블록";
            case ARCANE_SHOT -> "원거리 적중 시 " + percent(ARCANE_CHANCE * n) + " 확률로 마력 효과";
            case THICK_SKIN -> "최대 체력 +" + number(SKIN_HEALTH * n);
            case IRON_CLAD -> "받는 피해 -" + percent(IRON_REDUCTION * n);
            case THORNS -> "받은 피해의 " + percent(THORNS_FRACTION * n) + " 반사";
            case LIFESTEAL -> "준 피해의 " + percent(LIFESTEAL_FRACTION * n);
            case SHIELD -> "전투 방마다 흡수 체력 " + number(SHIELD_ABSORPTION * n);
            case SECOND_WIND -> "죽을 피해를 한 번 버텨요";
            case LIGHT_FOOT -> "이동 속도 +" + percent(FOOT_SPEED * n);
            case DASH -> "웅크리기 두 번으로 돌진, 쿨다운 " + (PowerEffects.dashCooldownTicks(n, false) / 20) + "초";
            case SOUL_HARVEST -> "처치하면 체력 " + number(SOUL_HEAL * n) + " 회복";
            case KILL_EXPLOSION -> "처치하면 폭발(무기 피해 " + percent(PowerEffects.explosionFraction(n)) + ")";
            case POISON_CLOUD -> "처치한 자리에 " + PowerEffects.cloudSeconds(n) + "초 독 구름";
            case CHAIN_LIGHTNING -> percent(PowerEffects.LIGHTNING_CHANCE * n) + " 확률로 연쇄 번개";
            case SWORD_WAVE -> "휘두르면 검기";
            case AXE_SLAM -> "떨어지며 치면 충격파";
            case MULTI_SHOT -> percent(MULTI_SHOT_CHANCE * n) + " 확률로 비도 한 자루 더";
            case DEEP_STAB -> "불러들일 때 박힌 한 자루마다 피해 +" + percent(DEEP_STAB_DAMAGE * n);
            case WHIRL -> "네 자루 이상 불러들이면 칼바람";
            case RESONANT_BURST -> "잔향이 닿은 자리에서 공명 폭발(무기 피해 " + percent(PowerEffects.burstFraction(n)) + ")";
            case SONIC_REACH -> "공명포 사거리 " + number(WeaponResonance.range(SONIC_REACH_BLOCKS * n)) + "블록";
            case OVERCHARGE -> "다 찬 뒤 더 모으면 피해 최대 +" + percent(OVERCHARGE_DAMAGE * n);
            case TIDAL -> "삼지창이 닿은 자리에 물보라";
            case WAR_CRY -> "주변 파티의 피해 +" + percent(WAR_CRY_DAMAGE * n);
            case GUARDIAN_BOND -> "파티원 피해의 15%를 대신 받기";
            case REVIVE_OATH -> "파티원의 죽음을 한 번 막아요";
            case BLOOD_PACT -> "피해 +35%, 체력 -6";
            case GLASS_CANNON -> "피해 +50%, 받는 피해 +35%";
            case GREED -> "은화 +40%, 회복 물약 -50%";
            case SLOW_HEART -> "체력 +8, 이동 속도 -15%";
        };
    }

    /** One short sentence for the card of the pick stage; the numbers follow from {@link #valueLabel}. */
    String blurb() {
        return switch (this) {
            case SHARP_BLADE -> "모든 무기 피해가 늘어요";
            case CRITICAL -> "치명타는 피해 1.5배로 들어가요";
            case GIANT_HUNTER -> "엘리트 몹과 보스에게 더 아파요";
            case EXECUTIONER -> "체력 25% 이하인 적에게 더 아파요. 보스에게는 절반";
            case BERSERK -> "내 체력이 절반 이하면 피해 +25%, 공격 속도 +15%";
            case ECHO -> "적중하면 0.4초 뒤 같은 피해의 60%가 한 번 더 들어가요";
            case QUICK_HANDS -> "근접 무기를 더 빨리 휘둘러요. 비도·공명포에는 효과가 없어요";
            case LONG_REACH -> "근접 공격이 더 멀리 닿아요. 비도·공명포에는 효과가 없어요";
            case ARCANE_SHOT -> "원거리 무기가 맞히면 폭발·빙결·번개·출혈·약점 표식 중 하나가 터져요";
            case THICK_SKIN -> "고르는 순간 늘어난 만큼 회복해요";
            case IRON_CLAD -> "받는 피해가 줄어요";
            case THORNS -> "근접 공격을 받으면 피해를 되돌려요";
            case LIFESTEAL -> "준 피해만큼 체력을 회복해요";
            case SHIELD -> "전투 방에 들어갈 때 흡수 체력을 받아요";
            case SECOND_WIND -> "죽을 피해를 받으면 하트 3칸으로 버티고 1.5초 무적. 층마다 1번";
            case LIGHT_FOOT -> "발이 빨라져요";
            case DASH -> "웅크리기를 두 번 누르면 보는 방향으로 돌진해요";
            case SOUL_HARVEST -> "적을 처치하면 회복해요";
            case KILL_EXPLOSION -> "처치한 자리에서 폭발해 주변 적을 때려요";
            case POISON_CLOUD -> "처치한 자리에 독 구름이 남아요";
            case CHAIN_LIGHTNING -> "처치하면 가까운 적 3마리에게 번개가 튀어요";
            case SWORD_WAVE -> "게이지가 다 찬 채 휘두르면 검기가 7블록 날아가요";
            case AXE_SLAM -> "떨어지며 공격하면 반경 3 충격파가 터져요";
            case MULTI_SHOT -> "비도를 던질 때 가끔 두 자루가 함께 나가요";
            case DEEP_STAB -> "비도를 많이 박아 둘수록 불러들일 때 더 아파요. 여섯 자루까지";
            case WHIRL -> "비도를 네 자루 이상 불러들이면 2초 동안 내 둘레를 돌며 적을 베어요";
            case RESONANT_BURST -> "잔향이 적에게 닿으면 그 자리에서 공명이 터져 주변 적을 때려요";
            case SONIC_REACH -> "공명포의 음파가 더 멀리 닿아요";
            case OVERCHARGE -> "공명포를 다 모은 뒤 조금 더 버티면 한 방이 세져요";
            case TIDAL -> "삼지창이 닿은 자리에 물보라가 터져요";
            case WAR_CRY -> "나와 12블록 안 파티원의 피해가 늘어요";
            case GUARDIAN_BOND -> "8블록 안 파티원 피해의 15%를 대신 받고, 내가 받는 피해 -10%";
            case REVIVE_OATH -> "파티원이 죽을 피해를 받으면 체력 4로 버티게 해요. 층마다 1번";
            case BLOOD_PACT, GLASS_CANNON, GREED, SLOW_HEART -> text;
        };
    }

    /** What the number of this power-up measures ("피해"), or null when it has none that grows with stacks. */
    @Nullable String valueLabel() {
        return switch (this) {
            case SHARP_BLADE, GIANT_HUNTER, EXECUTIONER, WAR_CRY -> "피해";
            case CRITICAL -> "치명타 확률";
            case QUICK_HANDS -> "공격 속도";
            case LONG_REACH -> "사거리";
            case ECHO, CHAIN_LIGHTNING, ARCANE_SHOT -> "확률";
            case THICK_SKIN -> "최대 체력";
            case IRON_CLAD -> "받는 피해";
            case THORNS -> "반사";
            case LIFESTEAL -> "흡혈";
            case SHIELD -> "흡수 체력";
            case LIGHT_FOOT -> "이동 속도";
            case DASH -> "쿨다운";
            case SOUL_HARVEST -> "처치 회복";
            case KILL_EXPLOSION -> "무기 피해";
            case POISON_CLOUD -> "독 구름";
            case MULTI_SHOT -> "한 자루 더";
            case DEEP_STAB -> "한 자루마다";
            case RESONANT_BURST -> "공명 폭발";
            case SONIC_REACH -> "공명포 사거리";
            case OVERCHARGE -> "과충전";
            default -> null;
        };
    }

    /** The number of {@link #valueLabel} with {@code stacks} of this power-up: "+16%". */
    String valueAmount(int stacks) {
        int n = Math.clamp(stacks, 1, max);
        return switch (this) {
            case SHARP_BLADE -> "+" + percent(BLADE_DAMAGE * n);
            case GIANT_HUNTER -> "+" + percent(GIANT_DAMAGE * n);
            case EXECUTIONER -> "+" + percent(EXECUTE_DAMAGE * n);
            case WAR_CRY -> "+" + percent(WAR_CRY_DAMAGE * n);
            case CRITICAL -> percent(CRIT_CHANCE * n);
            case QUICK_HANDS -> "+" + percent(QUICK_ATTACK_SPEED * n);
            case LONG_REACH -> "+" + number(REACH_BLOCKS * n) + "블록";
            case ARCANE_SHOT -> percent(ARCANE_CHANCE * n);
            case ECHO -> percent(ECHO_CHANCE * n);
            case CHAIN_LIGHTNING -> percent(PowerEffects.LIGHTNING_CHANCE * n);
            case THICK_SKIN -> "+" + number(SKIN_HEALTH * n);
            case IRON_CLAD -> "-" + percent(IRON_REDUCTION * n);
            case THORNS -> percent(THORNS_FRACTION * n);
            case LIFESTEAL -> percent(LIFESTEAL_FRACTION * n);
            case SHIELD -> number(SHIELD_ABSORPTION * n);
            case LIGHT_FOOT -> "+" + percent(FOOT_SPEED * n);
            case DASH -> (PowerEffects.dashCooldownTicks(n, false) / 20) + "초";
            case SOUL_HARVEST -> "체력 " + number(SOUL_HEAL * n);
            case KILL_EXPLOSION -> percent(PowerEffects.explosionFraction(n));
            case POISON_CLOUD -> PowerEffects.cloudSeconds(n) + "초";
            case MULTI_SHOT -> percent(MULTI_SHOT_CHANCE * n);
            case DEEP_STAB -> "+" + percent(DEEP_STAB_DAMAGE * n);
            case RESONANT_BURST -> percent(PowerEffects.burstFraction(n));
            case SONIC_REACH -> number(WeaponResonance.range(SONIC_REACH_BLOCKS * n)) + "블록";
            case OVERCHARGE -> "최대 +" + percent(OVERCHARGE_DAMAGE * n);
            default -> "";
        };
    }

    /** 0.24 → "24%". */
    static String percent(double fraction) {
        return Math.round(fraction * 100) + "%";
    }

    /** 2.0 → "2", 2.5 → "2.5". */
    static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(Math.round(value * 10) / 10.0);
    }

    /** The Korean word for a weapon family id, or an empty string for an unknown one. */
    static String familyLabel(@Nullable String family) {
        if (family == null) {
            return "";
        }
        return switch (family) {
            case "sword" -> "검";
            case "axe" -> "도끼";
            case "dagger" -> "비도";
            case "resonance" -> "공명포";
            case "trident" -> "삼지창";
            default -> "";
        };
    }

    /** The icon of a candidate and in the shop: the category's item, or the weapon itself for a weapon-specific power-up. */
    Material icon() {
        if (family == null) {
            return category.icon;
        }
        return switch (family) {
            case "axe" -> Material.IRON_AXE;
            case "dagger" -> Material.GOLDEN_SWORD;
            case "resonance" -> Material.ECHO_SHARD;
            case "trident" -> Material.TRIDENT;
            default -> Material.IRON_SWORD;
        };
    }

    /** The {@link #icon} as an item to show; a dagger for what belongs to the daggers, which the mod gives its own look. */
    ItemStack picture() {
        return WeaponFamily.DAGGER.id.equals(family) ? WeaponDaggers.blade(1) : new ItemStack(icon());
    }

    /** What the mod's windows show for it, see {@link moe.mchdf.util.mod.Wire.Supply}. */
    String icon(Player player) {
        return WeaponFamily.DAGGER.id.equals(family) && WeaponDaggers.drawnByMod(player)
                ? "mcutil:icon/power/" + id : icon().getKey().getKey();
    }
}
