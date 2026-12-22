package dev.nitrogenium.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigParseTest {
	@Test
	void badFieldOnlyResetsThatField() {
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("""
				{"configVersion": 3, "renderScale": "fast", "targetFps": 90, "entityCulling": false}""");
		assertTrue(p.wasJson());
		assertEquals(1.0, p.config().renderScale, 0.0);
		assertEquals(90, p.config().targetFps);
		assertFalse(p.config().entityCulling);
		assertTrue(p.problems().contains("renderScale"));
	}

	@Test
	void unknownEnumAndNullKeepDefaults() {
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("""
				{"configVersion": 3, "drawBackend": "QUANTUM", "hudPosition": null, "maxParticles": null}""");
		assertEquals(NitrogeniumConfig.DrawBackend.REGIONS, p.config().drawBackend);
		assertEquals(NitrogeniumConfig.HudPosition.TOP_LEFT, p.config().hudPosition);
		assertEquals(4000, p.config().maxParticles);
		assertTrue(p.problems().contains("drawBackend"));
		assertTrue(p.problems().contains("maxParticles"));
	}

	@Test
	void nestedShaderSettingsMergeFieldByField() {
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("""
				{"configVersion": 3, "shaders": {"lookVersion": 2, "look": "CUSTOM", "bloom": false, "exposure": "x", "contrast": 9.0}}""");
		assertFalse(p.config().shaders.bloom);
		assertEquals(0.0, p.config().shaders.exposure, 1e-9);
		assertEquals(1.6, p.config().shaders.contrast, 1e-9); // clamped by sanitize
		assertTrue(p.problems().contains("shaders.exposure"));
	}

	@Test
	void rangesAreClampedAndPositionsValidated() {
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("""
				{"configVersion": 3, "hudOpacity": 7, "targetFps": 75, "chunkUploadBudgetMs": -3,
				 "hudPositions": [[0.5, 0.5], [3, 0.2], [-5, 0.4], [0.1], null, [0.2, -0.1], [1, 1]]}""");
		NitrogeniumConfig c = p.config();
		assertEquals(1.0, c.hudOpacity, 0.0);
		assertEquals(60, c.targetFps);
		assertEquals(0.5, c.chunkUploadBudgetMs, 0.0);
		assertEquals(NitrogeniumConfig.HUD_PANELS, c.hudPositions.length);
		assertEquals(0.5, c.hudPositions[0][0], 0.0);
		assertEquals(1.0, c.hudPositions[1][0], 0.0);
		assertEquals(-1.0, c.hudPositions[2][0], 0.0);
		assertEquals(-1.0, c.hudPositions[3][0], 0.0);
		assertEquals(-1.0, c.hudPositions[4][1], 0.0);
		assertEquals(-1.0, c.hudPositions[5][0], 0.0);
	}

	@Test
	void notJsonGivesDefaults() {
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("{\"renderScale\": 0.5,");
		assertFalse(p.wasJson());
		assertEquals(1.0, p.config().renderScale, 0.0);
		assertFalse(NitrogeniumConfig.parse("").wasJson());
		assertFalse(NitrogeniumConfig.parse("[1, 2]").wasJson());
	}

	@Test
	void oldFilesAreMigrated() {
		// no version field: written before version 2, the region renderer becomes the default once
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("""
				{"drawBackend": "VANILLA", "memoryGuard": false, "scalerIntroduced": true, "renderScale": 0.7}""");
		assertEquals(NitrogeniumConfig.DrawBackend.REGIONS, p.config().drawBackend);
		assertTrue(p.config().memoryGuard);
		assertEquals(0.7, p.config().renderScale, 1e-9);
		assertEquals(NitrogeniumConfig.CURRENT_VERSION, p.config().configVersion);
		// a current file keeps the player's choice
		NitrogeniumConfig.Parsed q = NitrogeniumConfig.parse("{\"configVersion\": 3, \"drawBackend\": \"VANILLA\"}");
		assertEquals(NitrogeniumConfig.DrawBackend.VANILLA, q.config().drawBackend);
	}

	@Test
	void unknownKeysAreIgnored() {
		NitrogeniumConfig.Parsed p = NitrogeniumConfig.parse("{\"configVersion\": 3, \"someRemovedOption\": true, \"targetFps\": 120}");
		assertTrue(p.problems().isEmpty());
		assertEquals(120, p.config().targetFps);
	}
}
