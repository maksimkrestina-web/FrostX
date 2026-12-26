package dev.nitrogenium.util.chat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatTextTest {
	private static final List<String> ALL = List.of("Alex", "Bob", "Alexa", "Al");

	@Test
	void wholeWordsOnly() {
		assertTrue(ChatText.mentions("<Bob> alex, come here", "Alex"));
		assertTrue(ChatText.mentions("Bob: where is Alex?", "Alex"));
		assertFalse(ChatText.mentions("<Bob> Alexander is here", "Alex"));
		assertFalse(ChatText.mentions("<Bob> ask Alex_2", "Alex"));
	}

	@Test
	void ownWordsAreNoMention() {
		assertFalse(ChatText.mentions("<Alex> hello", "Alex"));
		assertFalse(ChatText.mentions("[VIP] Alex: hello", "Alex"));
		assertFalse(ChatText.mentions("[12:30] [VIP] Alex \u00bb hello", "Alex"));
		assertFalse(ChatText.mentions("Admin Alex > hello", "Alex"));
	}

	@Test
	void othersWhoBeginWithTheName() {
		assertTrue(ChatText.mentions("[VIP] Bob: Alex: come", "Alex"));
		assertTrue(ChatText.mentions("<Bob> Alex: come", "Alex"));
		assertTrue(ChatText.mentions("Alexa: Alex, hi", "Alex"));
	}

	@Test
	void whoWrites() {
		assertEquals("Alex", ChatText.sender("<Alex> hello Bob", ALL));
		assertEquals("Bob", ChatText.sender("[12:30] [VIP] Bob \u00bb Alex: is that you?", ALL));
		assertEquals("Alexa", ChatText.sender("Alexa: hi", ALL));
		assertNull(ChatText.sender("Alex joined the game", ALL));
		assertNull(ChatText.sender("Nobody: ask Bob: he knows", ALL));
	}

	@Test
	void places() {
		assertArrayEquals(new int[]{120, 64, -340}, ChatText.place("Base at 120 64 -340, ask Alex"));
		assertArrayEquals(new int[]{-5, 70, 1000}, ChatText.place("x: -5, y: 70, z: 1000"));
		assertArrayEquals(new int[]{100, 12, 200}, ChatText.place("[100, 12, 200]"));
		assertNull(ChatText.place("12:30:55 server restarts"));
		assertNull(ChatText.place("version 1.21.11 is out"));
		assertNull(ChatText.place("10 of 20 players"));
		assertNull(ChatText.place("scores 5 9000 7"));
	}

	@Test
	void links() {
		assertEquals("https://example.org/a?b=1", ChatText.link("see https://example.org/a?b=1 now"));
		assertNull(ChatText.link("no link here"));
	}
}
