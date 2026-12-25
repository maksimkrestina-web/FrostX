package dev.nitrogenium.compat.input;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A screen that hears of the mouse and the keys the way screens do since 1.21.9, so that the mod's own are the same in all versions. */
public abstract class InputScreen extends Screen {
	protected InputScreen(Component title) {
		super(title);
	}

	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		return super.mouseClicked(click.x(), click.y(), click.button());
	}

	public boolean mouseReleased(MouseButtonEvent click) {
		return super.mouseReleased(click.x(), click.y(), click.button());
	}

	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		return super.mouseDragged(click.x(), click.y(), click.button(), dx, dy);
	}

	public boolean keyPressed(KeyEvent key) {
		return super.keyPressed(key.key(), key.scancode(), key.modifiers());
	}

	public boolean keyReleased(KeyEvent key) {
		return super.keyReleased(key.key(), key.scancode(), key.modifiers());
	}

	public boolean charTyped(CharacterEvent letter) {
		return super.charTyped(letter.character(), letter.modifiers());
	}

	@Override
	public final boolean mouseClicked(double x, double y, int button) {
		return mouseClicked(new MouseButtonEvent(x, y, button), false);
	}

	@Override
	public final boolean mouseReleased(double x, double y, int button) {
		return mouseReleased(new MouseButtonEvent(x, y, button));
	}

	@Override
	public final boolean mouseDragged(double x, double y, int button, double dx, double dy) {
		return mouseDragged(new MouseButtonEvent(x, y, button), dx, dy);
	}

	@Override
	public final boolean keyPressed(int key, int scan, int modifiers) {
		return keyPressed(new KeyEvent(key, scan, modifiers));
	}

	@Override
	public final boolean keyReleased(int key, int scan, int modifiers) {
		return keyReleased(new KeyEvent(key, scan, modifiers));
	}

	@Override
	public final boolean charTyped(char letter, int modifiers) {
		return charTyped(new CharacterEvent(letter, modifiers));
	}
}
