package moe.mchdf.util.mod;

import java.util.ArrayList;
import java.util.List;

/**
 * The fight of 공허의 여왕, second by second and block by block: what she does, how long it takes, and where and when it
 * hurts. The plugin hits by it and the mod draws by it, so nobody is hurt by what they could not see. Like {@link Wire},
 * this file is kept word for word the same in both repositories, except for the package line.
 *
 * <p>{@code a} is always the seconds since an act began. Places are counted in blocks in her room as it is seen from the
 * doorway the party came in through: {@code x} from 0 to {@link #SIZE} to the right, {@code z} from 0 to SIZE towards that
 * doorway, {@code y} up from the floor. {@link Room} says where that is in the world.
 */
public final class QueenActs {
	/** The plugin's id of her, and the name every message about her carries. */
	public static final String ID = "void_queen";
	/** Her room inside its walls: as wide as it is deep, and so high. */
	public static final double SIZE = 19;
	public static final double HIGH = 7;
	public static final double MIDDLE = SIZE / 2;
	private static final double TAU = Math.PI * 2;

	/** What she does, one after the other, and how many seconds each takes. Her entrance is the first four. */
	public enum Act {
		/** The room opens into the void. */
		OPEN(6.2),
		/** The black sun opens its eye. */
		WAKE(3.8),
		/** The eye comes down and puts on the pieces of the room. */
		DRESS(6.6), GREET(2.4),
		/** Twelve crystals fall. */
		BELLS(9.2),
		/** Rings of light run over the floor. */
		RING(5.0),
		/** A box folds up around somebody. */
		FOLD(5.6),
		/** The light of her eye goes round once. */
		GAZE(7.4),
		/** Her dress is broken and her heart lies bare. */
		HEART(9.0),
		/** Total eclipse; from here on she is awake. */
		AWAKEN(8.2), STAR(9.6), PETALS(8.8), RAIN(8.8), HORIZON(10.6), HANDS(9.2),
		/** Her end: the eye closes. */
		SLEEP(5.2);

		public final double seconds;

		Act(double seconds) {
			this.seconds = seconds;
		}

		/** Whether she has awakened by then. */
		public boolean awake() {
			return ordinal() >= AWAKEN.ordinal() && this != SLEEP;
		}

		/** The act of this name, or null if there is none. */
		public static Act of(String name) {
			for (Act act : values()) {
				if (act.name().equals(name)) {
					return act;
				}
			}
			return null;
		}
	}

	/** How long her entrance takes. */
	public static final double ENTRANCE = Act.OPEN.seconds + Act.WAKE.seconds + Act.DRESS.seconds + Act.GREET.seconds;

	private QueenActs() {
	}

	// ---- small sums ---------------------------------------------------------------------------------------

	public static double clamp(double x, double min, double max) {
		return x < min ? min : Math.min(x, max);
	}

	/** 0 before {@code from}, 1 after {@code to}, and straight in between. */
	public static double ramp(double x, double from, double to) {
		return clamp((x - from) / (to - from), 0, 1);
	}

	/** Slow at both ends. */
	public static double ease(double t) {
		double x = clamp(t, 0, 1);
		return x * x * (3 - 2 * x);
	}

	public static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	/** Nearer to {@code goal} by what {@code dt} seconds make of it. */
	public static double settle(double value, double goal, double rate, double dt) {
		return value + (goal - value) * (1 - Math.exp(-rate * dt));
	}

	/** A number from 0 to 1 that is always the same for the same {@code n}. */
	public static double hash(double n) {
		double x = Math.sin(n * 127.1 + 11.7) * 43758.5453;
		return x - Math.floor(x);
	}

	// ---- the room -----------------------------------------------------------------------------------------

	/**
	 * Her room in the world: its middle, the height of its floor, and the direction to the doorway the party came in
	 * through, along one axis.
	 */
	public record Room(double middleX, double floorY, double middleZ, int towardX, int towardZ) {
		/** The room in this box, walls, floor and ceiling included, as {@link Wire.Entrance} has it. */
		public static Room of(int roomX, int roomY, int roomZ, int size, int towardX, int towardZ) {
			return new Room(roomX + size / 2.0, roomY + 1, roomZ + size / 2.0, towardX, towardZ);
		}

