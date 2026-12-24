package dev.nitrogenium.util.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MentionsTest {
	@Test
	void wholeWordsOnly() {
		assertTrue(Mentions.mentioned("<Bob> alex, come here", "Alex"));
		assertTrue(Mentions.mentioned("Bob: where is Alex?", "Alex"));
		assertFalse(Mentions.mentioned("<Bob> Alexander is here", "Alex"));
		assertFalse(Mentions.mentioned("<Bob> ask Alex_2", "Alex"));
	}

	@Test
	void ownMessages() {
		assertFalse(Mentions.mentioned("<Alex> hello", "Alex"));
		assertFalse(Mentions.mentioned("[VIP] Alex: hello", "Alex"));
		assertFalse(Mentions.mentioned("[12:30] [VIP] Alex \u00bb hello", "Alex"));
		assertFalse(Mentions.mentioned("Admin Alex > hello", "Alex"));
	}

	@Test
	void othersWhoStartWithTheName() {
		assertTrue(Mentions.mentioned("[VIP] Bob: Alex: come", "Alex"));
		assertTrue(Mentions.mentioned("<Bob> Alex: come", "Alex"));
		assertTrue(Mentions.mentioned("Alexa: Alex, hi", "Alex"));
	}
}
