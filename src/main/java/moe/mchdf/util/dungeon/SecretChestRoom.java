package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Lidded;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 도박 상자: a chest, a trapped chest and a barrel the party shares. The first one opened is free, the
 * next two cost their opener silver. What is inside is rolled at the click and shown a second later.
 */
final class SecretChestRoom extends SecretRoom {

    /** What a container can hold, with its chance in percent per zone (shallow, middle, deep, abyss). */
    private enum Result {
        SILVER(35, 35, 35, 30),
        CONSUMABLE(25, 25, 25, 25),
        POWER_UP(10, 10, 10, 15),
        EMPTY(20, 20, 15, 15),
        MIMIC(10, 10, 15, 15);

        private final int[] chances;

        Result(int... chances) {
            this.chances = chances;
        }
    }

    private static final Material[] CONTAINERS = {Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL};
    private static final String[] NAMES = {"상자", "덫 상자", "통"};
    /** Steps to the side of the room's centre. */
    private static final int[] SIDES = {-3, 0, 3};
    /** Silver (× depth scale) asked for the first, second and third container opened. */
    private static final double[] PRICES = {0, 15, 30};
    private static final double SILVER = 25;
    private static final double MIMIC_SILVER = 20;
    /** The lid stands open this long before the content shows. */
    private static final int REVEAL_TICKS = 20;

    /** One container: null result while it is shut. */
    private static final class Box {
        Result result;
        UUID opener;
        String openerName = "";
        /** The consumable inside, rolled with the result. */
        String consumable;
        boolean revealed;
        TextDisplay label;
    }

    private final Box[] boxes = {new Box(), new Box(), new Box()};
    private int opened;

    SecretChestRoom(SecretModule module, DungeonRun run, Room room) {
        super(module, run, room, SecretKind.GAMBLE_CHESTS);
    }

    @Override
    void placeBlocks() {
        for (int i = 0; i < boxes.length; i++) {
            Block block = block(SIDES[i], 0, 1);
            block.setType(CONTAINERS[i], false);
            BlockData data = block.getBlockData();
            if (data instanceof Directional directional) {
                directional.setFacing(CONTAINERS[i] == Material.BARREL ? BlockFace.UP : BlockFace.valueOf(door.name()));
                block.setBlockData(data, false);
            }
            module.register(block, this, i);
        }
    }

    @Override
    void furnish() {
        label(spot(0, 0, 4), title(kind.label, "첫 번째는 무료, 다음부터는 은화를 내고 열어요"));
        for (int i = 0; i < boxes.length; i++) {
            boxes[i].label = label(spot(SIDES[i], 0, 2.5), labelText(i));
        }
    }

    private int price() {
        double base = PRICES[Math.min(opened, PRICES.length - 1)];
        return base <= 0 ? 0 : silver(base);
    }

    private Component labelText(int index) {
        Box box = boxes[index];
        if (box.result == null) {
            int price = price();
            return title(NAMES[index], price == 0 ? "무료로 열기" : "은화 " + price + "개로 열기");
        }
        return box.revealed ? USED : inUse(box.openerName);
    }

    @Override
    void refresh() {
        for (int i = 0; i < boxes.length; i++) {
            TextDisplay label = boxes[i].label;
            if (label != null && label.isValid()) {
                label.text(labelText(i));
            }
        }
    }

    private Services.PickSpec pick(int index) {
        return Services.PickSpec.standard("secret:chest:" + key + ":" + index);
    }

