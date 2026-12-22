package dev.nitrogenium.governor;

/**
 * Decision core of {@link PerformanceGovernor}, free of game state so it can be tested on its own.
 * <p>
 * Two independent axes: CPU (particles, entity distance, chunk upload budget) and GPU (3D render
 * scale, the built-in shaders' heavy effects). Each 500 ms window is classified with hysteresis:
 * <ul>
 *   <li><b>bad</b>: smoothed average over 112 % of the target frame time, smoothed 99th percentile
 *       over 190 %, or more than 8 % of the window lost to GC pauses;</li>
 *   <li><b>good</b>: smoothed average under 82 %, 99th percentile under 135 %, GC under 3 %;</li>
 *   <li>anything in between holds the current state (no creeping either way).</li>
 * </ul>
 * A bad window is attributed to a bottleneck: GC (pauses), THERMAL (a sensor at its limit), GPU (the
 * render thread spends over a quarter of the frame waiting in the buffer swap, i.e. for the GPU) or
 * CPU (otherwise). Two bad windows in a row lower one step on the axis that bottleneck points to, at
 * most every 1.5 s. Raising needs {@link #raiseWindows} good windows in a row (4 s at first), at
 * most every 4 s, never while the device is hot or warm, and undoes the most recent step first.
 * A raise that is followed by a drop within 15 s doubles the windows the next raise needs (up to
 * 2 minutes); a raise that holds for 15 s halves it again. Under a load that only just fits the
 * governor therefore settles at the level that works instead of swinging between two levels.
 * After every change the smoothing starts over, so frames from before the change do not count
 * against the new level.
 */
final class GovernorPolicy {
	enum Bottleneck { NONE, CPU, GPU, GC, THERMAL }

	static final int AXIS_MAX = 4;
	static final int CPU = 0, GPU = 1;
	static final int BASE_RAISE_WINDOWS = 8, MAX_RAISE_WINDOWS = 240;
	static final long DROP_COOLDOWN = 1_500_000_000L, RAISE_COOLDOWN = 4_000_000_000L;
	static final long PREMATURE_RAISE = 15_000_000_000L;
	static final float GPU_SWAP_SHARE = 0.25f;

	int cpu, gpu;
	/** False when nothing on the GPU axis would help (no dynamic resolution, no shader chain). */
	boolean gpuUseful = true;
	Bottleneck bottleneck = Bottleneck.NONE;
	int raiseWindows = BASE_RAISE_WINDOWS;
	private float smAvg = -1f, smP99 = -1f;
	private int badRun, goodRun;
	private long lastChange = Long.MIN_VALUE / 2, lastRaise = Long.MIN_VALUE / 2;
	/** A raise happened and it is not yet known whether it holds. */
	private boolean raisePending;
	/** Axes in the order they were lowered; raising takes the newest first. */
	private final int[] stack = new int[AXIS_MAX * 2];
	private int stackSize;

	int level() {
		return Math.max(cpu, gpu);
	}

	void reset() {
		cpu = gpu = 0;
		stackSize = 0;
		raisePending = false;
		raiseWindows = BASE_RAISE_WINDOWS;
		badRun = goodRun = 0;
		bottleneck = Bottleneck.NONE;
		smAvg = smP99 = -1f;
	}

	/** Forget the smoothing (menus, loading): the next windows start fresh. */
	void hold() {
		badRun = goodRun = 0;
		smAvg = smP99 = -1f;
	}

	/**
	 * One 500 ms window. {@code swapShare}: fraction of the frame spent in the buffer swap;
	 * {@code hot}/{@code warm}: a temperature sensor at / just below its limit. Returns true when a
	 * level changed.
	 */
	boolean window(long now, float avgMs, float p99Ms, float targetMs, float gcFraction, float swapShare, boolean hot, boolean warm) {
		smAvg = smAvg < 0f ? avgMs : smAvg + (avgMs - smAvg) * 0.4f;
		smP99 = smP99 < 0f ? p99Ms : smP99 + (p99Ms - smP99) * 0.3f;
		boolean gcBound = gcFraction > 0.08f;
		boolean bad = smAvg > targetMs * 1.12f || smP99 > targetMs * 1.9f || gcBound;
		boolean good = smAvg < targetMs * 0.82f && smP99 < targetMs * 1.35f && gcFraction < 0.03f;

		if (bad) {
			badRun++;
			goodRun = 0;
			bottleneck = gcBound ? Bottleneck.GC : hot ? Bottleneck.THERMAL
					: swapShare > GPU_SWAP_SHARE ? Bottleneck.GPU : Bottleneck.CPU;
		} else if (good) {
			goodRun++;
			badRun = 0;
			bottleneck = Bottleneck.NONE;
		} else {
			badRun = 0;
			goodRun = 0;
		}

		if (raisePending && now - lastRaise >= PREMATURE_RAISE) {
			// the last raise held: there is headroom, the next one may come sooner
			raisePending = false;
			raiseWindows = Math.max(BASE_RAISE_WINDOWS, raiseWindows / 2);
		}

		if (badRun >= 2 && now - lastChange >= DROP_COOLDOWN) {
			int axis = axisFor(bottleneck);
			if (lower(axis)) {
				if (raisePending && now - lastRaise < PREMATURE_RAISE) raiseWindows = Math.min(MAX_RAISE_WINDOWS, raiseWindows * 2);
				raisePending = false;
				lastChange = now;
				hold();
				return true;
			}
			return false;
		}
		if (goodRun >= raiseWindows && now - lastChange >= RAISE_COOLDOWN && !hot && !warm && stackSize > 0) {
			int axis = stack[--stackSize];
			if (axis == CPU && cpu > 0) cpu--;
			else if (axis == GPU && gpu > 0) gpu--;
			lastChange = now;
			lastRaise = now;
			raisePending = true;
			hold();
			return true;
		}
		return false;
	}

	/** Axis to lower for a bottleneck; the other one if that is already at its lowest. */
	private int axisFor(Bottleneck b) {
		int preferred = switch (b) {
			case GPU, THERMAL -> GPU;
			default -> CPU; // CPU, GC (fewer particles and entities: less to allocate), NONE
		};
		if (preferred == GPU && !gpuUseful) preferred = CPU;
		int current = preferred == GPU ? gpu : cpu;
		if (current < AXIS_MAX) return preferred;
		if (preferred == CPU && !gpuUseful) return CPU;
		return preferred == GPU ? CPU : GPU;
	}

	private boolean lower(int axis) {
		if (axis == GPU) {
			if (gpu >= AXIS_MAX) return false;
			gpu++;
		} else {
			if (cpu >= AXIS_MAX) return false;
			cpu++;
		}
		if (stackSize < stack.length) stack[stackSize++] = axis;
		return true;
	}
}
