package dev.nitrogenium.util.tool;

/**
 * "Press again to drop": the first press is refused, a second one within the window goes through.
 * Holding the key down repeats presses, so the key has to be let go in between. No game classes.
 */
public final class DropGate {
	public static final long WINDOW_MS = 1500;
	private long asked = Long.MIN_VALUE / 2;
	private int slot = -1;
	private boolean released;

	/** Every tick: whether the drop key is down. */
	public void key(boolean down) {
		if (!down) released = true;
	}

	/** True when this press may drop the item in {@code slot}. */
	public boolean press(int slot, long now) {
		if (slot == this.slot && released && now - asked <= WINDOW_MS) {
			this.slot = -1;
			return true;
		}
		// a held key must not push the end of the window further away on every repeat
		if (slot != this.slot || released || now - asked > WINDOW_MS) asked = now;
		this.slot = slot;
		released = false;
		return false;
	}
}
