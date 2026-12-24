package dev.nitrogenium.util.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ToolPickerTest {
	private static final boolean[] ALL = {true, true, true, true};

	@Test
	void takesTheFasterTool() {
		assertEquals(2, ToolPicker.pick(new float[]{1, 2, 8, 1}, new boolean[4], ALL, 0, false));
	}

	@Test
	void keepsTheHeldToolWhenEquallyGood() {
		assertEquals(3, ToolPicker.pick(new float[]{8, 1, 8, 8}, new boolean[4], ALL, 3, false));
	}

	@Test
	void theDropComesBeforeSpeed() {
		// a golden pickaxe is faster on diamond ore but gets nothing
		assertEquals(1, ToolPicker.pick(new float[]{1, 6, 12, 1}, new boolean[]{false, true, false, false}, ALL, 0, true));
	}

	@Test
	void aBareHandIsNeverSwitchedTo() {
		assertEquals(0, ToolPicker.pick(new float[]{0.5f, 1, 1, 1}, new boolean[4], ALL, 0, false));
	}

	@Test
	void sparesToolsAboutToBreak() {
		assertEquals(1, ToolPicker.pick(new float[]{8, 4, 1, 1}, new boolean[4], new boolean[]{false, true, true, true}, 0, false));
	}
}
