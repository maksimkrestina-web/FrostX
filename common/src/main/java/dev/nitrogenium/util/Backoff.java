package dev.nitrogenium.util;

/** Reconnect delays: pure arithmetic, so it can be tested without the game. */
public final class Backoff {
	private Backoff() {
	}

	/**
	 * Wait before try {@code attempt} (0-based): 5 s doubled per try, at most 60 s, spread by ±10 %
	 * ({@code random} in [0, 1)) so many players dropped together do not all return in the same
	 * second. Never under 3 s.
	 */
	public static int delaySeconds(int attempt, double random) {
		double base = Math.min(60.0, 5.0 * Math.pow(2, Math.max(0, Math.min(attempt, 30))));
		double spread = 1.0 + (Math.max(0.0, Math.min(1.0, random)) * 2.0 - 1.0) * 0.1;
		return (int) Math.max(3, Math.round(base * spread));
	}
}
