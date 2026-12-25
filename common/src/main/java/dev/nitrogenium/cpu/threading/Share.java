package dev.nitrogenium.cpu.threading;

/**
 * How many threads make the world (the game's pool: terrain, light, reading and writing) and how many turn it into shapes
 * (our builders). Both used to get all that may be used, and together they were twice as many as there are cores: the frame
 * and the world's own tick had to queue with them. Now there is one number that follows what is going on; the pool may use
 * all of it, and the builders a part while the pool is busy. No game classes here.
 */
final class Share {
	enum Mode { LOADING, CALM, WALK, RUSH }

	/** Blocks a second that count as a flight, and below which it is over. Sprinting and jumping is 7. */
	private static final double FAST = 8.5, SLOW = 6;
	private static final int HOLD = 8, REST = 12, LINGER = 8; // quarters of a second

	final int cores, base;
	/** The most the two together may have, and the least the pool and the builders are left with. */
	final int most;
	private Mode mode = Mode.LOADING;
	private int fast, slow, extra, busyFor;
	/** The answer. */
	int making, building;

	/** @param base what is right for this device in general, see {@link ThreadBudget} */
	Share(int cores, int base, boolean phone) {
		this.cores = cores;
		this.base = base;
		most = Math.max(base, Math.min(cores - 1, base + (phone ? 2 : Math.max(2, cores / 6))));
		making = building = Math.max(1, most);
	}

	Mode mode() {
		return mode;
	}

	int total() {
		return switch (mode) {
			case LOADING -> Math.max(1, cores - 1);
			case RUSH -> Math.min(most, base + extra);
			case WALK -> base;
			case CALM -> Math.max(Math.min(2, base), base - Math.max(1, base / 4));
		};
	}

	/**
	 * Four times a second.
	 *
	 * @param loading no world is on the screen: nobody waits for a frame
	 * @param speed   blocks a second, sideways
	 * @param behind  much of the land around is not there yet
	 * @param late    frames take clearly longer than they may
	 * @param hot     the device is too warm for more
	 * @param makes   the pool has work; @param builds sections that wait for a builder
	 * @param own     the world is made here, not by a server
	 */
	void next(boolean loading, double speed, boolean behind, boolean late, boolean hot, boolean makes, int builds, boolean own) {
		boolean rush = speed > FAST || behind;
		if (rush) {
			fast++;
			slow = 0;
		} else if (speed < SLOW) {
			slow++;
			fast = 0;
		}
		Mode was = mode;
		if (loading) mode = Mode.LOADING;
		else if (fast >= 2) mode = Mode.RUSH;
		else if (mode == Mode.LOADING || mode == Mode.RUSH && slow >= HOLD) mode = Mode.WALK;
		else if (mode == Mode.WALK && slow >= HOLD + REST && builds < 32) mode = Mode.CALM;
		else if (mode == Mode.CALM && (speed > SLOW || builds >= 64)) mode = Mode.WALK;
		if (mode == Mode.RUSH) {
			if (was != Mode.RUSH) extra = most - base;
			else if (late || hot) extra = Math.max(0, extra - 1);
			else extra = Math.min(most - base, extra + 1);
		}

		// work comes in bursts: a moment without any does not mean that it is over
		if (makes) busyFor = LINGER;
		else if (busyFor > 0) busyFor--;
		int all = total();
		if (mode == Mode.LOADING) {
			making = building = all;
		} else if (!own) { // the pool only unpacks what comes from the server
			building = all;
			making = Math.max(1, all / 2);
		} else {
			// The land has to be there before it can be built, so the pool is never held back below the number of the mode:
			// threads without work cost nothing. The builders step aside while it is busy, unless they are far behind.
			making = all;
			building = busyFor == 0 ? all : Math.max(1, Math.round(all * (builds > 200 ? 0.67f : mode == Mode.RUSH ? 0.4f : 0.5f)));
		}
	}
}
