package dev.nitrogenium.compat.input;

/** 1.21.8 stand-in for 1.21.9's typed-character event record. */
public record CharacterEvent(char character, int modifiers) {
	public boolean isAllowedChatCharacter() {
		return net.minecraft.util.StringUtil.isAllowedChatCharacter(character);
	}

	public String codepointAsString() {
		return Character.toString(character);
	}
}
