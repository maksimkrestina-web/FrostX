package dev.nitrogenium.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportTest {
	@Test
	void namesAndAddressesAreTakenOut() {
		String s = Report.clean("""
				Setting user: Max_Player
				C:\\Users\\Maxim\\AppData\\Roaming and /home/maxim/.minecraft/logs
				Connecting to play.example.org, 25565
				Disconnected from 93.184.216.34:25565 token=abcdef1234567890
				uuid 069a79f4-44e9-4726-a5be-fca90e38aaf5
				""", "Max_Player");
		for (String secret : new String[]{"Max_Player", "Maxim", "maxim", "example.org", "93.184", "abcdef1234567890", "069a79f4"}) assertFalse(s.contains(secret), secret);
		assertTrue(s.contains("AppData"));
		assertTrue(s.contains(".minecraft/logs"));
	}

	@Test
	void versionsStay() {
		assertEquals("GL 4.6.0 NVIDIA 566.14, mod 2.3.1", Report.clean("GL 4.6.0 NVIDIA 566.14, mod 2.3.1", "Bob"));
	}
}
