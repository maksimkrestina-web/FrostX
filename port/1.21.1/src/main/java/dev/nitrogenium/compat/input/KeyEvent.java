package dev.nitrogenium.compat.input;

import org.lwjgl.glfw.GLFW;

/** 1.21.8 stand-in for 1.21.9's key event record, with the same helpers the mod's screens use. */
public record KeyEvent(int key, int scancode, int modifiers) {
	public int input() {
		return key;
	}

	public boolean hasShiftDown() {
		return (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
	}

	public boolean hasControlDown() {
		return (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
	}

	public boolean isEscape() {
		return key == GLFW.GLFW_KEY_ESCAPE;
	}

	public boolean isLeft() {
		return key == GLFW.GLFW_KEY_LEFT;
	}

	public boolean isRight() {
		return key == GLFW.GLFW_KEY_RIGHT;
	}

	public boolean isUp() {
		return key == GLFW.GLFW_KEY_UP;
	}

	public boolean isDown() {
		return key == GLFW.GLFW_KEY_DOWN;
	}

	public boolean isCycleFocus() {
		return key == GLFW.GLFW_KEY_TAB;
	}

	public boolean isConfirmation() {
		return key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
	}

	public boolean isSelection() {
		return isConfirmation() || key == GLFW.GLFW_KEY_SPACE;
	}
}
