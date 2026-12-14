package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * 고요한 연못: a walled pool with five fish for the whole party. A right-click casts the float; after 2 to 6
 * seconds it splashes, and a second right-click inside the reaction window lands the catch that was rolled
 * at the cast. Pulling too early or too late loses the fish.
 */
final class SecretPondRoom extends SecretRoom {

    /** What a cast can bring up, with its chance in percent. */
    private enum Catch {
        SILVER_FISH(50), BIG_FISH(10), CONSUMABLE(15), BOOT(20), MONSTER(5);

        private final int chance;

        Catch(int chance) {
            this.chance = chance;
        }
    }

    private static final int FISH = 5;
    private static final int MIN_BITE_TICKS = 40;
    private static final int MAX_BITE_TICKS = 120;
    /** Reaction window in ticks per zone: 1.0 s, 0.8 s, then 0.6 s. */
    private static final int[] WINDOW_TICKS = {20, 16, 12, 12};
    /** Clicks this soon after the cast are the same held click, not a pull. */
    private static final int GRACE_TICKS = 10;
    /** Pause between a cast ending and the next one. */
    private static final int RECAST_TICKS = 10;
    private static final int SMALL_SILVER_MIN = 5;
    private static final int SMALL_SILVER_MAX = 10;
    private static final double BIG_SILVER = 30;
    private static final double MONSTER_SILVER = 20;
    private static final double SURFACE = 1.95;

    private int fish = FISH;
    private @Nullable UUID caster;
    private String casterName = "";
    private Catch pending;
    private int castTick;
    private int biteTick;
    private int recastTick;
    /** Changes whenever a cast starts or ends, so a cast's delayed tasks know it is over. */
    private int castId;
    private ItemDisplay bobber;
    private TextDisplay label;

    SecretPondRoom(SecretModule module, DungeonRun run, Room room) {
        super(module, run, room, SecretKind.QUIET_POND);
    }

    /** A 3×3 pool inside a one-block rim, standing on the floor: the floor itself has nothing under it. */
    @Override
    void placeBlocks() {
        for (int side = -2; side <= 2; side++) {
            for (int toDoor = -2; toDoor <= 2; toDoor++) {
                boolean rim = Math.abs(side) == 2 || Math.abs(toDoor) == 2;
                block(side, toDoor, 1).setType(rim ? Material.MOSSY_STONE_BRICKS : Material.WATER, false);
            }
        }
        block(-1, -1, 2).setType(Material.LILY_PAD, false);
    }

    @Override
    void furnish() {
        label = label(spot(0, 0, 3.6), labelText());
        clickBox(spot(0, 0, 1), 5.2f, 2.3f, 0);
    }

    private Component labelText() {
        if (fish <= 0) {
            return USED;
        }
        return caster != null ? inUse(casterName)
                : title(kind.label, "남은 물고기 " + fish + "마리 · 우클릭해서 낚시해요");
    }

    @Override
    void refresh() {
        if (label != null && label.isValid()) {
            label.text(labelText());
        }
    }

    private int window() {
        return WINDOW_TICKS[zone.ordinal()];
    }

    @Override
    void click(Player player, int object) {
        int now = Bukkit.getCurrentTick();
        if (fish <= 0) {
            module.deny(player, "이미 썼어요. 연못에 물고기가 더 없어요.");
            return;
        }
        if (caster == null) {
            if (now >= recastTick) {
                cast(player, now);
            }
            return;
        }
        if (!caster.equals(player.getUniqueId())) {
            module.deny(player, casterName + " 님이 사용 중이에요.");
            return;
        }
        if (now - castTick < GRACE_TICKS) {
            return;
        }
        if (now < biteTick) {
            miss(player, "너무 일찍 당겼어요. 물고기가 도망갔어요.", "pulled early");
        } else if (now <= biteTick + window()) {
            land(player);
        } else {
            miss(player, "놓쳤어요. 물고기가 도망갔어요.", "too late");
        }
    }

