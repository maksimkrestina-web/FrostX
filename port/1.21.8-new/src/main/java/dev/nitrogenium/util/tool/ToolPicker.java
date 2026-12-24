package dev.nitrogenium.util.tool;

/** Which hotbar slot mines a block best. Pure arithmetic, no game classes. */
public final class ToolPicker {
	private ToolPicker() {
	}

	/**
	 * @param speed     mining speed of each slot on the block (1 = bare hand)
	 * @param correct   whether the slot's item makes the block drop something
	 * @param usable    false for tools that must be spared (about to break)
	 * @param current   the slot held now
	 * @param needsTool the block drops nothing without the right tool
	 * @return the slot to hold; {@code current} when nothing is really better
	 */
	public static int pick(float[] speed, boolean[] correct, boolean[] usable, int current, boolean needsTool) {
		int best = current;
		double bestScore = score(speed[current], correct[current], usable[current], needsTool);
		for (int i = 0; i < speed.length; i++) {
			// only something that really mines faster than a hand is worth a switch
			if (i == current || !usable[i] || speed[i] <= 1.001f) continue;
			double s = score(speed[i], correct[i], true, needsTool);
			if (s > bestScore + 1e-3) {
				best = i;
				bestScore = s;
			}
		}
		return best;
	}

	/** A tool that gets the drop beats any speed; among those the faster one wins. */
	private static double score(float speed, boolean correct, boolean usable, boolean needsTool) {
		if (!usable) return -1;
		return speed + (needsTool && correct ? 1_000_000 : 0);
	}
}
