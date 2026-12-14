package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.CaveSpider;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.PiglinBrute;
import org.bukkit.entity.Pillager;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Spider;
import org.bukkit.entity.Stray;
import org.bukkit.entity.Vindicator;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The dungeon's mobs: vanilla mobs told apart by name, equipment and attributes (no resource pack).
 * The floor picks the pool and the base strength; the run and the party size multiply health, and the run
 * multiplies damage (applied in the damage event through the {@code dungeon_damage} tag, since arrows and
 * fireballs ignore the attack attribute). From the second run on each mob also gets one lasting effect.
 */
final class Mobs {

    /** On every dungeon mob: the factor its damage to players is multiplied by. */
    static final NamespacedKey DAMAGE = new NamespacedKey("mcutil", "dungeon_damage");
    /** On a floor boss. */
    static final NamespacedKey BOSS = new NamespacedKey("mcutil", "dungeon_boss");

    private record Kind(Class<? extends Mob> type, String name, double health, Material hand, Material head) {
    }

    private static final List<List<Kind>> POOLS = List.of(
            List.of(new Kind(Zombie.class, "썩은 보병", 20, null, Material.LEATHER_HELMET),
                    new Kind(Skeleton.class, "해골 궁수", 16, Material.BOW, null),
                    new Kind(Spider.class, "굴 거미", 14, null, null)),
            List.of(new Kind(Husk.class, "메마른 망령", 24, Material.STONE_SWORD, Material.CHAINMAIL_HELMET),
                    new Kind(Stray.class, "서리 궁수", 20, Material.BOW, null),
                    new Kind(CaveSpider.class, "독거미", 14, null, null)),
            List.of(new Kind(Vindicator.class, "변절한 도끼병", 26, Material.IRON_AXE, null),
                    new Kind(Pillager.class, "약탈 사수", 24, Material.CROSSBOW, null),
                    new Kind(Zombie.class, "철갑 좀비", 30, Material.IRON_SWORD, Material.IRON_HELMET)),
            List.of(new Kind(WitherSkeleton.class, "위더 기사", 30, Material.STONE_SWORD, null),
                    new Kind(Blaze.class, "화염 정령", 22, null, null),
                    new Kind(PiglinBrute.class, "피글린 투사", 40, Material.GOLDEN_AXE, null)));

    private static final List<Kind> BOSSES = List.of(
            new Kind(Zombie.class, "썩은 왕", 120, Material.IRON_SWORD, Material.GOLDEN_HELMET),
            new Kind(Stray.class, "서리 군주", 140, Material.BOW, Material.DIAMOND_HELMET),
            new Kind(Ravager.class, "공성 야수", 180, null, null),
            new Kind(WitherSkeleton.class, "위더 대장군", 220, Material.NETHERITE_SWORD, Material.NETHERITE_HELMET));

    private static final List<PotionEffectType> RUN_EFFECTS = List.of(PotionEffectType.SPEED, PotionEffectType.RESISTANCE,
            PotionEffectType.REGENERATION, PotionEffectType.FIRE_RESISTANCE);

    private Mobs() {
    }

    static double partyHealth(int players) {
        return 1 + 0.25 * (players - 1);
    }

    static double partyCount(int players) {
        return 1 + 0.5 * (players - 1);
    }

    static double bossHealth(int players) {
        return 1 + 0.7 * (players - 1);
    }

    static double runHealth(int run) {
        return 1 + 0.5 * (run - 1);
    }

    static double runDamage(int run) {
        return 1 + 0.25 * (run - 1);
    }

    /** A wave mob for the floor (1-based within the run). */
    static LivingEntity spawn(Location at, int floor, int run, int players) {
        List<Kind> pool = POOLS.get(Math.clamp(floor - 1, 0, POOLS.size() - 1));
        Kind kind = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        return spawn(at, kind, kind.health * runHealth(run) * partyHealth(players),
                (1 + 0.15 * (floor - 1)) * runDamage(run), run, NamedTextColor.RED, 1);
    }

    static LivingEntity spawnBoss(Location at, int floor, int run, int players) {
        Kind kind = BOSSES.get(Math.clamp(floor - 1, 0, BOSSES.size() - 1));
        LivingEntity boss = spawn(at, kind, kind.health * runHealth(run) * bossHealth(players),
                (1.4 + 0.2 * (floor - 1)) * runDamage(run), run, NamedTextColor.DARK_RED,
                kind.type == Ravager.class ? 1 : 1.7);
        boss.getPersistentDataContainer().set(BOSS, PersistentDataType.BOOLEAN, true);
        AttributeInstance knockback = boss.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (knockback != null) {
            knockback.setBaseValue(0.8);
        }
        return boss;
    }

    static String bossName(int floor) {
        return BOSSES.get(Math.clamp(floor - 1, 0, BOSSES.size() - 1)).name;
    }

    private static LivingEntity spawn(Location at, Kind kind, double health, double damage, int run,
                                      NamedTextColor nameColor, double scale) {
        // randomizeData false: no jockeys, random armor or babies; the equipment below is the whole look.
        return at.getWorld().spawn(at, kind.type, false, mob -> {
            mob.customName(Component.text(kind.name, nameColor));
            mob.setCustomNameVisible(false);
            mob.setRemoveWhenFarAway(false);
            mob.setCanPickupItems(false);
            mob.getPersistentDataContainer().set(DAMAGE, PersistentDataType.DOUBLE, damage);
            if (mob instanceof Ageable ageable) {
                ageable.setAdult();
            }
            if (mob instanceof PiglinAbstract piglin) {
                piglin.setImmuneToZombification(true);
            }
            EntityEquipment equipment = mob.getEquipment();
            equipment.clear();
            if (kind.hand != null) {
                equipment.setItemInMainHand(new ItemStack(kind.hand));
            }
            if (kind.head != null) {
                equipment.setHelmet(new ItemStack(kind.head));
            }
            AttributeInstance maxHealth = mob.getAttribute(Attribute.MAX_HEALTH);
            if (maxHealth != null) {
                maxHealth.setBaseValue(health);
                mob.setHealth(health);
            }
            AttributeInstance follow = mob.getAttribute(Attribute.FOLLOW_RANGE);
            if (follow != null) {
                follow.setBaseValue(40);
            }
            AttributeInstance size = mob.getAttribute(Attribute.SCALE);
            if (size != null && scale != 1) {
                size.setBaseValue(scale);
            }
            if (run >= 2) {
                PotionEffectType type = RUN_EFFECTS.get(ThreadLocalRandom.current().nextInt(RUN_EFFECTS.size()));
                mob.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, Math.min(run - 2, 1), false, true));
            }
        });
    }

    static boolean isDungeonMob(Entity entity) {
        return entity.getPersistentDataContainer().has(DAMAGE);
    }

    static boolean isBoss(Entity entity) {
        return entity.getPersistentDataContainer().has(BOSS);
    }
}
