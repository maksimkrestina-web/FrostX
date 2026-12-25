package dev.nitrogenium.compat;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleRulesTest {
	@Test
	void safeModeLeavesOutEveryOptimizationModule() {
		for (String m : NitrogeniumMixinPlugin.MODULES) {
			assertTrue(NitrogeniumMixinPlugin.moduleDisabled(m + "SomeMixin", true, List.of()), m);
		}
		// settings screen, frame timing and governor hooks stay
		assertFalse(NitrogeniumMixinPlugin.moduleDisabled("client.MinecraftClientMixin", true, List.of()));
	}

	@Test
	void disabledModulesMatchWholePackages() {
		List<String> list = Arrays.asList("render.terrain", " cull. ", null, "");
		assertTrue(NitrogeniumMixinPlugin.moduleDisabled("render.terrain.WorldRendererMixin", false, list));
		assertTrue(NitrogeniumMixinPlugin.moduleDisabled("cull.ParticleManagerMixin", false, list));
		assertFalse(NitrogeniumMixinPlugin.moduleDisabled("render.terrainx.Foo", false, list));
		assertFalse(NitrogeniumMixinPlugin.moduleDisabled("render.shader.TaaJitterMixin", false, list));
		assertFalse(NitrogeniumMixinPlugin.moduleDisabled("client.MinecraftClientMixin", false, List.of()));
	}
}
