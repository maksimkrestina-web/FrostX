package dev.nitrogenium.util.map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WorldKeysTest {
	@Test
	void sameServerSameKey() {
		assertEquals("play.example.org", WorldKeys.serverKey("Play.Example.org:25565"));
		assertEquals("play.example.org", WorldKeys.serverKey(" play.example.org. "));
		assertEquals("play.example.org:25566", WorldKeys.serverKey("play.example.org:25566"));
	}

	@Test
	void fileNamesAreSafe() {
		assertEquals("sp_Мой_мир__1_", WorldKeys.sanitize("sp_Мой мир (1)"));
		assertEquals("mp_a_b", WorldKeys.sanitize("mp_a/b"));
		assertEquals(120, WorldKeys.sanitize("x".repeat(300)).length());
	}
}