    private void cast(Player player, int now) {
        caster = player.getUniqueId();
        casterName = player.getName();
        pending = roll();
        castTick = now;
        int delay = MIN_BITE_TICKS + api.random().nextInt(MAX_BITE_TICKS - MIN_BITE_TICKS + 1);
        biteTick = now + delay;
        int id = ++castId;
        Location surface = spot(0, 0, SURFACE);
        bobber = api.track(room, itemDisplay(surface, new ItemStack(Material.RED_MUSHROOM), 0.45f, true,
                Display.Billboard.VERTICAL));
        sound(surface, Sound.ENTITY_FISHING_BOBBER_THROW, 0.8f);
        api.info(player, "찌를 던졌어요. 물보라가 일면 바로 다시 우클릭해요.");
        refresh();
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            if (gone || castId != id) {
                return;
            }
            world.spawnParticle(Particle.SPLASH, surface, 40, 0.3, 0.1, 0.3, 0.1);
            world.spawnParticle(Particle.FISHING, surface, 12, 0.3, 0.05, 0.3, 0.02);
            sound(surface, Sound.ENTITY_FISHING_BOBBER_SPLASH, 1f);
            if (bobber != null && bobber.isValid()) {
                bobber.teleport(surface.clone().subtract(0, 0.3, 0));
            }
        }, delay);
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            if (gone || castId != id) {
                return;
            }
            Player owner = Bukkit.getPlayer(caster);
            if (owner != null) {
                miss(owner, "놓쳤어요. 물고기가 도망갔어요.", "too late");
            } else {
                endCast();
            }
        }, delay + window() + 1);
    }

    private Catch roll() {
        int roll = api.random().nextInt(100);
        Catch rolled = Catch.BOOT;
        for (Catch option : Catch.values()) {
            roll -= option.chance;
            if (roll < 0) {
                rolled = option;
                break;
            }
        }
        // Without the module behind it, the catch is an old boot.
        if (rolled == Catch.CONSUMABLE && Services.consumables == null || rolled == Catch.MONSTER && Services.mobs == null) {
            return Catch.BOOT;
        }
        return rolled;
    }

    private void miss(Player player, String text, String result) {
        fish--;
        api.error(player, text + " (남은 물고기 " + fish + "마리)");
        log(player, "cast", result, 0);
        endCast();
    }

    /** The pull came in time: the catch rolled at the cast is paid out at the caster's feet. */
    private void land(Player player) {
        fish--;
        Catch landed = pending;
        endCast();
        Location feet = player.getLocation();
        sound(feet, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1f);
        String result;
        switch (landed) {
            case SILVER_FISH, BIG_FISH -> {
                boolean big = landed == Catch.BIG_FISH;
                int amount = silver(big ? BIG_SILVER
                        : SMALL_SILVER_MIN + api.random().nextInt(SMALL_SILVER_MAX - SMALL_SILVER_MIN + 1));
                api.dropSilver(run, room, feet, amount, DungeonApi.SilverSource.SECRET);
                api.info(player, (big ? "큰 은화 물고기를 낚았어요! 은화 " : "은화 물고기를 낚았어요. 은화 ") + amount + "개가 떨어졌어요.");
                result = (big ? "big silver fish " : "silver fish ") + amount + " on the floor";
            }
            case CONSUMABLE -> {
                String id = rollConsumable();
                if (id == null) {
                    api.info(player, "낡은 장화를 낚았어요. 쓸모는 없어요.");
                    result = "old boot";
                } else {
                    api.info(player, "소모품을 낚았어요: " + giveOrDrop(player, id, feet));
                    result = "consumable " + id;
                }
            }
            case MONSTER -> {
                monster(player);
                result = "monster";
            }
            default -> {
                api.info(player, "낡은 장화를 낚았어요. 쓸모는 없어요.");
                result = "old boot";
            }
        }
        log(player, "cast", result, 0);
    }

    /** The thing in the water climbs onto the rim on the caster's side. */
    private void monster(Player player) {
        Location centre = spot(0, 0, 2);
        Vector away = player.getLocation().toVector().subtract(centre.toVector()).setY(0);
        if (away.lengthSquared() < 0.01) {
            away = new Vector(door.dx, 0, door.dz);
        }
        Location at = centre.clone().add(away.normalize().multiply(2));
        world.spawnParticle(Particle.SPLASH, at, 60, 0.5, 0.3, 0.5, 0.2);
        sound(at, Sound.ENTITY_GENERIC_SPLASH, 0.7f);
        for (Player member : api.alive(run)) {
            if (room.contains(member.getLocation())) {
                api.error(member, "물속에서 무언가가 올라와요!");
            }
        }
        if (Services.mobs == null) {
            return;
        }
        LivingEntity mob = Services.mobs.spawnElite(run, room, at, EntityType.DROWNED, "물속 괴물");
        if (mob != null) {
            api.track(room, mob);
            module.bounty(mob, new SecretModule.Bounty(this, "pond monster", silver(MONSTER_SILVER), false, player.getUniqueId()));
        }
    }

    private void endCast() {
        caster = null;
        pending = null;
        castId++;
        recastTick = Bukkit.getCurrentTick() + RECAST_TICKS;
        if (bobber != null) {
            bobber.remove();
            bobber = null;
        }
        refresh();
    }

    /** A caster who walks off takes the float out; the fish stays. */
    @Override
    void tick(List<Player> inside, int now) {
        if (caster == null) {
            return;
        }
        Player player = Bukkit.getPlayer(caster);
        if (player == null || !inside.contains(player)) {
            if (player != null) {
                api.info(player, "연못을 떠나서 낚시를 그만뒀어요.");
            }
            endCast();
        }
    }
}