		public double worldX(double x, double z) {
			return middleX + (x - MIDDLE) * towardZ + (z - MIDDLE) * towardX;
		}

		public double worldZ(double x, double z) {
			return middleZ - (x - MIDDLE) * towardX + (z - MIDDLE) * towardZ;
		}

		/** The way back: where a place in the world is in the room. */
		public double roomX(double worldX, double worldZ) {
			return MIDDLE + (worldX - middleX) * towardZ - (worldZ - middleZ) * towardX;
		}

		public double roomZ(double worldX, double worldZ) {
			return MIDDLE + (worldX - middleX) * towardX + (worldZ - middleZ) * towardZ;
		}
	}

	/** The lowest corners of the four pillars, one block square each: {x, z}. They come out of the floor while the room opens. */
	public static final double[][] PILLARS = {{3, 3}, {15, 3}, {3, 15}, {15, 15}};
	public static final double PILLAR_HIGH = 6.9;
	/** So many seconds after the beginning they rise, and stand. */
	public static final double PILLARS_FROM = 1.5;
	public static final double PILLARS_UP = 2.6;

	/** Whether a pillar stands between two places. */
	public static boolean behindPillar(double ax, double ay, double az, double bx, double by, double bz) {
		for (double[] pillar : PILLARS) {
			double near = 0;
			double far = .999;
			double[][] sides = {{ax, bx, pillar[0], pillar[0] + 1}, {ay, by, 0, PILLAR_HIGH}, {az, bz, pillar[1], pillar[1] + 1}};
			for (double[] side : sides) {
				double way = side[1] - side[0];
				if (way == 0) {
					way = 1e-6;
				}
				double in = (side[2] - side[0]) / way;
				double out = (side[3] - side[0]) / way;
				near = Math.max(near, Math.min(in, out));
				far = Math.min(far, Math.max(in, out));
			}
			if (near < far) {
				return true;
			}
		}
		return false;
	}

	// ---- where she is -------------------------------------------------------------------------------------

	/** Where she stands when an act says nothing else; {@code x} is always the middle. */
	public static final double HOME_Z = 4.2;
	/** Where she hangs once she has awakened: behind the wall that is no longer there. */
	public static final double AWAY_Z = -1.5;
	/** How high her eye is as long as she wears her dress. */
	public static final double EYE_Y = 6.95;

	/** How far from the back of the room she is, {@code dt} seconds after she was at {@code z}. */
	public static double walk(Act act, double a, double z, double dt) {
		return switch (act) {
			case GAZE -> settle(z, MIDDLE, 3.2 * ramp(a, 0, .5), dt);
			case HEART -> settle(z, lerp(6.6, 7.2, heartBare(a)), 2, dt);
			case AWAKEN -> settle(z, AWAY_Z, 3.4 * ramp(a, .5, 1.4), dt);
			case STAR, PETALS, RAIN, HANDS -> settle(z, AWAY_Z, 2.2, dt);
			case HORIZON -> settle(z, a > 0 && a < 8.5 ? MIDDLE : AWAY_Z, 2.2, dt);
			case SLEEP -> settle(z, AWAY_Z, 2, dt);
			default -> settle(z, HOME_Z, 1.5, dt);
		};
	}

	// ---- crystals that fall -------------------------------------------------------------------------------

	/** The crystals of her crown, and the hours of the clock on the floor. */
	public static final int HOURS = 12;
	/** Whoever stands so near where a crystal, or a star, comes down is hit. */
	public static final double CRYSTAL_REACH = 1.05;
	public static final double STAR_REACH = 1.1;
	/** So many seconds a crystal sticks in the floor before it crumbles; so many it takes to be gone then. */
	public static final double STAYS = 5.5;
	public static final double CRUMBLES = 1 / 1.6;
	/** Struck back, it needs so many seconds to get to her. */
	public static final double BACK = .48;
	/** Once it has hit her it is nowhere for {@code AWAY} seconds. Then, or as soon as one has crumbled, it needs {@code HOMEWARD} to its place in her crown. */
	public static final double AWAY = 2.2;
	public static final double HOMEWARD = 1.25;

