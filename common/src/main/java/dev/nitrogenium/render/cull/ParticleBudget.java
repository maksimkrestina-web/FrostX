package dev.nitrogenium.render.cull;

/** Soft particle cap: how much of the new particles are accepted at a given live count. */
public final class ParticleBudget {
	/** Fraction of the cap at which thinning starts. */
	static final double SOFT_START = 0.75;

	private ParticleBudget() {
	}

	/** 1 below {@link #SOFT_START} of the cap, then falling linearly to 0 at the cap. */
	public static double acceptance(int live, int cap) {
		if (cap <= 0) return 0.0;
		double start = cap * SOFT_START;
		if (live <= start) return 1.0;
		if (live >= cap) return 0.0;
		return (cap - live) / (cap - start);
	}
}