    @Override
    void click(Player player, int object) {
        Box box = boxes[object];
        UUID id = player.getUniqueId();
        if (box.result != null) {
            if (!box.revealed) {
                if (!id.equals(box.opener)) {
                    module.deny(player, box.openerName + " 님이 사용 중이에요.");
                }
            } else if (box.result == Result.POWER_UP && id.equals(box.opener) && Services.powerUps != null
                    && !Services.powerUps.picked(player, pick(object).key())) {
                Services.powerUps.openPick(player, pick(object), spot(SIDES[object], 0, 1));
            } else {
                module.deny(player, "이미 썼어요.");
            }
            return;
        }
        int price = price();
        if (price > 0 && !api.spendSilver(player, price)) {
            module.deny(player, "은화가 모자라요. 여는 데 " + price + "개가 필요해요.");
            return;
        }
        box.result = roll();
        box.opener = id;
        box.openerName = player.getName();
        if (box.result == Result.CONSUMABLE) {
            box.consumable = rollConsumable();
        }
        opened++;
        Block block = block(SIDES[object], 0, 1);
        if (block.getState(false) instanceof Lidded lidded) {
            lidded.open();
        }
        sound(block.getLocation().add(0.5, 0.5, 0.5), CONTAINERS[object] == Material.BARREL ? Sound.BLOCK_BARREL_OPEN
                : Sound.BLOCK_CHEST_OPEN, 1f);
        refresh();
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> reveal(object, price), REVEAL_TICKS);
    }

    /** Rolls by the zone's chances; results that need a missing module fall back to an empty container. */
    private Result roll() {
        int roll = api.random().nextInt(100);
        Result rolled = Result.EMPTY;
        for (Result result : Result.values()) {
            roll -= result.chances[zone.ordinal()];
            if (roll < 0) {
                rolled = result;
                break;
            }
        }
        boolean possible = switch (rolled) {
            case CONSUMABLE -> Services.consumables != null;
            case POWER_UP -> Services.powerUps != null;
            case MIMIC -> Services.mobs != null;
            default -> true;
        };
        return possible ? rolled : Result.EMPTY;
    }

    /** Shows and pays what was rolled at the click, wherever the opener is by now. */
    private void reveal(int index, int paid) {
        if (gone) {
            return;
        }
        Box box = boxes[index];
        box.revealed = true;
        refresh();
        @Nullable Player opener = Bukkit.getPlayer(box.opener);
        boolean here = present(opener);
        Location front = spot(SIDES[index], 1.2, 1.1);
        Location top = spot(SIDES[index], 0, 2.2);
        String result;
        switch (box.result) {
            case SILVER -> {
                int amount = silver(SILVER);
                api.dropSilver(run, room, front, amount, DungeonApi.SilverSource.SECRET);
                sound(top, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f);
                result = "silver " + amount + " on the floor";
            }
            case CONSUMABLE -> {
                String name = box.consumable == null ? null : giveOrDrop(opener, box.consumable, front);
                if (here && name != null) {
                    api.info(opener, "열어 보니 소모품이 나왔어요: " + name);
                }
                sound(top, Sound.ENTITY_ITEM_PICKUP, 1f);
                result = "consumable " + box.consumable;
            }
            case POWER_UP -> {
                if (here && Services.powerUps != null) {
                    api.info(opener, "열어 보니 파워업이 나왔어요. 하나를 골라요.");
                    Services.powerUps.openPick(opener, pick(index), spot(SIDES[index], 0, 1));
                }
                sound(top, Sound.ENTITY_PLAYER_LEVELUP, 1.2f);
                result = "power-up pick";
            }
            case MIMIC -> {
                mimic(index, box);
                result = "mimic";
            }
            default -> {
                if (here) {
                    api.info(opener, "열어 보니 텅 비어 있었어요.");
                }
                world.spawnParticle(Particle.SMOKE, top, 15, 0.2, 0.2, 0.2, 0.01);
                result = "empty";
            }
        }
        module.log(this, box.openerName, NAMES[index] + " #" + (index + 1), result, -paid);
    }

    /** The container was a mimic: it turns into an elite zombie wearing a chest; killing it pays silver and a consumable. */
    private void mimic(int index, Box box) {
        Block block = block(SIDES[index], 0, 1);
        module.unregister(block);
        block.setType(Material.AIR, false);
        Location at = spot(SIDES[index], 0, 1);
        world.spawnParticle(Particle.POOF, at.clone().add(0, 0.5, 0), 20, 0.3, 0.3, 0.3, 0.02);
        sound(at, Sound.ENTITY_ZOMBIE_AMBIENT, 0.6f);
        for (Player player : api.alive(run)) {
            if (room.contains(player.getLocation())) {
                api.error(player, "열어 보니 미믹이었어요!");
            }
        }
        if (Services.mobs == null) {
            return;
        }
        LivingEntity mob = Services.mobs.spawnElite(run, room, at, EntityType.ZOMBIE, "미믹");
        if (mob == null) {
            return;
        }
        api.track(room, mob);
        if (mob instanceof Ageable ageable) {
            ageable.setAdult();
        }
        EntityEquipment equipment = mob.getEquipment();
        if (equipment != null) {
            equipment.setHelmet(new ItemStack(Material.CHEST));
            equipment.setHelmetDropChance(0f);
        }
        module.bounty(mob, new SecretModule.Bounty(this, "mimic", silver(MIMIC_SILVER), true, box.opener));
    }
}
