package dev.nitrogenium.core.jvm;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JvmTunerTest {
	private static final List<String> FLAGS = List.of("-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC",
			"-XX:MaxGCPauseMillis=40", "-XX:G1NewSizePercent=10", "-XX:ParallelGCThreads=4");
	private static final String TUNED = String.join(" ", FLAGS);

	private static JsonObject profile(String javaArgs) {
		JsonObject p = new JsonObject();
		p.addProperty("lastVersionId", "fabric-loader-0.18.4-1.21.11");
		if (javaArgs != null) p.addProperty("javaArgs", javaArgs);
		return p;
	}

	private static String args(JsonObject p) {
		return p.has("javaArgs") ? p.get("javaArgs").getAsString() : null;
	}

	@Test
	void otherCollectorIsDetected() {
		assertEquals("-XX:+UseZGC", JvmTuner.otherCollector(JvmTuner.tokens("-Xss2m -XX:+UseZGC")));
		assertEquals("-XX:+UseShenandoahGC", JvmTuner.otherCollector(List.of("-XX:+UseShenandoahGC")));
		assertNull(JvmTuner.otherCollector(JvmTuner.tokens("-XX:+UseG1GC -XX:+UseGCOverheadLimit")));
		assertNull(JvmTuner.otherCollector(JvmTuner.tokens("")));
	}

	@Test
	void ownArgumentsKeepEverythingAndGetTheFlags() {
		JsonObject p = profile("-Xss2m -Dfoo=bar");
		JvmTuner.ProfileUpdate u = JvmTuner.updateProfile(p, () -> "-Dglobal=1", true, FLAGS, null);
		assertTrue(u.changed());
		assertEquals("-Xss2m -Dfoo=bar " + TUNED, args(p));
		assertFalse(p.has(JvmTuner.MIRROR_KEY));
		// a second launch changes nothing
		assertFalse(JvmTuner.updateProfile(p, () -> "-Dglobal=1", true, FLAGS, null).changed());
	}

	@Test
	void otherCollectorInProfileNeverGetsG1() {
		JsonObject p = profile("-XX:+UseShenandoahGC -Xss2m");
		JvmTuner.ProfileUpdate u = JvmTuner.updateProfile(p, () -> "", true, FLAGS, null);
		assertEquals("-XX:+UseShenandoahGC", u.otherCollector());
		assertFalse(u.changed());
		assertEquals("-XX:+UseShenandoahGC -Xss2m", args(p));
	}

	@Test
	void otherCollectorAddedLaterRemovesTheTunedFlags() {
		JsonObject p = profile("-XX:+UseZGC " + TUNED);
		JvmTuner.ProfileUpdate u = JvmTuner.updateProfile(p, () -> "", true, FLAGS, null);
		assertTrue(u.changed());
		assertEquals("-XX:+UseZGC", args(p));
	}

	@Test
	void collectorChosenByTheLauncherBlocksTuning() {
		JsonObject p = profile(null);
		JvmTuner.ProfileUpdate u = JvmTuner.updateProfile(p, () -> "", true, FLAGS, "-XX:+UseZGC");
		assertEquals("-XX:+UseZGC", u.otherCollector());
		assertFalse(u.changed());
		assertNull(args(p));
	}

	@Test
	void emptyProfileMirrorsGlobalArgumentsAndFollowsThem() {
		JsonObject p = profile("");
		assertTrue(JvmTuner.updateProfile(p, () -> "-Dglobal=1", true, FLAGS, null).changed());
		assertEquals("-Dglobal=1 " + TUNED, args(p));
		assertEquals(args(p), p.get(JvmTuner.MIRROR_KEY).getAsString());

		// the user changes the launcher's global arguments: the profile follows on the next launch
		assertTrue(JvmTuner.updateProfile(p, () -> "-Dglobal=2", true, FLAGS, null).changed());
		assertEquals("-Dglobal=2 " + TUNED, args(p));

		// the user then picks a different collector globally: tuning steps back, profile is empty again
		JvmTuner.ProfileUpdate u = JvmTuner.updateProfile(p, () -> "-XX:+UseZGC", true, FLAGS, null);
		assertTrue(u.changed());
		assertNull(args(p));
		assertFalse(p.has(JvmTuner.MIRROR_KEY));
	}

	@Test
	void turningTuningOffClearsAMirroringProfile() {
		JsonObject p = profile("");
		JvmTuner.updateProfile(p, () -> "-Dglobal=1", true, FLAGS, null);
		assertTrue(JvmTuner.updateProfile(p, () -> "-Dglobal=1", false, FLAGS, null).changed());
		assertNull(args(p));
		assertFalse(p.has(JvmTuner.MIRROR_KEY));
	}

	@Test
	void editedMirrorBecomesTheUsersOwn() {
		JsonObject p = profile("");
		JvmTuner.updateProfile(p, () -> "-Dglobal=1", true, FLAGS, null);
		p.addProperty("javaArgs", "-Dmine=1 " + TUNED);
		assertTrue(JvmTuner.updateProfile(p, () -> "-Dglobal=2", true, FLAGS, null).changed());
		assertEquals("-Dmine=1 " + TUNED, args(p));
		assertFalse(p.has(JvmTuner.MIRROR_KEY));
	}

	@Test
	void copyWrittenByAnOlderVersionIsRecognisedAsAMirror() {
		// before the fix, the global arguments were copied into the profile without a marker
		JsonObject p = profile("-Dglobal=1 " + TUNED);
		JvmTuner.updateProfile(p, () -> "-Dglobal=1", true, FLAGS, null);
		assertEquals(args(p), p.get(JvmTuner.MIRROR_KEY).getAsString());
		assertTrue(JvmTuner.updateProfile(p, () -> "-Dglobal=2", true, FLAGS, null).changed());
		assertEquals("-Dglobal=2 " + TUNED, args(p));
	}

	@Test
	void flagNames() {
		assertEquals("UseG1GC", JvmTuner.flagName("-XX:+UseG1GC"));
		assertEquals("ParallelRefProcEnabled", JvmTuner.flagName("-XX:-ParallelRefProcEnabled"));
		assertEquals("MaxGCPauseMillis", JvmTuner.flagName("-XX:MaxGCPauseMillis=40"));
		assertNull(JvmTuner.flagName("-Xmx2G"));
	}

	@Test
	void onlyFlagsTheVmKnowsAreKept() {
		List<String> flags = List.of("-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=40",
				"-XX:G1NewSizePercent=10", "-XX:G1ReservePercent=15");
		// a VM without G1ReservePercent; experimental flags are hidden from it and kept anyway
		List<String> kept = JvmTuner.supportedFlags(flags, name -> !name.equals("G1ReservePercent") && !name.startsWith("G1New"));
		assertEquals(List.of("-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=40",
				"-XX:G1NewSizePercent=10"), kept);
		// the VM cannot be asked: the list stays as it is
		assertEquals(flags, JvmTuner.supportedFlags(flags, null));
	}

	@Test
	void onlyHotSpotIsTuned() {
		assertTrue(JvmTuner.hotSpot("OpenJDK 64-Bit Server VM"));
		assertTrue(JvmTuner.hotSpot("Java HotSpot(TM) 64-Bit Server VM"));
		assertFalse(JvmTuner.hotSpot("Eclipse OpenJ9 VM"));
		assertFalse(JvmTuner.hotSpot("Dalvik"));
		assertFalse(JvmTuner.hotSpot(null));
	}

	@Test
	void youngGenerationKeepsItsSizeInAnyHeap() {
		assertEquals(8, JvmTuner.youngPercent(2096));
		assertEquals(17, JvmTuner.youngPercent(1024));
		assertEquals(20, JvmTuner.youngPercent(512));
		assertEquals(4, JvmTuner.youngPercent(8192));
	}

	@Test
	void flagsOfAnOlderVersionAreReplaced() {
		JsonObject p = profile("-Xss2m " + TUNED);
		List<String> fresh = List.of("-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=40",
				"-XX:G1NewSizePercent=4", "-XX:ParallelGCThreads=4", "-XX:MaxTenuringThreshold=1");
		assertTrue(JvmTuner.updateProfile(p, () -> "", true, fresh, null).changed());
		assertEquals("-Xss2m " + String.join(" ", fresh), args(p));
	}
}
