package dev.nitrogenium.governor;

/**
 * How long the frames take.
 * <p>
 * A frame costs a few additions here, no matter how many frames the answers reach back over: its time is counted in a
 * class of times about 2 % wide, and the counts of the last ten seconds are kept by adding the newest half second and
 * taking away the oldest. Nothing is ever sorted, and an answer is worked out only when somebody asks for it. Render
 * thread only.
 */
public final class Frames {
	/** Classes per doubling of the time (as a power of two), from 1/64 of a millisecond to about a second. */
	private static final int FINE = 5, DOUBLINGS = 16, CLASSES = DOUBLINGS << FINE;
	private static final int FIRST = Float.floatToRawIntBits(1 / 64f) >> 23 - FINE;
	private static final int SLICES = 20, PIECES = 8, RECENT = 1024;
	private static final long SLICE = 500_000_000L, PIECE = 125_000_000L, FRESH = 250_000_000L;

	private static final int[][] slices = new int[SLICES][CLASSES];
	private static final int[] all = new int[CLASSES];
	private static int slice, frames;
	private static long sliceBegan, last;

	// the last second, in eighths
	private static final int[] pieceFrames = new int[PIECES];
	private static final long[] pieceTime = new long[PIECES];
	private static int piece;

	/** The newest frames one by one, for graphs. */
	private static final float[] recent = new float[RECENT];
	private static int next, known;

	private static long asked;
	private static float fps, median, p95, p99, low1, low01;

	private Frames() {
	}

	/** At the start of every frame. The time of the frame that has just ended in milliseconds, 0 if it does not count. */
	static float frame(long now) {
		long time = now - last;
		boolean first = last == 0;
		last = now;
		// a second without a picture is a loading screen or a hidden window
		if (first || time <= 0 || time >= 1_000_000_000L) return 0;
		if (now - sliceBegan >= SLICE) turn(now);
		add(time);
		return time / 1e6f;
	}

	static void add(long time) {
		float ms = time / 1e6f;
		int c = kind(ms);
		slices[slice][c]++;
		all[c]++;
		frames++;
		recent[next] = ms;
		next = next + 1 & RECENT - 1;
		if (known < RECENT) known++;
		if (pieceTime[piece] >= PIECE) {
			piece = (piece + 1) % PIECES;
			pieceFrames[piece] = 0;
			pieceTime[piece] = 0;
		}
		pieceFrames[piece]++;
		pieceTime[piece] += time;
	}

	/** The oldest half second goes. */
	static void turn(long now) {
		sliceBegan = now;
		slice = (slice + 1) % SLICES;
		int[] old = slices[slice];
		for (int c = 0; c < CLASSES; c++) {
			all[c] -= old[c];
			frames -= old[c];
			old[c] = 0;
		}
	}

	/** The class of a time: the leading bits of the number itself. */
	private static int kind(float ms) {
		return Math.max(0, Math.min(CLASSES - 1, (Float.floatToRawIntBits(ms) >> 23 - FINE) - FIRST));
	}

	/** The time in the middle of a class. */
	private static float middle(int c) {
		return Float.intBitsToFloat((c + FIRST << 23 - FINE) + (1 << 22 - FINE));
	}

	static void clear() {
		for (int[] s : slices) java.util.Arrays.fill(s, 0);
		java.util.Arrays.fill(all, 0);
		java.util.Arrays.fill(pieceFrames, 0);
		java.util.Arrays.fill(pieceTime, 0);
		frames = next = known = 0;
		last = asked = sliceBegan = 0;
	}

	/** Answers are at most a quarter of a second old. */
	private static void ask() {
		long now = last;
		if (asked != 0 && now - asked < FRESH) return;
		asked = now;
		long time = 0;
		int n = 0;
		for (int i = 0; i < PIECES; i++) {
			time += pieceTime[i];
			n += pieceFrames[i];
		}
		fps = time > 0 ? n * 1e9f / time : 0;
		median = upTo(0.5);
		p95 = upTo(0.95);
		p99 = upTo(0.99);
		low1 = slowest(0.01);
		low01 = slowest(0.001);
	}

	/** The time that this share of the frames stays within. */
	private static float upTo(double share) {
		int left = (int) Math.ceil(frames * share);
		if (left <= 0) return 0;
		for (int c = 0; c < CLASSES; c++) if ((left -= all[c]) <= 0) return middle(c);
		return middle(CLASSES - 1);
	}

	/** Frames per second in the slowest share of the frames, at least one of them. */
	private static float slowest(double share) {
		int most = Math.min(frames, Math.max(1, (int) Math.ceil(frames * share))), left = most;
		double sum = 0;
		for (int c = CLASSES - 1; c >= 0 && left > 0; c--) {
			int n = Math.min(left, all[c]);
			sum += n * (double) middle(c);
			left -= n;
		}
		return sum > 0 ? (float) (1000 * most / sum) : 0;
	}

	/** Frames per second over the last second. */
	public static float fps() {
		ask();
		return fps;
	}

	/** Mean time of a frame over the last second, in milliseconds. */
	public static float ms() {
		ask();
		return fps > 0 ? 1000 / fps : 0;
	}

	/** Frames per second in the slowest hundredth of the frames of the last ten seconds. */
	public static float low1() {
		ask();
		return low1;
	}

	/** The same for the slowest thousandth. */
	public static float low01() {
		ask();
		return low01;
	}

	public static float median() {
		ask();
		return median;
	}

	public static float p95() {
		ask();
		return p95;
	}

	public static float p99() {
		ask();
		return p99;
	}

	/** Copies the times of the newest frames, oldest first, and says how many there were. */
	public static int recent(float[] out) {
		int n = Math.min(out.length, known);
		for (int i = 0; i < n; i++) out[i] = recent[next - n + i & RECENT - 1];
		return n;
	}
}