	/** Where the crystal of each hour falls in {@link Act#BELLS}: {@code i} from 0, one o'clock, to 11, twelve o'clock. */
	public static double hourX(int i) {
		return MIDDLE + Math.sin((i + 1) / 12.0 * TAU) * 6.6;
	}

	public static double hourZ(int i) {
		return MIDDLE - Math.cos((i + 1) / 12.0 * TAU) * 6.6;
	}

	/** When the crystal of an hour sets out, and how long it falls. The last is meant for somebody. */
	public static double bellAt(int i) {
		return i == 11 ? 5.35 : .25 + i * .42;
	}

	public static double bellFalls(int i) {
		return i == 11 ? 1.05 : .95;
	}

	public static double bellStays(int i) {
		return i == 11 ? 7 : STAYS;
	}

	/** Where a crystal that is meant for somebody at x, z comes down. */
	public static double aimX(double x) {
		return clamp(x, 2, 17);
	}

	public static double aimZ(double z, double least) {
		return clamp(z, least, 17);
	}

	public static final double BELL_LEAST_Z = 6;

	// ---- rings of light -----------------------------------------------------------------------------------

	/** When the rings set out in {@link Act#RING}, and in the bells when both come together. */
	private static final double[] RINGS = {1.0, 2.0};
	private static final double[] RINGS_WITH_BELLS = {2.4, 4.6};
	private static final double[] NO_RINGS = {};
	/** A ring hits whoever it runs under: so far before and behind it, up to this height above the floor. */
	public static final double RING_WIDE = .18;
	public static final double RING_HIGH = .45;
	private static final double RING_SPEED = 7.2;
	private static final double RING_FROM = .6;

	/** When rings set out in this act; {@code more} says whether the bells come with rings this time. */
	public static double[] rings(Act act, boolean more) {
		return act == Act.RING ? RINGS : act == Act.BELLS && more ? RINGS_WITH_BELLS : NO_RINGS;
	}

	/** How far from her a ring is that set out at {@code from}, or -1 if it is not on its way. */
	public static double ring(double a, double from) {
		double r = (a - from) * RING_SPEED;
		return r > 0 && r < 17 ? r + RING_FROM : -1;
	}

	/** How strong it still is; below .3 it hurts nobody. */
	public static double ringLeft(double a, double from) {
		double r = (a - from) * RING_SPEED;
		return r > 0 && r < 17 ? 1 - ramp(r, 13, 17) : 0;
	}

	// ---- the box ------------------------------------------------------------------------------------------

	/** When the box begins to fold up, when its crack can be struck, and when it crushes whoever is still in it. */
	public static final double BOX_AT = .35;
	public static final double BOX_CRACKS = 2.8;
	public static final double BOX_CRUSHES = 5.3;
	/** From its middle so far on every side the floor inside is free. */
	public static final double BOX_INSIDE = 1.5;
	private static final int[] BOX_ORDER = {0, 1, 3, 2};

	/** The middle of the box for somebody at x, z: always the middle of a block. */
	public static double boxX(double x) {
		return Math.floor(clamp(x, 5, 13.9)) + .5;
	}

	public static double boxZ(double z) {
		return Math.floor(clamp(z, 8, 13.9)) + .5;
	}

	/** How wide it is. */
	public static double boxSize(double a) {
		return lerp(3.5, 2.7, ramp(a, 3.2, 5.6));
	}

	/** How far a wall has folded up: 0 the one towards the doorway, 1 to the right, 2 towards her with the crack, 3 to the left. */
	public static double boxWall(int side, double a) {
		return ramp(a, .5 + BOX_ORDER[side] * .20, 1.35 + BOX_ORDER[side] * .20);
	}

