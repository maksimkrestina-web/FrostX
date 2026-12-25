package dev.nitrogenium.util.tool;

/** One press asks, a second one soon after goes through. A key that is held repeats its press: it has to be let go in between. Nothing of the game. */
public final class DropGate {
	public static final long WINDOW_MS = 1500;
	private long asked = Long.MIN_VALUE / 2;
	private int slot = -1;
	private boolean free;

	/** Every tick: whether the key is down. */
	public void key(boolean down) {
		free |= !down;
	}

	/** True if this press may throw away what lies in that slot. */
	public boolean press(int slot, long now) {
		boolean same = slot == this.slot, soon = now - asked <= WINDOW_MS;
		if (same && soon && free) {
			this.slot = -1;
			return true;
		}
		// the repeated presses of a held key do not move the end of the time away
		if (!same || !soon || free) asked = now;
		this.slot = slot;
		free = false;
		return false;
	}
}
