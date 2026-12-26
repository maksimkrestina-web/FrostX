package dev.nitrogenium.util.net;

/** How long to wait before the next try. Numbers only. */
public final class Backoff {
	private Backoff() {
	}

	/**
	 * Five seconds, then twice as long each time, a minute at most; a tenth more or less, so that many players who were thrown out
	 * together do not all come back in the same second.
	 *
	 * @param random 0 to 1
	 */
	public static int delaySeconds(int tries, double random) {
		double wait = Math.min(60, 5 * Math.pow(2, Math.max(0, Math.min(tries, 30))));
		return (int) Math.max(3, Math.round(wait * (0.9 + 0.2 * Math.max(0, Math.min(1, random)))));
	}
}