	public static double boxLid(double a) {
		return ramp(a, 1.75, 2.5);
	}

	public static double boxCrack(double a) {
		return ramp(a, 2.5, 3.1);
	}

	// ---- her gaze -----------------------------------------------------------------------------------------

	/** How strong the light of her eye is; above .9 it hurts whoever stands in it. */
	public static double gazeOn(double a) {
		return ramp(a, 1.45, 1.65) * (1 - ramp(a, 6.0, 6.3));
	}

	/** Where it looks: 0 towards the doorway, growing to the right. */
	public static double gaze(double a) {
		return lerp(GAZE_FROM, 3.92, ramp(a, 1.6, 6.0));
	}

	public static final double GAZE_FROM = -2.36;

	/** How far to either side it reaches. */
	public static double gazeWide(double a) {
		return .19 * ease(gazeOn(a));
	}

	// ---- her heart ----------------------------------------------------------------------------------------

	/** How far she has sunk down and her heart lies bare in {@link Act#HEART}; above .6 it can be struck. */
	public static double heartBare(double a) {
		return ease(ramp(a, 1.1, 2.3)) * (1 - ease(ramp(a, 7.7, 8.8)));
	}

	public static final double HEART_OPEN = .6;
	/** How high it is then, and how far before her. */
	public static final double HEART_Y = 2.4;
	public static final double HEART_AHEAD = .1;

	// ---- the star on the floor ----------------------------------------------------------------------------

	/** Lines from each crystal to the {@code step}th next one, turned by {@code turn}; drawn from {@code from} on, burning at {@code at}. */
	public record Figure(int step, double turn, double from, double at) {
	}

	public static final List<Figure> FIGURES = List.of(new Figure(5, 0, 1.25, 2.6), new Figure(6, Math.PI / 12, 3.35, 4.5),
			new Figure(4, 0, 5.15, 6.2));
	/** How far from the middle the crystals stand; so far out the lines burn, and so near to one is too near. */
	public static final double RIM = 8.4;
	public static final double STAR_OUT = 8.6;
	public static final double STAR_NEAR = .45;
	/** When they can be struck back: they are left standing then. */
	public static final double STAR_ENDS = 6.75;

	/** When the crystal of an hour stands on the rim, and how long it stays once the star is over. */
	public static double plantedAt(int i) {
		return .1 + i * .045 + .75;
	}

	public static double plantStays(int i) {
		return 2.4 + i * .03;
	}

	/** Where the crystals stand when the figure is turned by {@code turn}. */
	public static double rimX(double i, double turn) {
		return MIDDLE + Math.sin(i * Math.PI / 6 + turn) * RIM;
	}

	public static double rimZ(double i, double turn) {
		return MIDDLE - Math.cos(i * Math.PI / 6 + turn) * RIM;
	}

	/** How far the crystals have turned by now. */
	public static double starTurn(double a) {
		double turn = 0;
		for (int n = 0; n < FIGURES.size(); n++) {
			Figure figure = FIGURES.get(n);
			if (a > figure.from - .5) {
				turn = lerp(n > 0 ? FIGURES.get(n - 1).turn : 0, figure.turn, ease(ramp(a, figure.from - .5, figure.from)));
			}
		}
		return turn;
	}

	/** The figure on the floor now, or null. */
	public static Figure figure(double a) {
		Figure now = null;
		for (Figure figure : FIGURES) {
			if (a >= figure.from && a < figure.at + 1.0) {
				now = figure;
			}
		}
		return now;
	}

	/** How strongly it burns; above .6 it hurts. */
	public static double burning(Figure figure, double a) {
		return a < figure.at ? 0 : 1 - ramp(a, figure.at + .30, figure.at + 1.0);
	}

	/** How far a place on the floor is from the nearest of its lines. */
	public static double starGap(Figure figure, double x, double z) {
		double best = 99;
		for (int i = 0; i < 12; i++) {
			double n = (i + figure.step / 2.0) * Math.PI / 6 + figure.turn;
			best = Math.min(best, Math.abs((x - MIDDLE) * Math.sin(n) - (z - MIDDLE) * Math.cos(n) - RIM * Math.cos(Math.PI * figure.step / 12)));
		}
		return best;
	}

