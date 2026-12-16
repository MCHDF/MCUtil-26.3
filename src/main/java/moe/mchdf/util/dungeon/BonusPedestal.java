package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.List;
import java.util.UUID;

/**
 * A floor, run or blessing bonus the player walked away from without picking: a glowing star on the floor
 * where its stage stood, seen only by its owner. A right click opens the same pick again (same candidates,
 * as they are kept in {@link PowerState#offers}). The entities belong to the room and go with it.
 */
record BonusPedestal(UUID owner, Services.PickSpec spec, Room room, Location floor,
                     ItemDisplay item, TextDisplay text, Interaction hit) {

    /** Whether a pick with this key is one of the bonuses that get a pedestal (they have no altar of their own). */
    static boolean isBonus(String key) {
        return key.startsWith("power:floor:") || key.startsWith("power:run:") || key.equals("blessing");
    }

    static BonusPedestal spawn(DungeonApi api, Player player, Services.PickSpec spec, Room room, Location floor) {
        World world = floor.getWorld();
        Location base = floor.clone();
        base.setPitch(0);
        ItemDisplay item = world.spawn(base.clone().add(0, 1.1, 0), ItemDisplay.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setItemStack(new ItemStack(Material.NETHER_STAR));
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.VERTICAL);
            entity.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(0.8f), new AxisAngle4f()));
            entity.setGlowing(true);
            entity.setGlowColorOverride(Color.YELLOW);
        });
        TextDisplay text = world.spawn(base.clone().add(0, 1.9, 0), TextDisplay.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.text(Component.text(label(spec.key()), NamedTextColor.LIGHT_PURPLE)
                    .appendNewline()
                    .append(Component.text("우클릭: 파워업 고르기", NamedTextColor.GRAY)));
        });
        Interaction hit = world.spawn(base, Interaction.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setInteractionWidth(1.2f);
            entity.setInteractionHeight(2.0f);
            entity.setResponsive(true);
        });
        for (Entity entity : List.of(item, text, hit)) {
            api.track(room, entity);
            player.showEntity(api.plugin(), entity);
        }
        return new BonusPedestal(player.getUniqueId(), spec, room, base, item, text, hit);
    }

    private static String label(String key) {
        if (key.startsWith("power:run:")) {
            return key.substring("power:run:".length()) + "회차 보너스";
        }
        return key.equals("blessing") ? "던전 축복" : "새 층 보너스";
    }

    void remove() {
        item.remove();
        text.remove();
        hit.remove();
    }
}
