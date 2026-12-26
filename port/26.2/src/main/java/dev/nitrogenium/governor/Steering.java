package dev.nitrogenium.governor;

/**
 * Decides what to take away when the frame rate asked for is not reached, and when to give it back. There is no game in
 * here: it is told about half a second at a time, and can be tried on a made-up device.
 * <p>
 * There are two dials. The processor's thins out particles and brings the mobs' edge nearer; the graphics card's switches
 * off the expensive parts of the shaders and then lowers the resolution.
 * <ul>
 * <li>Too slow for a second: the dial of the part that holds the frame up is turned. How far the resolution has to go down
 * is worked out from how far the frame is off, so the right size is found at once and not in a dozen steps.</li>
 * <li>A turn has to pay for itself. If two of them made the frames no faster, something else sets the pace, such as the
 * screen or a limit of the system: what they took is given back and the dial is left alone for a while.</li>
 * <li>Fast enough for a while, and the device not hot: the last thing taken away is tried again. If that was too early, the next try waits twice
 * as long, so a load that only just fits does not make the picture swing.</li>
 * </ul>
 */
final class Steering {
	enum Brake { NONE, CPU, GPU, THERMAL }

	static final int CPU = 0, GPU = 1, MOST_CPU = 4;
	/** One step of the resolution. */
	static final double STEP = 0.05;
	/** Half seconds of good frames before something is given back: usually, at least and at most. */
	static final int PATIENCE = 6, LEAST = 3, LONGEST = 240;
	private static final long SECOND = 1_000_000_000L, HELD = 8 * SECOND, REST = 20 * SECOND, LONGEST_REST = 300 * SECOND;

	/** Steps taken on each dial. */
	final int[] taken = new int[2];
	final int[] most = {MOST_CPU, 0};
	/** How many of the graphics card's steps switch something off before the resolution goes down. */
	int plain;
	double full = 1;
	int patience = PATIENCE;
	Brake brake = Brake.NONE;

	private float mean = -1, before;
	private int slow, fast, settle, tried = -1, turns, steps;
	private boolean trial;
	private long changed = -HELD;
	private final long[] shut = new long[2], rest = {REST, REST};
	/** The dial of every step that is taken, oldest first. */
	private final byte[] order = new byte[64];
	private int known;

	/** What the graphics card's dial can do: {@code plain} steps that switch something off, then the resolution from {@code full} to {@code least}. */
	void reach(int plain, double full, double least) {
		int most = Math.min(order.length - MOST_CPU, plain + (int) Math.ceil(Math.max(0, full - least) / STEP - 1e-6));
		if (plain != this.plain || most != this.most[GPU] || full != this.full) {
			while (taken[GPU] > 0) drop(GPU);
			this.plain = plain;
			this.full = full;
			this.most[GPU] = most;
			start(0);
		}
	}

	/** The resolution to draw at. */
	double scale() {
		return full - STEP * Math.max(0, taken[GPU] - plain);
	}

	void reset() {
		taken[CPU] = taken[GPU] = known = 0;
		patience = PATIENCE;
		brake = Brake.NONE;
		trial = false;
		shut[CPU] = shut[GPU] = 0;
		rest[CPU] = rest[GPU] = REST;
		start(0);
	}

	/** What was measured so far says nothing any more. */
	void start(int settle) {
		mean = -1;
		slow = fast = 0;
		this.settle = settle;
		if (settle == 0) tried = -1;
	}

	/**
	 * Half a second has passed. {@code ms}: mean time of its frames, {@code wait}: the share of it that was spent waiting for
	 * the graphics card, the screen or a limit. Returns whether a dial was turned.
	 */
	boolean halfSecond(long now, float ms, float wait, float target, boolean hot, boolean warm) {
		// the first moments after a change are spent on making new pictures to draw into
		if (settle > 0) {
			settle--;
			return false;
		}
		mean = mean < 0 ? ms : (mean + ms) / 2;
		boolean bad = mean > target * 1.1f;
		// at the target and waiting: there is room; at the target and busy: there is none
		boolean good = mean < target * 0.85f || mean <= target * 1.04f && wait > 0.2f;
		slow = bad ? slow + 1 : 0;
		fast = good ? fast + 1 : 0;
		if (trial && now - changed >= HELD) {
			trial = false;
			patience = Math.max(LEAST, patience / 2);
		}
		if (!bad) {
			tried = -1;
			brake = Brake.NONE;
			if (fast < patience || hot || warm || known == 0) return false;
			drop(order[known - 1]);
			trial = true;
			changed = now;
			start(1);
			return true;
		}
		if (slow < 2) return false;
		int dial = hot || wait > 0.25f ? GPU : CPU;
		brake = hot ? Brake.THERMAL : dial == GPU ? Brake.GPU : Brake.CPU;
		if (tried >= 0 && turns >= 2 && mean > before * 0.95f) {
			while (steps-- > 0) drop(tried);
			shut[tried] = now + rest[tried];
			rest[tried] = Math.min(LONGEST_REST, rest[tried] * 2);
			changed = now;
			trial = false;
			start(0);
			return true;
		}
		if (!open(dial, now)) dial = 1 - dial;
		if (!open(dial, now)) return false;
		if (dial != tried || mean <= before * 0.95f) {
			if (dial == tried) rest[dial] = REST;
			tried = dial;
			turns = steps = 0;
			before = mean;
		}
		if (trial) {
			trial = false;
			patience = Math.min(LONGEST, patience * 2);
		}
		int n = dial == GPU ? lower(target) : 1;
		turns++;
		steps += take(dial, n, now);
		return true;
	}

	private boolean open(int dial, long now) {
		return taken[dial] < most[dial] && now >= shut[dial];
	}

	/** Steps on the graphics card's dial that should bring the frame to the target: about 70 % of its work goes with the number of pixels. */
	private int lower(float target) {
		if (taken[GPU] < plain) return 1;
		double s = scale(), wanted = (target * 0.95 / mean - 0.3) / 0.7;
		return Math.max(1, Math.min(5, (int) Math.ceil((s - s * Math.sqrt(Math.max(0.2, wanted))) / STEP - 1e-6)));
	}

	private int take(int dial, int n, long now) {
		n = Math.min(Math.min(n, most[dial] - taken[dial]), order.length - known);
		for (int i = 0; i < n; i++) order[known++] = (byte) dial;
		taken[dial] += n;
		changed = now;
		start(1);
		return n;
	}

	/** Gives back the newest step of a dial. */
	private void drop(int dial) {
		for (int i = known - 1; i >= 0; i--) {
			if (order[i] != dial) continue;
			System.arraycopy(order, i + 1, order, i, known - i - 1);
			known--;
			taken[dial]--;
			return;
		}
	}
}