	// ---- petals -------------------------------------------------------------------------------------------

	/**
	 * One petal. It is {@code born} in her eye, flies {@link #PETAL_FLIES} seconds to the middle of the floor and from there
	 * outwards. The {@code calm} ones can be struck back. {@code seed} is only for its looks.
	 */
	public record Petal(int id, double born, double angle, int dir, double speed, double seed, boolean calm) {
		/** How far from the middle it is, or -1 while it is not over the floor. */
		public double out(double a) {
			double f = a - born - PETAL_FLIES;
			double r = PETAL_FROM + speed * f;
			return f < 0 || r > PETAL_TO ? -1 : r;
		}

		public double x(double out) {
			return MIDDLE + Math.sin(angle + dir * out * PETAL_CURL) * out;
		}

		public double z(double out) {
			return MIDDLE - Math.cos(angle + dir * out * PETAL_CURL) * out;
		}
	}

	public static final double PETAL_FLIES = .7;
	public static final double PETAL_FROM = .8;
	public static final double PETAL_TO = 12.5;
	public static final double PETAL_CURL = .055;
	/** Whoever is nearer than this to one is hit, unless they are above it. */
	public static final double PETAL_REACH = .40;
	public static final double PETAL_HIGH = 1.2;
	/** Struck back, one needs so many seconds to get to her. */
	public static final double PETAL_BACK = .55;
	/** From when to when each turning flower pours them out, how many arms it has, how fast it turns, which way they curl, how fast they are. */
	private static final double[][] FLOWERS = {{.5, 3.2, 7, -.4255, 1, 3.7}, {3.7, 6.6, 6, .4945, -1, 4.3}, {3.76, 6.6, 6, -.20, 1, 3.0}};
	private static final double PETAL_EVERY = .13;
	/** All petals of the act; each one's id is its place in here. */
	public static final List<Petal> PETALS = petals();

	private static List<Petal> petals() {
		List<Petal> all = new ArrayList<>();
		for (int m = 0; m < FLOWERS.length; m++) {
			double[] flower = FLOWERS[m];
			int arms = (int) flower[2];
			for (int tick = 0; flower[0] + tick * PETAL_EVERY < flower[1]; tick++) {
				for (int i = 0; i < arms; i++) {
					boolean calm = m < 2 && tick % 3 == 1 && i == tick / 3 * (m > 0 ? 5 : 3) % arms || m == 1 && tick % 6 == 3 && i == tick % arms;
					all.add(new Petal(all.size(), flower[0] + tick * PETAL_EVERY, m * .4 + flower[3] * tick * PETAL_EVERY + i * TAU / arms,
							(int) flower[4], flower[5], hash((tick * 13 + i * 7 + m) * 3.7 + 1.3), calm));
				}
			}
		}
		return List.copyOf(all);
	}

	// ---- rain ---------------------------------------------------------------------------------------------

	/**
	 * One of the stars that fall. {@code slot} is its place among those of its {@code round}. A star with a {@code crystal}
	 * of 0 or more is that crystal of her crown instead, and an {@code aimed} one comes down where somebody is.
	 */
	public record Star(int slot, int round, double from, double x, double z, int crystal, boolean aimed) {
	}

	/** How long each of them falls. */
	public static final double STAR_FALLS = 1.15;
	public static final List<Star> STARS = stars();

	private static List<Star> stars() {
		List<Star> all = new ArrayList<>();
		for (int round = 0; round < 2; round++) {
			for (int n = 0; n < 24; n++) {
				double r = 1.72 * Math.sqrt(n + .5);
				double angle = (round > 0 ? -1 : 1) * n * 2.39996 + (round > 0 ? 1.1 : .4);
				int crystal = round == 0 && n % 6 == 3 ? n / 6 : round == 1 && n % 8 == 4 ? 4 + n / 8 : -1;
				all.add(new Star(n, round, round > 0 ? 4.0 + n * .085 : .35 + n * .115, clamp(MIDDLE + Math.sin(angle) * r, .9, 18.1),
						clamp(MIDDLE - Math.cos(angle) * r, .9, 18.1), crystal, round == 1 && n % 8 == 7));
			}
		}
		return List.copyOf(all);
	}

