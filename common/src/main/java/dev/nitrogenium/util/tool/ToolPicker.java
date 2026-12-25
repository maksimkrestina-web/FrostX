package dev.nitrogenium.util.tool;

/** Which of nine slots is best for a block. Numbers only, nothing of the game. */
public final class ToolPicker {
	private static final double DROPS = 1_000_000, BETTER = 10_000;

	private ToolPicker() {
	}

	public static int pick(float[] speed, boolean[] correct, boolean[] usable, int current, boolean needsTool) {
		return pick(speed, correct, usable, new int[speed.length], current, needsTool);
	}

	/**
	 * @param speed     how fast each digs there (1: like a hand)
	 * @param correct   whether something falls out with it
	 * @param usable    false for one that has to be spared
	 * @param gain      how much more falls out with it: Fortune on ore, Silk Touch on glass
	 * @param current   the one in the hand
	 * @param needsTool nothing falls out without the right one
	 * @return the slot to take; {@code current} if none is really better
	 */
	public static int pick(float[] speed, boolean[] correct, boolean[] usable, int[] gain, int current, boolean needsTool) {
		int best = current;
		double most = worth(speed[current], correct[current], usable[current], gain[current], needsTool);
		for (int i = 0; i < speed.length; i++) {
			// nothing that digs like a hand is worth a change, unless more falls out
			if (i == current || !usable[i] || speed[i] <= 1.001f && gain[i] == 0) continue;
			double w = worth(speed[i], correct[i], true, gain[i], needsTool);
			if (w <= most + 1e-3) continue;
			best = i;
			most = w;
		}
		return best;
	}

	private static double worth(float speed, boolean correct, boolean usable, int gain, boolean needsTool) {
		if (!usable) return -1;
		boolean drops = !needsTool || correct;
		return speed + (needsTool && correct ? DROPS : 0) + (drops ? gain * BETTER : 0);
	}
}
