package moe.mchdf.util.mod;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the MCUtil mod and the {@code util} server plugin say to each other. This file is kept word for word the
 * same in both repositories, except for the package line; change both together and raise {@link #VERSION} when an
 * older side could no longer make sense of it.
 *
 * <p>Every message travels on one plugin channel, {@link #CHANNEL}, as the record's simple name, a line break and
 * the record as JSON. A field one side does not know is ignored, and one that is missing comes out as null, 0 or
 * false, so adding a field does not need a new version.
 *
 * <p>Order of things: the mod sends {@link Hello} as soon as the server offers the channel, and the plugin answers
 * with {@link Welcome}. From then on the plugin sends the dungeon's state to that player instead of drawing it
 * with the scoreboard, titles, boss bars and chests. A player without the mod keeps all of those.
 *
 * <p>State messages (those that say so) carry the whole of what they describe and replace the one before; the
 * plugin sends them when something in them changed. Times are in seconds unless a name says ticks.
 */
public final class Wire {
	public static final String CHANNEL = "mcutil:dungeon";
	public static final int VERSION = 1;
	/** What a mod that can draw the weapon 비도 says in {@link Hello#draws}, and the weapon's family everywhere else. */
	public static final String DAGGER = "dagger";

	/** Anything that can be sent. */
	public interface Message {
	}

	private Wire() {
	}

	// ---- both ways: getting to know each other ------------------------------------------------------------

	/**
	 * Mod → plugin: this player has the mod. {@code draws} are the ids of the bosses it can draw the whole fight of, null from
	 * a mod that is older than the first of them: such a boss is not to be met unless everybody's mod can draw it. With
	 * {@link #DAGGER} among them it draws that weapon; to a player whose mod does not say so it is shown with vanilla parts.
	 */
	public record Hello(int version, String mod, List<String> draws) implements Message {
	}

	/** Plugin → mod: the plugin speaks this too. With another version neither side uses the rest. */
	public record Welcome(int version, String plugin) implements Message {
	}

	/** Plugin → mod, state: the player entered or left the dungeon. {@code in = false} forgets all other state. */
	public record Dungeon(boolean in, boolean practice, boolean building) implements Message {
	}

	// ---- run, floor and depth -----------------------------------------------------------------------------

	/**
	 * State: the lines under the minimap. {@code boon} and {@code curse} are ready texts ("사냥꾼의 가호 · 방 3개",
	 * "최대 체력 −4") or null; {@code tokens} are discount tokens.
	 */
	public record Info(int run, int floor, int floors, int depth, String boon, String curse, int tokens, boolean down)
			implements Message {
	}

	/**
	 * The card in the upper part of the screen. {@code kind}: {@code "floor"} a floor begins, {@code "clear"} its
	 * boss is dead, {@code "run"} the whole run is done. {@code sub} is the line that says what to do now. The card
	 * of a new floor goes out before the {@link Info} of that floor, which still tells where the party comes from.
	 */
	public record Card(String kind, int run, int floor, int floors, int depth, boolean awakened, String sub) implements Message {
	}

	// ---- minimap ------------------------------------------------------------------------------------------

	/**
	 * State: the floor as far as this player may know it. {@code id} is another one on every floor. The map covers
	 * {@code columns} by {@code rows} cells from {@code x}, {@code z} on, known or not, so it stays in place while
	 * the party explores. {@code here} is the index in {@code rooms} of the room they are in (or look at while
	 * down), -1 for none; {@code party} the rooms of the other members on their feet.
	 */
	public record Floor(int id, int x, int z, int columns, int rows, List<Room> rooms, int here, List<Integer> party) implements Message {
	}

	/**
	 * One known room. {@code type}: START COMBAT TREASURE SHOP SECRET BOSS, or null while nobody knows what is in
	 * it; a SECRET room not visited yet was found by the bell. {@code doors} are the doorways the player may know
	 * of, as the letters N E S W, and {@code shut} those of them that are closed right now.
	 */
	public record Room(int x, int z, String type, boolean visited, boolean cleared, String doors, String shut) {
	}

	// ---- the hotbar's place -------------------------------------------------------------------------------

	/**
	 * State: what sits left and right of the HP. {@code slots} are the consumable slots in order, null where one
	 * is empty; {@code shared} is how long all of them still wait, of {@code sharedOf}.
	 */
	public record Hud(List<Slot> slots, double shared, double sharedOf, Relic relic, int silver) implements Message {
	}

	/** {@code id} is the plugin's consumable id, {@code max} the size of a full stack. */
	public record Slot(String id, String name, int count, int max) {
	}

	/**
	 * {@code cooldown} seconds of {@code cooldownOf} until it is ready; {@code spent} it is used up for this room.
	 * {@code charge} of {@code chargeOf} cells are full, for a relic that has to be filled before it can be used; 0 of 0
	 * for all others.
	 */
	public record Relic(String id, String name, double cooldown, double cooldownOf, boolean spent, int charge, int chargeOf) {
	}

	/** Mod → plugin: use the consumable in this slot (0-3). */
	public record Use(int slot) implements Message {
	}

	/** Mod → plugin: throw away everything in this consumable slot (0-3), to make room. */
	public record Discard(int slot) implements Message {
	}

	/** State: the wave line. {@code phase}: WARNING, ACTIVE, GAP or null for no line. {@code left} mobs are still alive. */
	public record Wave(String phase, int wave, int waves, int left) implements Message {
	}

	// ---- boss ---------------------------------------------------------------------------------------------

	/**
	 * State: the boss's bar, {@code id} null when there is none. {@code bounds} are the HP fractions at which the
	 * next phases begin. {@code state}: INTRO FIGHT PHASE DYING. {@code shield} and {@code stagger} are fractions,
	 * -1 where the boss has none; {@code stunned} is how many seconds it still lies open, 0 if it does not.
	 * {@code traits} are the run traits as ready texts; {@code dark} while the boss darkens the world.
	 */
	public record Boss(String id, String name, String state, double hp, double max, int phase, int phases, List<Double> bounds,
			boolean strong, boolean awakened, boolean enraged, double shield, double stagger, double stunned, List<String> traits,
			boolean dark) implements Message {
	}

	/**
	 * State: a boss makes its appearance, {@code id} null once its fight is over and the room goes back to what it was.
	 * {@code bodies} are the entities that appear together, the boss itself first; the mod may hear this before it knows
	 * them. On the server they stand where the fight begins from the start, at {@code x y z}; the mod draws them on their
	 * way there. That way leads towards the doorway the party came in through, and {@code towardX towardZ} is the direction
	 * to it, along one axis. {@code age} of its {@code seconds} have already passed. The room is a box of {@code size} by
	 * {@code height} by {@code size} blocks, walls, floor and ceiling included, and {@code roomX roomY roomZ} is its lowest
	 * corner.
	 */
	public record Entrance(String id, boolean awakened, List<Integer> bodies, double age, double seconds, double x, double y, double z,
			int towardX, int towardZ, int roomX, int roomY, int roomZ, int size, int height) implements Message {
	}

	/**
	 * State: what a boss is doing whose whole fight the mod draws ({@link Hello}); {@code id} is null when there is none.
	 * {@code act} is the name of it, {@code count} another number every time one begins, and {@code age} seconds of it have
	 * already passed; the same {@code count} once more only sets the mod's clock right. {@code n} are its numbers, as
	 * docs/queen.md in the mod's repository describes them.
	 */
	public record BossAct(String id, String act, int count, double age, List<Double> n) implements Message {
	}

	/**
	 * Plugin → mod: something single that happens in such a fight. {@code act} is what, {@code n} its numbers and
	 * {@code who} the entity id of the player it is about, or -1, all as docs/queen.md describes them. It happened
	 * {@code age} seconds ago: whoever comes in later is told what still goes on.
	 */
	public record BossFx(String id, String act, double age, List<Double> n, int who) implements Message {
	}

	// ---- equipment window ---------------------------------------------------------------------------------

	/** Mod → plugin: the equipment window is open; the plugin sends {@link Gear} until {@link GearClose}. */
	public record GearOpen() implements Message {
	}

	/** Mod → plugin: the window was closed. */
	public record GearClose() implements Message {
	}

	/**
	 * State while the equipment window is open: all it shows, in the plugin's words. {@code place} is the line under
	 * the title; {@code pieces} the left side; {@code stats}, {@code powers} and {@code bag} the lists the right side
	 * can show, {@code bagNotes} what is written under the last of them; {@code held} the power-ups with their stacks
	 * counted; {@code quit} what giving up costs right now.
	 */
	public record Gear(String place, List<GearPiece> pieces, List<GearRow> stats, List<GearRow> powers, int held, List<GearRow> bag,
			List<GearNote> bagNotes, String quit, boolean practice) implements Message {
	}

	/**
	 * Something worn. {@code kind}: WEAPON ARMOR RELIC BOON. {@code icon} is a vanilla item for the first two, a
	 * relic's id, or a boon's id or {@code "curse"}; null for an empty place. A picture of the mod's own stands as
	 * {@code "mcutil:item/dagger"}: its place under textures/, without the ending. {@code tier} of {@code tiers}, both 0
	 * where there are none; a weapon takes its colour from the tier, everything else from {@code tone}.
	 * {@code notes} are shown while it is picked.
	 */
	public record GearPiece(String kind, String icon, String name, String tone, int tier, int tiers, String line, List<GearNote> notes) {
	}

	/** One line of a list on the right side. Without a {@code value} and {@code notes} it is a heading. */
	public record GearRow(String name, String value, String tone, List<GearNote> notes) {
	}

	/**
	 * A paragraph below a list: {@code head}, or null, stands in front of {@code text} in the colour {@code tone};
	 * {@code value}, or null, at the right end of the line. A tone, here and above, is one of TEXT SOFT DIM RED GOLD
	 * VIOLET BLUE GREEN, or null for the usual colour.
	 */
	public record GearNote(String tone, String head, String text, String value) {
	}

	/**
	 * A weapon with its {@code name} without the traits. {@code speed} is attacks per second, for the resonance cannon
	 * the seconds it charges, and for 비도 those from one throw to the next.
	 */
	public record Weapon(String family, int tier, String name, double damage, double speed, List<Trait> traits) {
	}

	public record Trait(String id, String name, int level, String text) {
	}

	/** {@code tier} counts from 0, leather; {@code reduction} is the part of the damage it takes off, 0 to 1. */
	public record Armor(int tier, String name, double reduction) {
	}

	/** Anything with a name and a few lines: a relic, a power-up, a fate card. {@code level} 0 where it has none. */
	public record Item(String id, String name, int level, int max, String color, List<String> lore) {
	}

	/**
	 * Mod → plugin: a button of the equipment window. {@code action}: {@code "quit"} gives up, already confirmed, or
	 * leaves the practice room; {@code "practice"} opens the practice menu.
	 */
	public record GearAction(String action) implements Message {
	}

	// ---- shop ---------------------------------------------------------------------------------------------

	/**
	 * State while the shop window is open; {@code open = false} closes it. {@code id} is another one every time it is
	 * opened. The {@code goods} lie on the counter in this order. {@code rerollNext} is what the reroll after the
	 * next one will cost.
	 */
	public record Shop(boolean open, int id, int rerolls, int rerollPrice, int rerollNext, int silver, int tokens, List<Good> goods,
			Weapon worn, Armor wornArmor) implements Message {
	}

	/**
	 * One thing on the counter. {@code kind}: WEAPON ARMOR HEAL CONSUMABLE POWER; the first two come with a
	 * {@code weapon} or {@code armor}, the others with a {@code supply}. {@code left} is how many there are, 0 once
	 * they are sold out and -1 where nothing was for sale.
	 *
	 * <p>{@code list} is the price before a {@code sale} and {@code price} the one after it. {@code back} is given for
	 * the worn weapon, {@code cost} what is paid in the end, and {@code tokenCost} the same with a discount token, -1
	 * where none can be used. {@code blocked}: FULL no room for it, THROWN the worn trident is not in the hand, or null.
	 */
	public record Good(int entry, String kind, String name, int left, boolean sale, int list, int price, int back, int cost, int tokenCost,
			String blocked, Weapon weapon, Armor armor, Supply supply) {
	}

	/**
	 * A consumable or a power-up. {@code icon} is the consumable's id or the vanilla item that stands for the power-up, or
	 * a picture of the mod's own as in {@link GearPiece};
	 * {@code rarity} counts from 0 and {@code tag} is its word. {@code text} has a paragraph on every line. The player
	 * has {@code have} of at most {@code max}. One more of a power-up changes {@code value} from {@code now}, null
	 * without any, to {@code next}; {@code value} is null where no number grows.
	 */
	public record Supply(String icon, int rarity, String tag, String text, int have, int max, String value, String now, String next) {
	}

	/** Mod → plugin. {@code id} and {@code rerolls} are those of the {@link Shop} the player was looking at. */
	public record Buy(int id, int rerolls, int entry, boolean token) implements Message {
	}

	/** Mod → plugin. */
	public record Reroll(int id, int rerolls) implements Message {
	}

	/** Mod → plugin: the player closed the window. */
	public record ShopClose(int id) implements Message {
	}

	/**
	 * Plugin → mod: what came of a {@link Buy} or {@link Reroll} ({@code entry} -1), for the merchant's reaction. The
	 * {@link Shop} as it is afterwards follows. {@code text} is why it did not work, or null.
	 */
	public record ShopResult(boolean ok, int entry, String text) implements Message {
	}

	// ---- weapons ------------------------------------------------------------------------------------------

	/**
	 * Plugin → mod: something a weapon did, for its effect. {@code who} is the entity id of the player it belongs to,
	 * {@code family} and {@code tier} say which weapon it is; {@code act} is what happened, {@code mobs} entity ids and
	 * {@code n} numbers, all as the mod's docs/weapons.md describes them for that act.
	 */
	public record WeaponFx(int who, String family, int tier, String act, List<Integer> mobs, List<Double> n) implements Message {
	}

	// ---- relics ------------------------------------------------------------------------------------------

	/**
	 * Mod → plugin: something about the worn relic. {@code act} is "use" for the key itself and whatever else the
	 * relic needs (aim, release, a drawn stroke); {@code n} its numbers, {@code target} an entity id or -1. Every
	 * relic's acts are listed in the mod's docs/relics.md.
	 */
	public record RelicUse(String relic, String act, List<Double> n, int target) implements Message {
	}

	/**
	 * Plugin → mod: a relic's effect to play. {@code cast} is one number for one use, so later messages reach the
	 * same effect; {@code who} the entity that used it; {@code n} numbers, {@code mobs} entity ids and {@code text},
	 * all as the mod's docs/relics.md describes them for that relic.
	 */
	public record RelicFx(String relic, String act, int cast, int who, List<Double> n, List<Integer> mobs, String text) implements Message {
	}

	// ---- reading and writing ----------------------------------------------------------------------------

	private static final Gson GSON = new Gson();
	private static final Map<String, Class<? extends Message>> TYPES = new HashMap<>();

	static {
		for (Class<?> type : Wire.class.getDeclaredClasses()) {
			if (type.isRecord() && Message.class.isAssignableFrom(type)) {
				TYPES.put(type.getSimpleName(), type.asSubclass(Message.class));
			}
		}
	}

	public static byte[] write(Message message) {
		return (message.getClass().getSimpleName() + '\n' + GSON.toJson(message)).getBytes(StandardCharsets.UTF_8);
	}

	/** The message in these bytes, or null if this side does not know its type or it is broken. */
	public static Message read(byte[] bytes) {
		String text = new String(bytes, StandardCharsets.UTF_8);
		int line = text.indexOf('\n');
		Class<? extends Message> type = line < 0 ? null : TYPES.get(text.substring(0, line));
		if (type == null) {
			return null;
		}
		try {
			return GSON.fromJson(text.substring(line + 1), type);
		} catch (JsonParseException e) {
			return null;
		}
	}
}