	/** Where an aimed star comes down for somebody at this x or z. */
	public static double starAim(double v) {
		return clamp(v, 1.5, 17.5);
	}

	// ---- the event horizon --------------------------------------------------------------------------------

	/** When it bursts: whoever is outside the calm place then is hit and thrown out. */
	public static final double BANG = 5.75;
	/** Blocks a second everybody is drawn to the middle at the strongest; with 흔들림 제거 less. Nearer than this nobody is drawn. */
	public static final double PULL = 2.1;
	public static final double PULL_CALM = 1.0;
	public static final double PULL_NEAR = 1.6;

	/** How strongly it draws everybody to the middle. */
	public static double pull(double a) {
		return ramp(a, 1.3, 2.2) * (1 - ramp(a, 5.0, 5.3));
	}

	/** How far round the middle one is safe. */
	public static double calmPlace(double a) {
		return 3.2 * ease(ramp(a, 1.9, 2.7)) * (1 - ease(ramp(a, 8.2, 8.7)));
	}

	/** After the burst the heart hangs in the middle; above .8 it can be struck. */
	public static double horizonHeart(double a) {
		return ease(ramp(a, 6.1, 6.6)) * (1 - ease(ramp(a, 8.2, 8.7)));
	}

	public static final double HORIZON_HEART_OPEN = .8;
	public static final double HORIZON_HEART_Y = 2.35;

	// ---- the three hands ----------------------------------------------------------------------------------

	/** Half as wide and as long as this each hand is. */
	private static final double[] HAND_WIDE = {.60, .46, .26};
	private static final double[] HAND_LONG = {5.6, 7.6, 9.2};
	private static final double[] HAND_FROM = {Math.PI + 1.1, Math.PI - .9, Math.PI - 2.6};
	private static final double[] HAND_SPEED = {.34, .70, 1.62};
	/** They hurt up to this height above the floor. */
	public static final double HAND_HIGH = .32;

	/** How far the hands have come out of the floor; above .9 they hurt. */
	public static double handsUp(double a) {
		return ramp(a, .3, 1.2) * (1 - ramp(a, 8.3, 9.0));
	}

	/** Where a hand points: 0 away from the doorway, growing to the right. */
	public static double hand(int i, double a) {
		return HAND_FROM[i] + Math.max(0, a - .9) * HAND_SPEED[i];
	}

	public static double handWide(int i) {
		return HAND_WIDE[i];
	}

	public static double handLong(int i) {
		return HAND_LONG[i];
	}

	public static double handSpeed(int i) {
		return HAND_SPEED[i];
	}

	/** Whether a hand lies over this place of the floor. */
	public static boolean handOver(int i, double a, double x, double z) {
		double s = Math.sin(hand(i, a));
		double c = Math.cos(hand(i, a));
		double along = (x - MIDDLE) * s - (z - MIDDLE) * c;
		double across = (x - MIDDLE) * c + (z - MIDDLE) * s;
		return along > .5 && along < HAND_LONG[i] && Math.abs(across) < HAND_WIDE[i] * .8 + .08;
	}

	/** Crystals that fall beside somebody meanwhile: when, which one, and how far beside them. */
	public record Beside(double at, int crystal, double x, double z) {
	}

	public static final List<Beside> BESIDE = List.of(new Beside(2.2, 3, 2.2, -2), new Beside(3.8, 7, -2, -1), new Beside(5.4, 11, 1.4, -1.6));
	public static final double BESIDE_FALLS = 1.0;
	public static final double BESIDE_STAYS = 6;
	public static final double BESIDE_LEAST_Z = 4;
}
